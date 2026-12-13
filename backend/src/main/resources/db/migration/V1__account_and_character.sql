CREATE TABLE player (
    player_id uuid PRIMARY KEY,
    login_name varchar(24) NOT NULL UNIQUE CHECK (login_name ~ '^[a-z0-9_]{4,24}$'),
    password_hash text NOT NULL,
    recovery_hash bytea NOT NULL CHECK (octet_length(recovery_hash) = 32),
    created_at timestamptz(3) NOT NULL,
    credentials_updated_at timestamptz(3) NOT NULL
);
CREATE TABLE web_session (
    token_hash bytea PRIMARY KEY CHECK (octet_length(token_hash) = 32),
    player_id uuid REFERENCES player,
    created_at timestamptz(3) NOT NULL,
    last_seen_at timestamptz(3) NOT NULL,
    expires_at timestamptz(3) NOT NULL,
    CHECK (created_at <= last_seen_at AND last_seen_at < expires_at)
);
CREATE INDEX session_owner ON web_session(player_id);
CREATE INDEX session_expiry ON web_session(expires_at);

CREATE TABLE game_world (
    world_id uuid PRIMARY KEY,
    code text NOT NULL UNIQUE CHECK (code <> ''),
    created_at timestamptz(3) NOT NULL
);
INSERT INTO game_world VALUES (gen_random_uuid(), 'default', CURRENT_TIMESTAMP);
CREATE TABLE config_release (
    version text PRIMARY KEY,
    profile text NOT NULL,
    effective_at timestamptz(3) NOT NULL,
    sha256 bytea NOT NULL CHECK (octet_length(sha256) = 32),
    UNIQUE (profile, effective_at)
);
CREATE TABLE game_character (
    character_id uuid PRIMARY KEY,
    player_id uuid NOT NULL REFERENCES player,
    world_id uuid NOT NULL REFERENCES game_world,
    name varchar(12) NOT NULL CHECK (char_length(name) BETWEEN 2 AND 12),
    stage_id text NOT NULL,
    config_version text NOT NULL REFERENCES config_release,
    state_version bigint NOT NULL CHECK (state_version >= 1),
    created_at timestamptz(3) NOT NULL,
    UNIQUE (player_id, world_id),
    UNIQUE (world_id, character_id),
    UNIQUE (player_id, world_id, character_id)
);

CREATE DOMAIN natural_number AS numeric CHECK (VALUE >= 0 AND VALUE < 'Infinity'::numeric AND VALUE = trunc(VALUE));
CREATE DOMAIN positive_integer AS numeric CHECK (VALUE > 0 AND VALUE < 'Infinity'::numeric AND VALUE = trunc(VALUE));
CREATE TABLE character_stats (
    world_id uuid NOT NULL,
    character_id uuid NOT NULL,
    hp bigint NOT NULL CHECK (hp >= 0),
    qi bigint NOT NULL CHECK (qi >= 0),
    cultivation_num natural_number NOT NULL,
    cultivation_den positive_integer NOT NULL,
    reserve_num natural_number NOT NULL,
    reserve_den positive_integer NOT NULL,
    talents jsonb NOT NULL CHECK (jsonb_typeof(talents) = 'object'
        AND talents ?& ARRAY['根骨','悟性','资质','福缘','灵魂力']
        AND talents - ARRAY['根骨','悟性','资质','福缘','灵魂力'] = '{}'::jsonb),
    PRIMARY KEY (world_id, character_id),
    FOREIGN KEY (world_id, character_id) REFERENCES game_character(world_id, character_id)
);
CREATE TABLE activity_state (
    world_id uuid NOT NULL,
    character_id uuid NOT NULL,
    activity_id uuid UNIQUE,
    kind text NOT NULL,
    target_id text,
    started_at timestamptz(3),
    settled_at timestamptz(3) NOT NULL,
    default_kind text,
    default_target_id text,
    PRIMARY KEY (world_id, character_id),
    FOREIGN KEY (world_id, character_id) REFERENCES game_character(world_id, character_id),
    CHECK ((kind = 'IDLE' AND activity_id IS NULL AND target_id IS NULL AND started_at IS NULL)
        OR (kind <> 'IDLE' AND activity_id IS NOT NULL AND started_at IS NOT NULL)),
    CHECK (default_kind IS NOT NULL OR default_target_id IS NULL)
);
CREATE TABLE inventory_stack (
    stack_id uuid PRIMARY KEY,
    world_id uuid NOT NULL,
    character_id uuid NOT NULL,
    item_id text NOT NULL,
    variant_key text NOT NULL,
    quantity bigint NOT NULL CHECK (quantity > 0),
    slot text CHECK (slot IS NULL OR quantity = 1),
    FOREIGN KEY (world_id, character_id) REFERENCES game_character(world_id, character_id)
);
CREATE UNIQUE INDEX inventory_bag ON inventory_stack(world_id, character_id, item_id, variant_key) WHERE slot IS NULL;
CREATE UNIQUE INDEX inventory_equipped ON inventory_stack(world_id, character_id, slot) WHERE slot IS NOT NULL;
CREATE TABLE character_art (
    world_id uuid NOT NULL,
    character_id uuid NOT NULL,
    art_id text NOT NULL,
    slot text,
    level integer NOT NULL CHECK (level > 0),
    xp_num natural_number NOT NULL,
    xp_den positive_integer NOT NULL,
    PRIMARY KEY (world_id, character_id, art_id),
    FOREIGN KEY (world_id, character_id) REFERENCES game_character(world_id, character_id)
);
CREATE UNIQUE INDEX equipped_art ON character_art(world_id, character_id, slot) WHERE slot IS NOT NULL;

CREATE TABLE operation_result (
    player_id uuid NOT NULL REFERENCES player,
    world_id uuid NOT NULL REFERENCES game_world,
    request_id uuid NOT NULL,
    character_id uuid,
    action text NOT NULL,
    params_hash bytea NOT NULL CHECK (octet_length(params_hash) = 32),
    status text NOT NULL,
    http_status smallint,
    result jsonb,
    created_at timestamptz(3) NOT NULL,
    completed_at timestamptz(3),
    PRIMARY KEY (player_id, world_id, request_id),
    FOREIGN KEY (player_id, world_id, character_id) REFERENCES game_character(player_id, world_id, character_id),
    CHECK (status = 'PENDING' OR
        (status = 'DONE' AND result IS NOT NULL AND http_status IS NOT NULL AND completed_at IS NOT NULL))
);
DO $$
BEGIN
    IF EXISTS (SELECT FROM pg_roles WHERE rolname = 'fishminer_app') THEN
        REVOKE ALL ON TABLE flyway_schema_history FROM fishminer_app;
    END IF;
END $$;
