package com.classnote.aiclassnoteasr.mapper;

import com.classnote.aiclassnoteasr.entity.Job;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface JobMapper {

    String COLUMNS = "id, user_id, lecture_uid, job_type, audio_revision, " +
            "audio_manifest_hash, text_input_hash, processing_config_hash, config_snapshot, " +
            "status, stage, progress, attempts, max_attempts, manual_retry_count, " +
            "client_request_id, request_hash, cancel_requested, cancel_requested_at, " +
            "error_code, fail_message, result_available, result_hash, " +
            "created_at, updated_at, started_at, finished_at, acked_at";

    @Select("SELECT " + COLUMNS + " FROM ai_jobs WHERE id = #{jobId} AND user_id = #{userId}")
    Job findByIdAndUserId(@Param("jobId") String jobId, @Param("userId") String userId);

    @Select("SELECT " + COLUMNS + " FROM ai_jobs WHERE user_id = #{userId} AND client_request_id = #{clientRequestId}")
    Job findByClientRequestId(@Param("userId") String userId, @Param("clientRequestId") String clientRequestId);

    @Select("<script>" +
            "SELECT " + COLUMNS + " FROM ai_jobs WHERE user_id = #{userId} " +
            "<if test='lectureUid != null'>AND lecture_uid = #{lectureUid} </if>" +
            "<if test='status != null'>AND status = #{status} </if>" +
            "<if test='before != null'>AND created_at &lt; #{before} </if>" +
            "ORDER BY created_at DESC, id DESC LIMIT #{limit}" +
            "</script>")
    List<Job> list(
            @Param("userId") String userId,
            @Param("lectureUid") String lectureUid,
            @Param("status") String status,
            @Param("before") Long before,
            @Param("limit") int limit
    );

    @Insert("""
            INSERT INTO ai_jobs (
                id, user_id, lecture_uid, job_type, audio_revision,
                audio_manifest_hash, text_input_hash, processing_config_hash,
                config_snapshot, result_schema_version, status, stage, progress,
                attempts, max_attempts, manual_retry_count, not_before,
                client_request_id, request_hash, cancel_requested,
                result_available, created_at, updated_at
            ) VALUES (
                #{id}, #{userId}, #{lectureUid}, #{jobType}, #{audioRevision,jdbcType=INTEGER},
                #{audioManifestHash,jdbcType=VARCHAR}, #{textInputHash,jdbcType=VARCHAR},
                #{processingConfigHash}, #{configSnapshot}, 1, 'QUEUED', NULL, 0,
                0, 3, 0, 0, #{clientRequestId}, #{requestHash}, 0,
                0, #{createdAt}, #{updatedAt}
            )
            """)
    int insert(Job job);

    @Insert("""
            INSERT INTO job_text_inputs (
                job_id, text_content, char_count, sha256,
                created_at, expires_at, purged_at
            ) VALUES (
                #{jobId}, #{textContent}, #{charCount}, #{sha256},
                #{now}, #{expiresAt}, NULL
            )
            """)
    int insertTextInput(
            @Param("jobId") String jobId,
            @Param("textContent") String textContent,
            @Param("charCount") int charCount,
            @Param("sha256") String sha256,
            @Param("now") long now,
            @Param("expiresAt") long expiresAt
    );

    @Update("""
            UPDATE ai_jobs
            SET status = 'CANCELED',
                cancel_requested = 1,
                cancel_requested_at = #{now},
                finished_at = #{now},
                updated_at = #{now}
            WHERE id = #{jobId}
              AND user_id = #{userId}
              AND status = 'QUEUED'
              AND cancel_requested = 0
            """)
    int cancelQueued(
            @Param("jobId") String jobId,
            @Param("userId") String userId,
            @Param("now") long now
    );

    @Update("""
            UPDATE ai_jobs
            SET cancel_requested = 1,
                cancel_requested_at = #{now},
                updated_at = #{now}
            WHERE id = #{jobId}
              AND user_id = #{userId}
              AND status = 'RUNNING'
              AND cancel_requested = 0
            """)
    int requestCancelRunning(
            @Param("jobId") String jobId,
            @Param("userId") String userId,
            @Param("now") long now
    );

    @Update("""
            UPDATE ai_jobs
            SET status = 'QUEUED',
                stage = NULL,
                progress = 0,
                attempts = 0,
                not_before = 0,
                manual_retry_count = manual_retry_count + 1,
                error_code = NULL,
                fail_message = NULL,
                cancel_requested = 0,
                cancel_requested_at = NULL,
                started_at = NULL,
                finished_at = NULL,
                updated_at = #{now}
            WHERE id = #{jobId}
              AND user_id = #{userId}
              AND status = 'FAILED'
            """)
    int retryFailed(
            @Param("jobId") String jobId,
            @Param("userId") String userId,
            @Param("now") long now
    );

    @Update("""
            UPDATE ai_jobs
            SET acked_at = #{now},
                updated_at = #{now}
            WHERE id = #{jobId}
              AND user_id = #{userId}
              AND status = 'DONE'
              AND result_available = 1
              AND acked_at IS NULL
            """)
    int markAcked(
            @Param("jobId") String jobId,
            @Param("userId") String userId,
            @Param("now") long now
    );
}