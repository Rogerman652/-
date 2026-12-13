package com.rogerproject.fishminer.auth.persistence;

import java.time.Instant;
import org.apache.ibatis.annotations.*;

@Mapper
public interface AuthMapper {
    record Account(String id, String account, String passwordHash, byte[] recoveryHash) {}
    record Session(String playerId, String account, Instant expiresAt) {}

    @Insert("""
            INSERT INTO player(player_id, login_name, password_hash, recovery_hash, created_at, credentials_updated_at)
            VALUES (gen_random_uuid(), #{account}, #{password}, #{recovery}, #{now}, #{now})
            ON CONFLICT(login_name) DO NOTHING
            """)
    int register(String account, String password, byte[] recovery, Instant now);

    @Select("""
            SELECT player_id::text, login_name, password_hash, recovery_hash
            FROM player WHERE login_name = #{account} FOR UPDATE
            """)
    Account lock(String account);

    @Update("""
            UPDATE player SET password_hash = #{password}, recovery_hash = #{recovery},
                credentials_updated_at = #{now} WHERE player_id = CAST(#{id} AS uuid)
            """)
    void updateCredentials(String id, String password, byte[] recovery, Instant now);

    @Insert("""
            INSERT INTO web_session(token_hash, player_id, created_at, last_seen_at, expires_at)
            VALUES (#{hash}, CAST(#{id,jdbcType=VARCHAR} AS uuid), #{now}, #{now}, #{expiresAt})
            """)
    void create(byte[] hash, String id, Instant now, Instant expiresAt);

    @Select(value = """
            WITH active AS (
                UPDATE web_session SET last_seen_at = greatest(last_seen_at, #{now})
                WHERE token_hash = #{hash} AND expires_at > #{now}
                   AND (player_id IS NULL OR last_seen_at + interval '24 hours' > #{now})
                RETURNING player_id, last_seen_at, expires_at
            )
            SELECT a.player_id::text, p.login_name, least(a.expires_at, a.last_seen_at + interval '24 hours')
            FROM active a LEFT JOIN player p ON p.player_id = a.player_id
            """, affectData = true)
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    Session touch(byte[] hash, Instant now);

    @Select("SELECT 1 FROM web_session WHERE token_hash = #{hash} AND player_id = CAST(#{id} AS uuid) FOR UPDATE")
    Integer checkOwner(byte[] hash, String id);

    @Delete("DELETE FROM web_session WHERE token_hash = #{hash}")
    int revoke(byte[] hash);

    @Delete("DELETE FROM web_session WHERE player_id = CAST(#{id} AS uuid)")
    void revokeAll(String id);
}
