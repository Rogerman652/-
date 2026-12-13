-- Only summary digests leave PostgreSQL. Session tokens must differ after a restore.
SET TIME ZONE 'UTC';
DO $$
BEGIN
    IF current_database() <> 'fishminer_dev'
       OR (SELECT count(*) FROM game_world WHERE code = 'default') <> 1
       OR NOT EXISTS (SELECT 1 FROM config_release WHERE profile = 'test')
       OR EXISTS (SELECT 1 FROM flyway_schema_history WHERE NOT success)
       OR EXISTS (SELECT 1 FROM game_character c
                  LEFT JOIN activity_state a USING (world_id, character_id)
                  LEFT JOIN character_stats s USING (world_id, character_id)
                  WHERE a.character_id IS NULL OR s.character_id IS NULL) THEN
        RAISE EXCEPTION 'Unexpected database, world, configuration, migration or role state';
    END IF;
END
$$;
SELECT max(installed_rank), count(*) FROM flyway_schema_history;
SELECT count(*) FROM game_character;
SELECT count(*), COALESCE(sum(quantity), 0) FROM inventory_stack;
CREATE TEMP TABLE verification (relation text, fingerprint text);
DO $$
DECLARE
    rel text;
BEGIN
    FOR rel IN SELECT tablename FROM pg_tables
               WHERE schemaname = 'public' AND tablename <> 'web_session'
    LOOP
        EXECUTE format(
            'INSERT INTO verification SELECT %L, encode(sha256(convert_to(
             COALESCE(string_agg(row_hash, '''' ORDER BY row_hash), ''''), ''UTF8'')), ''hex'')
             FROM (SELECT encode(sha256(convert_to(to_jsonb(t)::text, ''UTF8'')), ''hex'') AS row_hash
                   FROM public.%I t) AS hashes', rel, rel);
    END LOOP;
END
$$;
SELECT * FROM verification ORDER BY relation;
