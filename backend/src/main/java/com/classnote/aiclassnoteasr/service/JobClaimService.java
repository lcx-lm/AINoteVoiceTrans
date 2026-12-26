package com.classnote.aiclassnoteasr.service;

import com.classnote.aiclassnoteasr.config.AiProperties;
import com.classnote.aiclassnoteasr.entity.WorkerJob;
import com.classnote.aiclassnoteasr.mapper.JobWorkerMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

@Service
public class JobClaimService {

    private final JobWorkerMapper jobWorkerMapper;
    private final TransactionTemplate transactionTemplate;
    private final long leaseMs;

    public JobClaimService(
            JobWorkerMapper jobWorkerMapper,
            AiProperties aiProperties,
            PlatformTransactionManager transactionManager
    ) {
        this.jobWorkerMapper = jobWorkerMapper;
        this.leaseMs = Math.max(10, aiProperties.getWorker().getLeaseSeconds()) * 1000L;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public WorkerJob claimNext() {
        return transactionTemplate.execute(status -> {
            long now = System.currentTimeMillis();
            jobWorkerMapper.recoverExpiredLeases(now);

            WorkerJob job = jobWorkerMapper.findNextQueuedForUpdate(now);
            if (job == null) {
                return null;
            }

            String leaseToken = UUID.randomUUID().toString();
            String leaseOwner = "worker-" + leaseToken.substring(0, 8);
            long leaseExpiresAt = now + leaseMs;

            int updated = jobWorkerMapper.markRunning(
                    job.getId(), leaseOwner, leaseToken, leaseExpiresAt, now);
            if (updated != 1) {
                return null;
            }

            job.setLeaseToken(leaseToken);
            job.setAttempts(job.getAttempts() + 1);
            return job;
        });
    }

    public long leaseMs() {
        return leaseMs;
    }
}
