package com.classnote.aiclassnoteasr.mapper;

import com.classnote.aiclassnoteasr.entity.UserAiConfig;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface UserAiConfigMapper {

    @Select("""
            SELECT user_id, mode, provider, base_url, model, api_key_cipher, api_key_last4, provider_id,
                   temperature_milli, max_output_tokens, created_at, updated_at
            FROM user_ai_config
            WHERE user_id = #{userId}
            """)
    UserAiConfig findByUserId(String userId);

    @Insert("""
            INSERT INTO user_ai_config (
                user_id, mode, provider, base_url, model, api_key_cipher, api_key_last4, provider_id,
                temperature_milli, max_output_tokens, created_at, updated_at
            ) VALUES (
                #{userId}, #{mode}, #{provider}, #{baseUrl}, #{model}, #{apiKeyCipher}, #{apiKeyLast4}, #{providerId},
                #{temperatureMilli}, #{maxOutputTokens}, #{createdAt}, #{updatedAt}
            )
            ON DUPLICATE KEY UPDATE
                mode = VALUES(mode),
                provider = VALUES(provider),
                base_url = VALUES(base_url),
                model = VALUES(model),
                api_key_cipher = VALUES(api_key_cipher),
                api_key_last4 = VALUES(api_key_last4),
                provider_id = VALUES(provider_id),
                temperature_milli = VALUES(temperature_milli),
                max_output_tokens = VALUES(max_output_tokens),
                updated_at = VALUES(updated_at)
            """)
    int upsert(UserAiConfig config);

    @Delete("DELETE FROM user_ai_config WHERE user_id = #{userId}")
    int deleteByUserId(String userId);
}
