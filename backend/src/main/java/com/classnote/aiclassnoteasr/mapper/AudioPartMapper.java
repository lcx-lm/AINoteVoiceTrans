package com.classnote.aiclassnoteasr.mapper;

import com.classnote.aiclassnoteasr.entity.AudioPart;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface AudioPartMapper {

    @Select("""
            SELECT id, user_id, lecture_uid, audio_revision, part_index,
                   expected_part_count, sha256, size_bytes, mime_type,
                   start_ms, duration_ms, overlap_before_ms,
                   storage_path, created_at
            FROM audio_parts
            WHERE user_id = #{userId}
              AND lecture_uid = #{lectureUid}
              AND audio_revision = #{audioRevision}
              AND part_index = #{partIndex}
            """)
    AudioPart findByIndex(
            @Param("userId") String userId,
            @Param("lectureUid") String lectureUid,
            @Param("audioRevision") int audioRevision,
            @Param("partIndex") int partIndex
    );

    @Select("""
            SELECT id, user_id, lecture_uid, audio_revision, part_index,
                   expected_part_count, sha256, size_bytes, mime_type,
                   start_ms, duration_ms, overlap_before_ms,
                   storage_path, created_at
            FROM audio_parts
            WHERE user_id = #{userId}
              AND lecture_uid = #{lectureUid}
              AND audio_revision = #{audioRevision}
            ORDER BY part_index ASC
            """)
    List<AudioPart> findByRevision(
            @Param("userId") String userId,
            @Param("lectureUid") String lectureUid,
            @Param("audioRevision") int audioRevision
    );

    @Select("""
            SELECT expected_part_count
            FROM audio_parts
            WHERE user_id = #{userId}
              AND lecture_uid = #{lectureUid}
              AND audio_revision = #{audioRevision}
            LIMIT 1
            """)
    Integer findExpectedPartCount(
            @Param("userId") String userId,
            @Param("lectureUid") String lectureUid,
            @Param("audioRevision") int audioRevision
    );

    @Insert("""
            INSERT INTO audio_parts (
                id, user_id, lecture_uid, audio_revision, part_index,
                expected_part_count, sha256, size_bytes, mime_type,
                start_ms, duration_ms, overlap_before_ms,
                storage_path, created_at
            ) VALUES (
                #{id}, #{userId}, #{lectureUid}, #{audioRevision}, #{partIndex},
                #{expectedPartCount}, #{sha256}, #{sizeBytes}, #{mimeType},
                #{startMs}, #{durationMs}, #{overlapBeforeMs},
                #{storagePath}, #{createdAt}
            )
            """)
    int insert(AudioPart part);
}