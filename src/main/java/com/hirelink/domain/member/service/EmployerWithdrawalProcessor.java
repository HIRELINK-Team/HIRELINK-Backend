package com.hirelink.domain.member.service;

import org.springframework.stereotype.Service;

import com.hirelink.domain.member.dto.EmployerWithdrawalRequest;
import com.hirelink.domain.member.dto.EmployerWithdrawalResponse;

@Service
public class EmployerWithdrawalProcessor {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(EmployerWithdrawalProcessor.class);
    private final EmployerWithdrawalService service;
    private final EmployerWithdrawalFinalizer finalizer;

    public EmployerWithdrawalProcessor(EmployerWithdrawalService service, EmployerWithdrawalFinalizer finalizer) {
        this.service=service; this.finalizer=finalizer;
    }

    public EmployerWithdrawalResponse request(Long userId, EmployerWithdrawalRequest request) {
        // Commit revocation before the external call. Failure must never restore a non-consenting account.
        var accepted=service.request(userId,request);
        if (accepted.recoveryDeadline()!=null) return accepted;
        try {
            return new EmployerWithdrawalResponse(accepted.requestedAt(),null,finalizer.finalizeDue(userId),false);
        } catch (RuntimeException ex) {
            log.warn("Employer withdrawal cleanup incomplete; retry scheduled");
            return new EmployerWithdrawalResponse(accepted.requestedAt(),null,null,true);
        }
    }
}
