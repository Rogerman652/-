package com.rogerproject.fishminer.character.persistence;

import java.time.Instant;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CreationMapper {
    record Operation(String action, byte[] hash, String result) {}

    @Select("""
            SELECT w.world_id::text FROM player p CROSS JOIN game_world w
            WHERE p.player_id = CAST(#{player} AS uuid) AND w.code = 'default' FOR UPDATE OF p
            """)
    String lockPlayer(String player);

    @Select("""
            SELECT character_id::text FROM game_character
            WHERE player_id = CAST(#{player} AS uuid) AND world_id = CAST(#{world} AS uuid)
            FOR UPDATE
            """)
    String lockCharacter(String player, String world);

    @Select("""
            SELECT action, params_hash, result::text FROM operation_result
            WHERE player_id = CAST(#{player} AS uuid) AND world_id = CAST(#{world} AS uuid)
              AND request_id = CAST(#{key} AS uuid)
            """)
    Operation find(String player, String world, String key);

    @Insert("""
            INSERT INTO operation_result(player_id, world_id, request_id, character_id, action,
                    params_hash, status, http_status, result, created_at, completed_at)
            VALUES (CAST(#{player} AS uuid), CAST(#{world} AS uuid), CAST(#{key} AS uuid),
                    CAST(#{character} AS uuid), 'characters', #{hash}, 'DONE', 200,
                    CAST(#{result} AS jsonb), #{now}, #{now})
            """)
    void save(String player, String world, String key, String character, byte[] hash, String result, Instant now);
}
