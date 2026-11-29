package com.hirelink.domain.member;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.hirelink.domain.member.dto.EmployerWithdrawalRequest;
import com.hirelink.domain.member.dto.EmployerWithdrawalRequest.Reason;
import com.hirelink.domain.member.repository.UserAccountRepository;
import com.hirelink.domain.member.service.EmployerWithdrawalProcessor;
import com.hirelink.global.exception.SocialAuthException;
import com.hirelink.support.PostgreSQLIntegrationTest;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={
    "jwt.secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXoxMjM0NTY3ODkwMTI=",
    "auth.withdrawal.employer-enabled=false"})
class EmployerWithdrawalDisabledIntegrationTest extends PostgreSQLIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired UserAccountRepository users;
    @Autowired EmployerWithdrawalProcessor processor;

    @Test void disabledFeatureDoesNotWithdrawOrDeleteAnyInformation() {
        jdbc.execute("truncate user_account restart identity cascade");
        long user=jdbc.queryForObject("insert into user_account(role,email) values ('EMPLOYER','owner@example.com') returning id",Long.class);
        assertThatThrownBy(() -> processor.request(user,new EmployerWithdrawalRequest(true,false,List.of(Reason.NO_LONGER_HIRING),null)))
                .isInstanceOf(SocialAuthException.class).hasMessage("사업주 탈퇴 서비스가 활성화되지 않았습니다.");
        assertThat(users.findById(user).orElseThrow().isWithdrawn()).isFalse();
        assertThat(users.findById(user).orElseThrow().getEmail()).isEqualTo("owner@example.com");
    }
}
