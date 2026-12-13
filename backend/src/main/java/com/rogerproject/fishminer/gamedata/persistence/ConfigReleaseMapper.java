package com.rogerproject.fishminer.gamedata.persistence;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ConfigReleaseMapper {
    record Entry(String version, String profile, long timeMs, byte[] digest) {}

    @Select("""
            SELECT version, profile, (extract(epoch FROM effective_at) * 1000)::bigint AS "timeMs",
                   sha256 AS digest
            FROM config_release ORDER BY effective_at
            """)
    List<Entry> entries();

    @Insert("""
            INSERT INTO config_release (version, profile, effective_at, sha256)
            VALUES (#{version}, 'test', #{time}, #{digest})
            ON CONFLICT DO NOTHING
            """)
    void register(@Param("version") String version, @Param("time") Instant time, @Param("digest") byte[] digest);
}
