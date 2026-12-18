ALTER TABLE activity_state
    ADD COLUMN study_boost_ms_num natural_number NOT NULL DEFAULT 0,
    ADD COLUMN study_boost_ms_den positive_integer NOT NULL DEFAULT 1,
    ADD COLUMN hunt_method_code text,
    ADD COLUMN hunt_skill_code text,
    ADD CONSTRAINT hunt_recipients CHECK (
        (hunt_method_code IS NULL AND hunt_skill_code IS NULL)
        OR (kind = 'HUNTING' AND hunt_method_code IS NOT NULL AND hunt_skill_code IS NOT NULL)
    );
