ALTER TABLE activity_state
    ADD COLUMN catchup_target_at timestamptz(3),
    ADD COLUMN last_completed_at timestamptz(3),
    ADD COLUMN offline_from_at timestamptz(3),
    ADD COLUMN offline_to_at timestamptz(3),
    ADD COLUMN pending_resume boolean NOT NULL DEFAULT false,
    ADD COLUMN progress_num numeric NOT NULL DEFAULT 0,
    ADD COLUMN progress_den numeric NOT NULL DEFAULT 1,
    ADD COLUMN round_no bigint NOT NULL DEFAULT 0 CHECK (round_no >= 0),
    ADD COLUMN event_no bigint NOT NULL DEFAULT 0 CHECK (event_no >= 0),
    ADD COLUMN rng_state jsonb,
    ADD COLUMN payload jsonb NOT NULL DEFAULT '{"format":1}',
    ADD CHECK (progress_num >= 0 AND progress_num < progress_den
               AND progress_num = trunc(progress_num) AND progress_den = trunc(progress_den)),
    ADD CHECK (catchup_target_at IS NULL OR catchup_target_at >= settled_at),
    ADD CHECK (last_completed_at <= settled_at),
    ADD CHECK ((offline_from_at IS NULL) = (offline_to_at IS NULL)
               AND (offline_to_at IS NULL OR offline_from_at <= offline_to_at AND offline_to_at <= settled_at));

-- V1 只有空闲角色，没有运行中的活动实例需要迁移随机状态。
UPDATE activity_state SET last_completed_at = settled_at;
ALTER TABLE activity_state ALTER COLUMN last_completed_at SET NOT NULL;
ALTER TABLE inventory_stack ADD COLUMN attributes jsonb NOT NULL DEFAULT '{}';

CREATE TABLE activity_run (
    world_id uuid NOT NULL,
    character_id uuid NOT NULL,
    activity_id uuid NOT NULL,
    kind text NOT NULL,
    target_id text,
    started_at timestamptz(3) NOT NULL,
    ended_at timestamptz(3),
    stop_reason text,
    gains jsonb NOT NULL,
    PRIMARY KEY (world_id, character_id, activity_id),
    FOREIGN KEY (world_id, character_id) REFERENCES game_character(world_id, character_id),
    CHECK (ended_at IS NULL OR ended_at >= started_at),
    CHECK ((ended_at IS NULL) = (stop_reason IS NULL))
);
CREATE INDEX activity_history ON activity_run (world_id, character_id, started_at);

CREATE TABLE settlement_segment (
    world_id uuid NOT NULL,
    character_id uuid NOT NULL,
    state_version bigint NOT NULL CHECK (state_version > 0),
    seq integer NOT NULL CHECK (seq >= 0),
    activity_id uuid NOT NULL,
    config_version text NOT NULL REFERENCES config_release(version),
    report_day date NOT NULL,
    started_at timestamptz(3) NOT NULL,
    ended_at timestamptz(3) NOT NULL CHECK (ended_at >= started_at),
    stop_reason text,
    gains jsonb NOT NULL,
    PRIMARY KEY (world_id, character_id, state_version, seq),
    FOREIGN KEY (world_id, character_id, activity_id)
        REFERENCES activity_run(world_id, character_id, activity_id)
);
CREATE INDEX settlement_day ON settlement_segment(world_id, character_id, report_day);
CREATE INDEX settlement_end ON settlement_segment(world_id, character_id, ended_at);
CREATE INDEX settlement_run ON settlement_segment(world_id, character_id, activity_id);

CREATE TABLE skill_progress (
    world_id uuid NOT NULL,
    character_id uuid NOT NULL,
    skill_id text NOT NULL,
    level integer NOT NULL CHECK (level BETWEEN 1 AND 100),
    xp_num numeric NOT NULL CHECK (xp_num >= 0 AND xp_num = trunc(xp_num)),
    xp_den numeric NOT NULL CHECK (xp_den > 0 AND xp_den = trunc(xp_den)),
    PRIMARY KEY (world_id, character_id, skill_id),
    FOREIGN KEY (world_id, character_id) REFERENCES game_character(world_id, character_id)
);
CREATE TABLE mastery (
    world_id uuid NOT NULL,
    character_id uuid NOT NULL,
    target_type text NOT NULL,
    target_id text NOT NULL,
    level integer NOT NULL CHECK (level BETWEEN 1 AND 100),
    xp_num numeric NOT NULL CHECK (xp_num >= 0 AND xp_num = trunc(xp_num)),
    xp_den numeric NOT NULL CHECK (xp_den > 0 AND xp_den = trunc(xp_den)),
    PRIMARY KEY (world_id, character_id, target_type, target_id),
    FOREIGN KEY (world_id, character_id) REFERENCES game_character(world_id, character_id)
);
CREATE TABLE learned_recipe (
    world_id uuid NOT NULL,
    character_id uuid NOT NULL,
    recipe_id text NOT NULL,
    PRIMARY KEY (world_id, character_id, recipe_id),
    FOREIGN KEY (world_id, character_id) REFERENCES game_character(world_id, character_id)
);
CREATE TABLE active_effect (
    world_id uuid NOT NULL,
    character_id uuid NOT NULL,
    effect_id text NOT NULL,
    expires_at timestamptz(3) NOT NULL,
    PRIMARY KEY (world_id, character_id, effect_id),
    FOREIGN KEY (world_id, character_id) REFERENCES game_character(world_id, character_id)
);
CREATE TABLE breakthrough_progress (
    world_id uuid NOT NULL,
    character_id uuid NOT NULL,
    target_id text NOT NULL,
    failures integer NOT NULL CHECK (failures >= 0),
    PRIMARY KEY (world_id, character_id, target_id),
    FOREIGN KEY (world_id, character_id) REFERENCES game_character(world_id, character_id)
);
CREATE TABLE breakthrough_attempt (
    world_id uuid NOT NULL,
    character_id uuid NOT NULL,
    attempt_id uuid NOT NULL,
    target_id text NOT NULL,
    fingerprint text NOT NULL,
    pill_id text,
    seed text NOT NULL,
    status text NOT NULL CHECK (status IN ('PENDING','CANCELLED','INVALID','DONE')),
    result jsonb,
    PRIMARY KEY (world_id, character_id, attempt_id),
    FOREIGN KEY (world_id, character_id) REFERENCES game_character(world_id, character_id),
    CHECK (status <> 'DONE' OR result IS NOT NULL)
);
CREATE UNIQUE INDEX breakthrough_pending ON breakthrough_attempt(world_id, character_id, target_id)
    WHERE status = 'PENDING';

CREATE TABLE combat_profile (
    world_id uuid NOT NULL,
    character_id uuid NOT NULL,
    hp_threshold_pct integer NOT NULL CHECK (hp_threshold_pct BETWEEN 0 AND 99),
    qi_threshold_pct integer NOT NULL CHECK (qi_threshold_pct BETWEEN 0 AND 99),
    stop_on_missing boolean NOT NULL,
    skill_ready_at timestamptz(3) NOT NULL,
    potion_ready_at timestamptz(3) NOT NULL,
    PRIMARY KEY (world_id, character_id),
    FOREIGN KEY (world_id, character_id) REFERENCES game_character(world_id, character_id)
);
-- M1 老档使用该版本已确认的首轮战斗设置，时间原点表示冷却已结束。
INSERT INTO combat_profile
SELECT world_id, character_id, 40, 0, true, 'epoch'::timestamptz, 'epoch'::timestamptz
FROM game_character;
