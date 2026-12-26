package com.classnote.aiclassnoteasr.mapper;

import com.classnote.aiclassnoteasr.entity.RefreshToken;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RefreshTokenMapper {

    @Insert("""
            INSERT INTO refresh_tokens (
                id, user_id, token_hash, issued_at, expires_at,
                revoked_at, replaced_by_id, client_label
            ) VALUES (
                #{id}, #{userId}, #{tokenHash}, #{issuedAt}, #{expiresAt},
                #{revokedAt}, #{replacedById}, #{clientLabel}
            )
            """)
    int insert(RefreshToken token);

    @Select("""
            SELECT id, user_id, token_hash, issued_at, expires_at,
                   revoked_at, replaced_by_id, client_label
            FROM refresh_tokens
            WHERE token_hash = #{tokenHash}
            """)
    RefreshToken findByTokenHash(String tokenHash);

    @Update("""
            UPDATE refresh_tokens
            SET revoked_at = #{revokedAt},
                replaced_by_id = #{replacedById}
            WHERE id = #{id}
              AND revoked_at IS NULL
            """)
    int markRotated(
            @Param("id") String id,
            @Param("revokedAt") long revokedAt,
            @Param("replacedById") String replacedById
    );

    @Update("""
            UPDATE refresh_tokens
            SET revoked_at = #{revokedAt}
            WHERE id = #{id}
              AND revoked_at IS NULL
            """)
    int revoke(
            @Param("id") String id,
            @Param("revokedAt") long revokedAt
    );

    @Update("""
            UPDATE refresh_tokens
            SET revoked_at = #{revokedAt}
            WHERE user_id = #{userId}
              AND revoked_at IS NULL
            """)
    int revokeAllActiveByUserId(
            @Param("userId") String userId,
            @Param("revokedAt") long revokedAt
    );
}