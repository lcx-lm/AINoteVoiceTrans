package com.classnote.aiclassnoteasr.mapper;

import com.classnote.aiclassnoteasr.entity.JobResult;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface JobResultMapper {

    @Select("""
            SELECT job_id, result_schema_version, result_json, result_hash,
                   created_at, ack_client_time, purged_at
            FROM job_results
            WHERE job_id = #{jobId}
            """)
    JobResult findByJobId(@Param("jobId") String jobId);

    @Update("""
            UPDATE job_results
            SET ack_client_time = COALESCE(ack_client_time, #{clientTime})
            WHERE job_id = #{jobId}
              AND purged_at IS NULL
            """)
    int markAckClientTime(
            @Param("jobId") String jobId,
            @Param("clientTime") long clientTime
    );
}
