package com.classnote.aiclassnoteasr.mapper;

import com.classnote.aiclassnoteasr.entity.UserAiProvider;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface UserAiProviderMapper {

    @Select("""
            SELECT id, user_id, name, provider, base_url, model, api_key_cipher, api_key_last4,
                   temperature_milli, max_output_tokens, created_at, updated_at
            FROM user_ai_provider
            WHERE user_id = #{userId}
            ORDER BY created_at ASC, id ASC
            """)
    List<UserAiProvider> listByUserId(String userId);

    @Select("""
            SELECT id, user_id, name, provider, base_url, model, api_key_cipher, api_key_last4,
                   temperature_milli, max_output_tokens, created_at, updated_at
            FROM user_ai_provider
            WHERE id = #{id} AND user_id = #{userId}
            """)
    UserAiProvider findByIdAndUserId(String id, String userId);

    @Insert("""
            INSERT INTO user_ai_provider (
                id, user_id, name, provider, base_url, model, api_key_cipher, api_key_last4,
                temperature_milli, max_output_tokens, created_at, updated_at
            ) VALUES (
                #{id}, #{userId}, #{name}, #{provider}, #{baseUrl}, #{model}, #{apiKeyCipher}, #{apiKeyLast4},
                #{temperatureMilli}, #{maxOutputTokens}, #{createdAt}, #{updatedAt}
            )
            """)
    int insert(UserAiProvider provider);

    @Update("""
            UPDATE user_ai_provider
            SET name = #{name}, provider = #{provider}, base_url = #{baseUrl}, model = #{model},
                api_key_cipher = #{apiKeyCipher}, api_key_last4 = #{apiKeyLast4},
                temperature_milli = #{temperatureMilli}, max_output_tokens = #{maxOutputTokens},
                updated_at = #{updatedAt}
            WHERE id = #{id} AND user_id = #{userId}
            """)
    int update(UserAiProvider provider);

    @Delete("DELETE FROM user_ai_provider WHERE id = #{id} AND user_id = #{userId}")
    int deleteByIdAndUserId(String id, String userId);
}
