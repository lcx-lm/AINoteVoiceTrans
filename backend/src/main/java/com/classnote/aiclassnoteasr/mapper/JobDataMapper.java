package com.classnote.aiclassnoteasr.mapper;

import com.classnote.aiclassnoteasr.entity.UsageEvent;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface JobDataMapper {

    @Select("""
            SELECT payload
            FROM job_checkpoints
            WHERE job_id = #{jobId}
              AND checkpoint_key = #{key}
            """)
    String findCheckpoint(@Param("jobId") String jobId, @Param("key") String key);

    @Insert("""
            INSERT INTO job_checkpoints (job_id, checkpoint_key, payload, created_at, updated_at)
            VALUES (#{jobId}, #{key}, #{payload}, #{now}, #{now})
            ON DUPLICATE KEY UPDATE
                payload = VALUES(payload),
                updated_at = VALUES(updated_at)
            """)
    int upsertCheckpoint(
            @Param("jobId") String jobId,
            @Param("key") String key,
            @Param("payload") String payload,
            @Param("now") long now
    );

    @Select("""
            SELECT text_content
            FROM job_text_inputs
            WHERE job_id = #{jobId}
              AND purged_at IS NULL
              AND expires_at > #{now}
            """)
    String findTextContent(@Param("jobId") String jobId, @Param("now") long now);

    @Insert("""
            INSERT INTO job_results (
                job_id, result_schema_version, result_json, result_hash, created_at
            ) VALUES (
                #{jobId}, 1, #{resultJson}, #{resultHash}, #{now}
            )
            ON DUPLICATE KEY UPDATE
                result_schema_version = VALUES(result_schema_version),
                result_json = VALUES(result_json),
                result_hash = VALUES(result_hash),
                created_at = VALUES(created_at),
                purged_at = NULL
            """)
    int upsertResult(
            @Param("jobId") String jobId,
            @Param("resultJson") String resultJson,
            @Param("resultHash") String resultHash,
            @Param("now") long now
    );

    @Insert("""
            INSERT INTO usage_events (
                id, user_id, source, job_id, task_type, provider, model,
                prompt_version, status, error_code, input_tokens, output_tokens,
                total_tokens, char_count, latency_ms, created_at
            ) VALUES (
                #{id}, #{userId}, 'job', #{jobId}, #{taskType},
                #{provider,jdbcType=VARCHAR}, #{model,jdbcType=VARCHAR},
                #{promptVersion,jdbcType=VARCHAR}, #{status}, #{errorCode,jdbcType=VARCHAR},
                #{inputTokens,jdbcType=INTEGER}, #{outputTokens,jdbcType=INTEGER},
                #{totalTokens,jdbcType=INTEGER}, #{charCount,jdbcType=INTEGER},
                #{latencyMs,jdbcType=INTEGER}, #{createdAt}
            )
            """)
    int insertUsage(UsageEvent event);
}
