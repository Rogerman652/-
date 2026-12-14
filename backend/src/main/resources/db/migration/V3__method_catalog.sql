ALTER TABLE game_character ADD COLUMN wolf_kills bigint NOT NULL DEFAULT 0 CHECK (wolf_kills >= 0);
