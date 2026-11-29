package com.hirelink.temporarydemo;

import java.util.List;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import com.hirelink.domain.auth.entity.AuthAccount;
import com.hirelink.domain.auth.entity.AuthProvider;
import com.hirelink.domain.auth.service.ProviderTokenProtector;
import com.hirelink.domain.auth.service.ProviderUnlinkClient;
import com.hirelink.domain.auth.service.RegistrationCipher;
import com.hirelink.domain.member.entity.MemberRole;
import com.hirelink.domain.employer.service.TemporaryEmployerBusinessDemo;
import com.hirelink.domain.member.entity.UserAccount;

/** Server-only CLI, deliberately not a Spring bean or HTTP endpoint. */
public class TemporaryEmployerDemoReset {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final Consumer<Identity> unlink;

    public TemporaryEmployerDemoReset(DataSource source, Consumer<Identity> unlink) {
        this.jdbc=new JdbcTemplate(source);
        this.transaction=new TransactionTemplate(new DataSourceTransactionManager(source));
        this.transaction.setTimeout(60);
        this.unlink=unlink;
    }

    public String run(boolean execute) {
        return transaction.execute(status -> {
            jdbc.execute("set local lock_timeout = '5s'");
            List<String> subjects=jdbc.queryForList("select provider_user_id from temporary_employer_business_demo",String.class);
            if(subjects.isEmpty()) return "No demo identity recorded; nothing changed.";
            require(subjects.size()==1,"Ambiguous employer demo identity. Reset stopped.");
            String subject=subjects.get(0);
            jdbc.queryForObject("select true from pg_advisory_xact_lock(2,hashtext(?))",Boolean.class,
                    identityHash(subject));
            var identities=jdbc.query("select provider_user_id,refresh_token from temporary_employer_business_demo for update",
                    (rs,row) -> new Identity(rs.getString(1),rs.getString(2)));
            if(identities.isEmpty()) return "Already reset; nothing changed.";
            require(identities.size()==1,"Ambiguous employer demo identity. Reset stopped.");
            Identity identity=identities.get(0);
            require(identity.encryptedRefreshToken()!=null && !identity.encryptedRefreshToken().isBlank(),
                    "Google reset permission missing. Sign in at /api/auth/social/demo/employer/google and retry --check.");
            require(subject.equals(identity.subject()), "Demo identity changed. Retry check.");
            var ids=jdbc.queryForList("select user_id from auth_account where provider='GOOGLE' and provider_user_id=?",Long.class,subject);
            require(ids.size()<=1,"Ambiguous demo identity. Reset stopped.");
            Long userId=ids.isEmpty()?null:ids.get(0);
            if(userId!=null) {
                var rows=jdbc.queryForList("select role,email from user_account where id=? for update",userId);
                require(rows.size()==1 && "EMPLOYER".equals(rows.get(0).get("role"))
                        && TemporaryEmployerBusinessDemo.EMAIL.equalsIgnoreCase((String) rows.get(0).get("email")),"Not the demo employer. Reset stopped.");
                require(count("select count(*) from auth_account where user_id=?",userId)==1,"Additional linked account. Reset stopped.");
                require(count("select count(*) from job_posting j join workplace w on w.id=j.workplace_id where w.employer_user_id=?",userId)==0,
                        "Job postings exist outside onboarding scope. Reset stopped; no Google unlink performed.");
                require(count("select count(*) from developer_inquiry where author_user_id=?",userId)==0,"Inquiries exist. Reset stopped.");
                require(count("select count(*) from workplace where employer_user_id=? and (business_registration_number not in ('3124578124','312-45-78124') or business_registration_file_key is not null)",userId)==0,
                        "Non-demo workplace exists. Reset stopped.");
            }
            if(!execute) return "CHECK OK: designated Google demo only; " + (userId==null?"signup drafts":"account and onboarding data")
                    + " will be removed and Google access revoked. Run --reset to execute.";
            // All FK checks/deletes run before the external unlink, in one transaction.
            jdbc.update("delete from social_auth_session where provider='GOOGLE' and provider_user_id=?",subject);
            if(userId!=null) deleteEmployer(userId);
            unlink.accept(identity);
            jdbc.update("delete from temporary_employer_business_demo where provider_user_id=?",subject);
            return "RESET COMPLETE: demo account/drafts removed; Google access revoked. Clear browser session and start demo login again.";
        });
    }

    private void deleteEmployer(Long id) {
        for(String table: List.of("employer_onboarding_attempt", "user_term_agreement", "phone_verification",
                "phone_verification_send_attempt", "refresh_token", "auth_account")) {
            jdbc.update("delete from " + table + " where user_id=?",id);
        }
        jdbc.update("delete from employment_popup_notification where recipient_user_id=?",id);
        jdbc.update("delete from workplace where employer_user_id=?",id);
        jdbc.update("delete from employer_profile where id=?",id);
        jdbc.update("delete from user_account where id=?",id);
    }

    private static String identityHash(String subject) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(("GOOGLE:" + subject).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }

    private long count(String sql,Long id) { return jdbc.queryForObject(sql,Long.class,id); }
    private static void require(boolean value,String message) { if(!value) throw new IllegalStateException(message); }

    public record Identity(String subject,String encryptedRefreshToken) {
        @Override public String toString() { return "DemoIdentity[redacted]"; }
    }

    public static void main(String[] args) {
        if(args.length==1 && "--help".equals(args[0])) {
            System.out.println("Temporary employer onboarding demo reset: --check (read-only), --reset (delete demo data and unlink Google)");
            return;
        }
        if(args.length!=1 || !("--check".equals(args[0]) || "--reset".equals(args[0]))) {
            System.err.println("Use --check or --reset. Target is fixed to the designated demo identity.");
            System.exit(2);
        }
        try {
            var source=new DriverManagerDataSource(env("DB_URL"),env("DB_USERNAME"),env("DB_PASSWORD"));
            String key=env("REGISTRATION_ENCRYPTION_KEY");
            var cipher=new RegistrationCipher(key);
            var protector=new ProviderTokenProtector(true,key);
            var client=new ProviderUnlinkClient(protector,"","https://oauth2.googleapis.com/revoke","https://kapi.kakao.com/v1/user/unlink");
            var command=new TemporaryEmployerDemoReset(source,identity -> {
                var account=new AuthAccount(new UserAccount(TemporaryEmployerBusinessDemo.EMAIL,MemberRole.EMPLOYER),
                        AuthProvider.GOOGLE,identity.subject(),null);
                String refresh=cipher.decrypt(identity.encryptedRefreshToken(),"employer-demo:GOOGLE:"+identity.subject());
                account.saveRevocationToken(protector.encrypt(refresh,"GOOGLE:"+identity.subject()));
                client.unlink(account);
            });
            System.out.println(command.run("--reset".equals(args[0])));
        } catch(Exception exception) {
            // Never print JDBC URLs, provider payloads, tokens or connection credentials.
            System.err.println("RESET NOT COMPLETED. Database changes rolled back unless commit outcome was uncertain. Check prerequisites and retry --check. Google unlink may already have succeeded; retry --reset is supported.");
            if(exception instanceof IllegalStateException) System.err.println(exception.getMessage());
            System.exit(1);
        }
    }

    private static String env(String name) {
        String value=System.getenv(name);
        require(value!=null && !value.isBlank(),"Required environment variable missing: "+name);
        return value;
    }
}
