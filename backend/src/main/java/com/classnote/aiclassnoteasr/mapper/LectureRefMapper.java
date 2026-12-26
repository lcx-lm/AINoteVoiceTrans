package com.classnote.aiclassnoteasr.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface LectureRefMapper {

    @Insert("""
            INSERT INTO lecture_refs (
                user_id, lecture_uid, delete_requested_at, created_at, updated_at
            ) VALUES (
                #{userId}, #{lectureUid}, NULL, #{now}, #{now}
            )
            ON DUPLICATE KEY UPDATE
                updated_at = #{now},
                delete_requested_at = NULL
            """)
    int upsert(
            @Param("userId") String userId,
            @Param("lectureUid") String lectureUid,
            @Param("now") long now
    );

    @Select("""
            SELECT COUNT(1)
            FROM lecture_refs
            WHERE user_id = #{userId}
              AND lecture_uid = #{lectureUid}
            """)
    int countByUserAndLecture(
            @Param("userId") String userId,
            @Param("lectureUid") String lectureUid
    );
}