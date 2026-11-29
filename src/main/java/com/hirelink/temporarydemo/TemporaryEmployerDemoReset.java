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
        return run(execute, false);
    }

    public String run(boolean execute, boolean unlinkGoogle) {
        return transaction.execute(status -> {
            jdbc.execute("set local lock_timeout = '5s'");
            List<String> subjects=jdbc.queryForList("""
                    select d.provider_user_id from temporary_employer_business_demo d
                    where exists (select 1 from auth_account a join user_account u on u.id=a.user_id
                        where a.provider='GOOGLE' and a.provider_user_id=d.provider_user_id
                        and lower(u.email)=lower(?))
                    or exists (select 1 from social_auth_session s where s.provider='GOOGLE'
                        and s.provider_user_id=d.provider_user_id and lower(s.email)=lower(?))
                    """,String.class,TemporaryEmployerBusinessDemo.EMAIL,TemporaryEmployerBusinessDemo.EMAIL);
            if(subjects.isEmpty()) {
                require(count("select count(*) from user_account where lower(email)=lower(?)",TemporaryEmployerBusinessDemo.EMAIL)==0,
                        "Designated account exists but verified demo identity is missing. Sign in once from the employer Google login page and retry --check.");
                return "No designated demo account or signup draft found; nothing changed.";
            }
            require(subjects.size()==1,"Ambiguous employer demo identity. Reset stopped.");
            String subject=subjects.get(0);
            jdbc.queryForObject("select true from pg_advisory_xact_lock(2,hashtext(?))",Boolean.class,
                    identityHash(subject));
            var identities=jdbc.query("select provider_user_id,refresh_token from temporary_employer_business_demo where provider_user_id=? for update",
                    (rs,row) -> new Identity(rs.getString(1),rs.getString(2)),subject);
            if(identities.isEmpty()) return "Already reset; nothing changed.";
            require(identities.size()==1,"Ambiguous employer demo identity. Reset stopped.");
            Identity identity=identities.get(0);
            if(unlinkGoogle) require(identity.encryptedRefreshToken()!=null && !identity.encryptedRefreshToken().isBlank(),
                    "Google unlink permission missing. Use --reset for signup reset without Google unlink, or sign in at /api/auth/social/demo/employer/google first.");
            require(subject.equals(identity.subject()), "Demo identity changed. Retry check.");
            var ids=jdbc.queryForList("select user_id from auth_account where provider='GOOGLE' and provider_user_id=?",Long.class,subject);
            require(ids.size()<=1,"Ambiguous demo identity. Reset stopped.");
            Long userId=ids.isEmpty()?null:ids.get(0);
            if(userId!=null) {
                var rows=jdbc.queryForList("select role,email from user_account where id=? for update",userId);
                require(rows.size()==1 && "EMPLOYER".equals(rows.get(0).get("role"))
                        && TemporaryEmployerBusinessDemo.EMAIL.equalsIgnoreCase((String) rows.get(0).get("email")),"Not the demo employer. Reset stopped.");
                require(count("select count(*) from auth_account where user_id=?",userId)==1,"Additional linked account. Reset stopped.");
                lockQaData(userId);
                require(count("select count(*) from workplace where employer_user_id=? and business_registration_file_key is not null",userId)==0,
                        "Stored business files exist. Reset stopped; file cleanup required.");
            } else {
                require(count("select count(*) from social_auth_session where provider='GOOGLE' and provider_user_id=? and role='EMPLOYER' and lower(email)=lower(?)",
                        subject,TemporaryEmployerBusinessDemo.EMAIL)>0,"Not the demo employer signup. Reset stopped.");
            }
            require(count("select count(*) from user_account where lower(email)=lower(?)",TemporaryEmployerBusinessDemo.EMAIL)<=1,
                    "Duplicate demo email accounts. Reset stopped.");
            if(!execute) return "CHECK OK: designated Google demo only; " + (userId==null?"signup drafts":"account and onboarding data")
                    + "; " + (userId==null?"":qaCounts(userId))
                    + (unlinkGoogle?"Google access will be revoked.":"Google connection will be kept; signup will restart from terms and phone verification.")
                    + " Run " + (unlinkGoogle?"--reset-and-unlink":"--reset") + " to execute.";
            // All FK checks/deletes run before the external unlink, in one transaction.
            jdbc.update("delete from social_auth_session where provider='GOOGLE' and provider_user_id=?",subject);
            if(userId!=null) deleteEmployer(userId);
            if(unlinkGoogle) unlink.accept(identity);
            jdbc.update("delete from temporary_employer_business_demo where provider_user_id=?",subject);
            return "RESET COMPLETE: demo account, signup drafts and linked QA data removed; "
                    + (unlinkGoogle?"Google access revoked.":"Google connection kept.")
                    + " Clear browser session and sign up again from terms and phone verification.";
        });
    }

    private static final String JOBS = "select j.id from job_posting j join workplace w on w.id=j.workplace_id where w.employer_user_id=?";
    private static final String APPLICATIONS = "select id from application where job_posting_id in (" + JOBS + ")";
    private static final String OFFERS = "select id from employment_offer where application_id in (" + APPLICATIONS + ")";

    private void lockQaData(Long id) {
        // Parent row locks block new FK children while the selected account is being reset.
        jdbc.queryForList("select id from workplace where employer_user_id=? order by id for update",id);
        jdbc.queryForList("select id from job_posting where id in (" + JOBS + ") order by id for update",id);
        jdbc.queryForList("select id from recommendation where job_posting_id in (" + JOBS + ") order by id for update",id);
        jdbc.queryForList("select id from application where id in (" + APPLICATIONS + ") order by id for update",id);
        jdbc.queryForList("select id from employment_offer where id in (" + OFFERS + ") order by id for update",id);
    }

    private String qaCounts(Long id) {
        return "workplaces=" + count("select count(*) from workplace where employer_user_id=?",id)
                + ", jobs=" + count("select count(*) from job_posting where id in (" + JOBS + ")",id)
                + ", applications=" + count("select count(*) from application where id in (" + APPLICATIONS + ")",id)
                + ", offers=" + count("select count(*) from employment_offer where id in (" + OFFERS + ")",id)
                + ", matches=" + count("select count(*) from employment_match where employment_offer_id in (" + OFFERS + ")",id)
                + ", inquiries=" + count("select count(*) from developer_inquiry where author_user_id=?",id) + ". ";
    }

    private void deleteEmployer(Long id) {
        jdbc.update("delete from employment_popup_notification where recipient_user_id=? or application_id in (" + APPLICATIONS
                + ") or employment_offer_id in (" + OFFERS + ")",id,id,id);
        jdbc.update("delete from employment_match where employment_offer_id in (" + OFFERS + ")",id);
        jdbc.update("delete from employment_offer where id in (" + OFFERS + ")",id);
        jdbc.update("delete from application where id in (" + APPLICATIONS + ")",id);
        // Preserve the student's other recommendations, but force refresh after removing QA jobs.
        jdbc.update("update recommendation_batch set invalidated_at=coalesce(invalidated_at,now()) where id in "
                + "(select batch_id from recommendation where job_posting_id in (" + JOBS + "))",id);
        jdbc.update("delete from recommendation where job_posting_id in (" + JOBS + ")",id);
        jdbc.update("delete from job_posting_work_time where job_posting_id in (" + JOBS + ")",id);
        jdbc.update("delete from job_posting where id in (" + JOBS + ")",id);
        jdbc.update("delete from developer_inquiry where author_user_id=?",id);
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

    private long count(String sql,Object... args) { return jdbc.queryForObject(sql,Long.class,args); }
    private static void require(boolean value,String message) { if(!value) throw new IllegalStateException(message); }

    public record Identity(String subject,String encryptedRefreshToken) {
        @Override public String toString() { return "DemoIdentity[redacted]"; }
    }

    public static void main(String[] args) {
        if(args.length==1 && "--help".equals(args[0])) {
            System.out.println("Temporary employer QA reset: --check (read-only), --reset (restart signup, keep Google connection), --check-unlink, --reset-and-unlink (also revoke Google)");
            return;
        }
        if(args.length!=1 || !List.of("--check","--reset","--check-unlink","--reset-and-unlink").contains(args[0])) {
            System.err.println("Use --check, --reset, --check-unlink or --reset-and-unlink. Target is fixed to the designated demo identity.");
            System.exit(2);
        }
        try {
            var source=new DriverManagerDataSource(env("DB_URL"),env("DB_USERNAME"),env("DB_PASSWORD"));
            var command=new TemporaryEmployerDemoReset(source,identity -> {
                String key=env("REGISTRATION_ENCRYPTION_KEY");
                var cipher=new RegistrationCipher(key);
                var protector=new ProviderTokenProtector(true,key);
                var client=new ProviderUnlinkClient(protector,"","https://oauth2.googleapis.com/revoke","https://kapi.kakao.com/v1/user/unlink");
                var account=new AuthAccount(new UserAccount(TemporaryEmployerBusinessDemo.EMAIL,MemberRole.EMPLOYER),
                        AuthProvider.GOOGLE,identity.subject(),null);
                String refresh=cipher.decrypt(identity.encryptedRefreshToken(),"employer-demo:GOOGLE:"+identity.subject());
                account.saveRevocationToken(protector.encrypt(refresh,"GOOGLE:"+identity.subject()));
                client.unlink(account);
            });
            System.out.println(command.run(args[0].startsWith("--reset"),args[0].contains("unlink")));
        } catch(Exception exception) {
            // Never print JDBC URLs, provider payloads, tokens or connection credentials.
            System.err.println("Command failed. Database changes rolled back unless commit outcome was uncertain; retry --check.");
            if("--reset-and-unlink".equals(args[0])) System.err.println("Google unlink may already have succeeded; retry --reset-and-unlink is supported.");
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
