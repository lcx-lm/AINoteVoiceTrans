package com.classnote.aiclassnoteasr.mapper;

import com.classnote.aiclassnoteasr.entity.WorkerJob;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface JobWorkerMapper {

    @Update("""
            UPDATE ai_jobs
            SET status = CASE WHEN attempts >= max_attempts THEN 'FAILED' ELSE 'QUEUED' END,
                stage = NULL,
                progress = CASE WHEN attempts >= max_attempts THEN progress ELSE 0 END,
                lease_owner = NULL,
                lease_token = NULL,
                lease_expires_at = NULL,
                heartbeat_at = NULL,
                fail_stage = CASE WHEN attempts >= max_attempts THEN 'WORKER' ELSE fail_stage END,
                error_code = CASE WHEN attempts >= max_attempts THEN 'JOB_LEASE_EXPIRED' ELSE error_code END,
                fail_message = CASE WHEN attempts >= max_attempts THEN '任务执行租约超时' ELSE fail_message END,
                finished_at = CASE WHEN attempts >= max_attempts THEN #{now} ELSE finished_at END,
                updated_at = #{now}
            WHERE status = 'RUNNING'
              AND lease_expires_at IS NOT NULL
              AND lease_expires_at < #{now}
            """)
    int recoverExpiredLeases(@Param("now") long now);

    @Select("""
            SELECT id, user_id, lecture_uid, job_type, audio_revision,
                   config_snapshot, attempts, max_attempts
            FROM ai_jobs
            WHERE status = 'QUEUED'
              AND cancel_requested = 0
              AND not_before <= #{now}
            ORDER BY created_at ASC, id ASC
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """)
    WorkerJob findNextQueuedForUpdate(@Param("now") long now);

    @Update("""
            UPDATE ai_jobs
            SET status = 'RUNNING',
                stage = CASE WHEN job_type = 'LECTURE_PROCESS' THEN 'TRANSCRIBING' ELSE 'SUMMARIZING' END,
                progress = CASE WHEN job_type = 'LECTURE_PROCESS' THEN 5 ELSE 15 END,
                attempts = attempts + 1,
                lease_owner = #{leaseOwner},
                lease_token = #{leaseToken},
                lease_expires_at = #{leaseExpiresAt},
                heartbeat_at = #{now},
                not_before = 0,
                fail_stage = NULL,
                error_code = NULL,
                fail_message = NULL,
                started_at = COALESCE(started_at, #{now}),
                updated_at = #{now}
            WHERE id = #{jobId}
              AND status = 'QUEUED'
              AND cancel_requested = 0
            """)
    int markRunning(
            @Param("jobId") String jobId,
            @Param("leaseOwner") String leaseOwner,
            @Param("leaseToken") String leaseToken,
            @Param("leaseExpiresAt") long leaseExpiresAt,
            @Param("now") long now
    );

    @Update("""
            UPDATE ai_jobs
            SET lease_expires_at = #{leaseExpiresAt},
                heartbeat_at = #{now},
                updated_at = #{now}
            WHERE id = #{jobId}
              AND lease_token = #{leaseToken}
              AND status = 'RUNNING'
            """)
    int heartbeat(
            @Param("jobId") String jobId,
            @Param("leaseToken") String leaseToken,
            @Param("leaseExpiresAt") long leaseExpiresAt,
            @Param("now") long now
    );

    @Select("""
            SELECT cancel_requested
            FROM ai_jobs
            WHERE id = #{jobId}
              AND lease_token = #{leaseToken}
              AND status = 'RUNNING'
            """)
    Integer readCancelRequested(
            @Param("jobId") String jobId,
            @Param("leaseToken") String leaseToken
    );

    @Update("""
            UPDATE ai_jobs
            SET stage = #{stage},
                progress = #{progress},
                updated_at = #{now}
            WHERE id = #{jobId}
              AND lease_token = #{leaseToken}
              AND status = 'RUNNING'
            """)
    int updateProgress(
            @Param("jobId") String jobId,
            @Param("leaseToken") String leaseToken,
            @Param("stage") String stage,
            @Param("progress") int progress,
            @Param("now") long now
    );

    @Update("""
            UPDATE ai_jobs
            SET status = 'CANCELED',
                cancel_requested = 1,
                cancel_requested_at = COALESCE(cancel_requested_at, #{now}),
                stage = NULL,
                finished_at = #{now},
                lease_owner = NULL,
                lease_token = NULL,
                lease_expires_at = NULL,
                heartbeat_at = NULL,
                updated_at = #{now}
            WHERE id = #{jobId}
              AND lease_token = #{leaseToken}
              AND status = 'RUNNING'
            """)
    int markCanceled(
            @Param("jobId") String jobId,
            @Param("leaseToken") String leaseToken,
            @Param("now") long now
    );

    @Update("""
            UPDATE ai_jobs
            SET status = 'DONE',
                stage = NULL,
                progress = 100,
                result_available = 1,
                result_hash = #{resultHash},
                error_code = NULL,
                fail_message = NULL,
                fail_stage = NULL,
                finished_at = #{now},
                lease_owner = NULL,
                lease_token = NULL,
                lease_expires_at = NULL,
                heartbeat_at = NULL,
                updated_at = #{now}
            WHERE id = #{jobId}
              AND lease_token = #{leaseToken}
              AND status = 'RUNNING'
            """)
    int markDone(
            @Param("jobId") String jobId,
            @Param("leaseToken") String leaseToken,
            @Param("resultHash") String resultHash,
            @Param("now") long now
    );

    @Update("""
            UPDATE ai_jobs
            SET status = 'QUEUED',
                stage = NULL,
                progress = 0,
                not_before = #{notBefore},
                error_code = NULL,
                fail_message = NULL,
                fail_stage = NULL,
                lease_owner = NULL,
                lease_token = NULL,
                lease_expires_at = NULL,
                heartbeat_at = NULL,
                updated_at = #{now}
            WHERE id = #{jobId}
              AND lease_token = #{leaseToken}
              AND status = 'RUNNING'
            """)
    int markRetryQueued(
            @Param("jobId") String jobId,
            @Param("leaseToken") String leaseToken,
            @Param("notBefore") long notBefore,
            @Param("now") long now
    );

    @Update("""
            UPDATE ai_jobs
            SET status = 'FAILED',
                stage = NULL,
                fail_stage = #{failStage},
                error_code = #{errorCode},
                fail_message = #{failMessage},
                finished_at = #{now},
                lease_owner = NULL,
                lease_token = NULL,
                lease_expires_at = NULL,
                heartbeat_at = NULL,
                updated_at = #{now}
            WHERE id = #{jobId}
              AND lease_token = #{leaseToken}
              AND status = 'RUNNING'
            """)
    int markFailed(
            @Param("jobId") String jobId,
            @Param("leaseToken") String leaseToken,
            @Param("errorCode") String errorCode,
            @Param("failMessage") String failMessage,
            @Param("failStage") String failStage,
            @Param("now") long now
    );
}
