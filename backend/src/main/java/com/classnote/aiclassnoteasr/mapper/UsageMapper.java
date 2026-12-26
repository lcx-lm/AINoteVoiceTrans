package com.classnote.aiclassnoteasr.mapper;

import com.classnote.aiclassnoteasr.entity.UsageTotals;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface UsageMapper {

    @Select("""
            SELECT
              (SELECT COUNT(*)
                 FROM ai_jobs
                WHERE user_id = #{userId}
                  AND created_at >= #{start}
                  AND created_at < #{end}) AS job_count,
              (SELECT COUNT(*)
                 FROM usage_events
                WHERE user_id = #{userId}
                  AND created_at >= #{start}
                  AND created_at < #{end}
                  AND task_type LIKE 'LLM%') AS generate_count,
              (SELECT COUNT(*)
                 FROM usage_events
                WHERE user_id = #{userId}
                  AND created_at >= #{start}
                  AND created_at < #{end}
                  AND task_type = 'ASR_TRANSCRIBE') AS asr_count,
              (SELECT COALESCE(SUM(input_tokens), 0)
                 FROM usage_events
                WHERE user_id = #{userId}
                  AND created_at >= #{start}
                  AND created_at < #{end}) AS input_tokens,
              (SELECT COALESCE(SUM(output_tokens), 0)
                 FROM usage_events
                WHERE user_id = #{userId}
                  AND created_at >= #{start}
                  AND created_at < #{end}) AS output_tokens,
              (SELECT COALESCE(SUM(total_tokens), 0)
                 FROM usage_events
                WHERE user_id = #{userId}
                  AND created_at >= #{start}
                  AND created_at < #{end}) AS total_tokens,
              (SELECT COALESCE(SUM(char_count), 0)
                 FROM usage_events
                WHERE user_id = #{userId}
                  AND created_at >= #{start}
                  AND created_at < #{end}
                  AND task_type = 'ASR_TRANSCRIBE') AS asr_char_count,
              (SELECT COUNT(*)
                 FROM usage_events
                WHERE user_id = #{userId}
                  AND created_at >= #{start}
                  AND created_at < #{end}
                  AND status = 'error') AS error_count
            """)
    UsageTotals findTotals(
            @Param("userId") String userId,
            @Param("start") long start,
            @Param("end") long end
    );
}
