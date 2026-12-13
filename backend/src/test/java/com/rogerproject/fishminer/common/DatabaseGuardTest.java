package com.rogerproject.fishminer.common;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class DatabaseGuardTest {
    @Test
    void rejectsCrossEnvironmentBeforeMigration() {
        var env = new MockEnvironment()
                .withProperty("spring.datasource.username", "app")
                .withProperty("spring.flyway.user", "migration")
                .withProperty("spring.datasource.url", "jdbc:postgresql://localhost:5433/fishminer_test");
        assertThrows(IllegalStateException.class, () -> DatabaseGuard.validate(env));
        env.setActiveProfiles("test");
        assertDoesNotThrow(() -> DatabaseGuard.validate(env));
        env.setProperty("spring.flyway.url", "jdbc:postgresql://localhost:5432/fishminer_dev");
        assertThrows(IllegalStateException.class, () -> DatabaseGuard.validate(env));
        env.setProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/fishminer_dev");
        assertThrows(IllegalStateException.class, () -> DatabaseGuard.validate(env));
        env.setActiveProfiles("dev");
        assertDoesNotThrow(() -> DatabaseGuard.validate(env));
        env.setProperty("spring.flyway.user", "app");
        assertThrows(IllegalStateException.class, () -> DatabaseGuard.validate(env));
    }
}
