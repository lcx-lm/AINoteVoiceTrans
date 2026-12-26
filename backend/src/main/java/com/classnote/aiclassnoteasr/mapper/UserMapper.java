package com.classnote.aiclassnoteasr.mapper;

import com.classnote.aiclassnoteasr.entity.User;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface UserMapper {

    @Select("""
            SELECT id, username, password_hash, disabled,
                   daily_job_limit, daily_generate_limit, daily_token_limit, created_at
            FROM users
            WHERE username = #{username}
            """)
    User findByUsername(String username);

    @Select("""
            SELECT id, username, password_hash, disabled,
                   daily_job_limit, daily_generate_limit, daily_token_limit, created_at
            FROM users
            WHERE id = #{id}
            """)
    User findById(String id);

    @Select("""
            SELECT id, username, password_hash, disabled,
                   daily_job_limit, daily_generate_limit, daily_token_limit, created_at
            FROM users
            WHERE id = #{id}
            FOR UPDATE
            """)
    User findByIdForUpdate(String id);

    @Insert("""
            INSERT INTO users (
                id, username, password_hash, disabled,
                daily_job_limit, daily_generate_limit, daily_token_limit, created_at
            ) VALUES (
                #{id}, #{username}, #{passwordHash}, #{disabled},
                #{dailyJobLimit}, #{dailyGenerateLimit}, #{dailyTokenLimit}, #{createdAt}
            )
            """)
    int insert(User user);
}
