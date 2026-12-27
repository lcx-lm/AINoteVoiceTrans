package com.classnote.aiclassnoteasr.mapper;

import com.classnote.aiclassnoteasr.entity.User;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface UserMapper {

    @Select("""
            SELECT id, username, real_name, phone, student_id, college, gender, password_hash, disabled,
                   daily_job_limit, daily_generate_limit, daily_token_limit, created_at
            FROM users
            WHERE username = #{username}
            """)
    User findByUsername(String username);

    @Select("""
            SELECT id, username, real_name, phone, student_id, college, gender, password_hash, disabled,
                   daily_job_limit, daily_generate_limit, daily_token_limit, created_at
            FROM users
            WHERE id = #{id}
            """)
    User findById(String id);

    @Select("""
            SELECT id, username, real_name, phone, student_id, college, gender, password_hash, disabled,
                   daily_job_limit, daily_generate_limit, daily_token_limit, created_at
            FROM users
            WHERE id = #{id}
            FOR UPDATE
            """)
    User findByIdForUpdate(String id);

    @Insert("""
            INSERT INTO users (
                id, username, real_name, phone, student_id, college, gender, password_hash, disabled,
                daily_job_limit, daily_generate_limit, daily_token_limit, created_at
            ) VALUES (
                #{id}, #{username}, #{realName}, #{phone}, #{studentId}, #{college}, #{gender}, #{passwordHash}, #{disabled},
                #{dailyJobLimit}, #{dailyGenerateLimit}, #{dailyTokenLimit}, #{createdAt}
            )
            """)
    int insert(User user);

    @Select("""
            SELECT id, username, real_name, phone, student_id, college, gender, password_hash, disabled,
                   daily_job_limit, daily_generate_limit, daily_token_limit, created_at
            FROM users
            WHERE student_id = #{studentId}
            """)
    User findByStudentId(String studentId);

    @Select("""
            SELECT id, username, real_name, phone, student_id, college, gender, password_hash, disabled,
                   daily_job_limit, daily_generate_limit, daily_token_limit, created_at
            FROM users
            WHERE student_id = #{studentId} AND real_name = #{realName} AND phone = #{phone}
            """)
    User findByStudentIdAndProfile(@org.apache.ibatis.annotations.Param("studentId") String studentId,
                                   @org.apache.ibatis.annotations.Param("realName") String realName,
                                   @org.apache.ibatis.annotations.Param("phone") String phone);

    @org.apache.ibatis.annotations.Update("""
            UPDATE users
            SET password_hash = #{passwordHash}
            WHERE id = #{id}
            """)
    int updatePasswordHash(@org.apache.ibatis.annotations.Param("id") String id,
                           @org.apache.ibatis.annotations.Param("passwordHash") String passwordHash);

    @org.apache.ibatis.annotations.Update("""
            UPDATE users
            SET username = #{username}, real_name = #{realName}, student_id = #{studentId},
                college = #{college}, phone = #{phone}, gender = #{gender}
            WHERE id = #{id}
            """)
    int updateProfile(@org.apache.ibatis.annotations.Param("id") String id,
                      @org.apache.ibatis.annotations.Param("username") String username,
                      @org.apache.ibatis.annotations.Param("realName") String realName,
                      @org.apache.ibatis.annotations.Param("studentId") String studentId,
                      @org.apache.ibatis.annotations.Param("college") String college,
                      @org.apache.ibatis.annotations.Param("phone") String phone,
                      @org.apache.ibatis.annotations.Param("gender") String gender);
}
