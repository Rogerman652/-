package com.rogerproject.fishminer.settlement.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rogerproject.fishminer.gamedata.GameConfig;
import com.rogerproject.fishminer.settlement.domain.Fraction;
import com.rogerproject.fishminer.settlement.domain.GameEngine;
import com.rogerproject.fishminer.settlement.domain.GameState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "SPRING_PROFILES_ACTIVE", matches = "test")
@Tag("integration")
class GamePersistenceIntegrationTest {
    @Autowired GameRepository repository;
    @Autowired GameConfig config;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate transactions;

    private static final long MIDNIGHT = Instant.parse("2026-12-11T16:00:00Z").toEpochMilli();
    private static final byte[] HASH = new byte[32];
    private final UUID key = UUID.randomUUID();
    private GameEngine engine;
    private UUID world;

    @BeforeEach
    void checkDatabase() {
        assertEquals("fishminer_test", db.queryForObject("SELECT current_database()", String.class));
        world = db.queryForObject("SELECT world_id FROM game_world WHERE code='default'", UUID.class);
        engine = new GameEngine(config.releases());
    }

    private UUID player() {
        UUID id = UUID.randomUUID();
        db.update("""
            INSERT INTO player(player_id,login_name,password_hash,recovery_hash,created_at,credentials_updated_at)
            VALUES (?,?,?,?,now(),now())
            """, id, "test" + id.toString().substring(0,8), "unusable", HASH);
        return id;
    }

    private GameState create(UUID player, UUID worldId) {
        var state = engine.newGame(MIDNIGHT - 30_000);
        state.playerId = player;
        state.worldId = worldId;
        state.characterId = UUID.randomUUID();
        state.name = "青岚";
        repository.insert(state);
        return state;
    }

    private void gather(GameState state) {
        engine.execute(state, "activities/start",
                json.createObjectNode().put("type", "GATHERING").put("targetCode", "凝血草"));
        state.stateVersion++;
        repository.save(state);
    }

    @Test
    void worldsAtomicRollbackAndMidnightResume() {
        transactions.executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            UUID player = player();
            UUID other = UUID.randomUUID();
            db.update("INSERT INTO game_world(world_id,code,created_at) VALUES(?,?,now())", other, "test-" + other);
            var second = create(player, other);
            var first = create(player, world);
            var another = create(player(), world);
            assertEquals(first.characterId, repository.find(player, true).characterId);
            gather(first);
            assertTrue(engine.advance(first, MIDNIGHT - 15_000));
            first.catchupTargetAtMs = MIDNIGHT;
            first.pendingResume = true;
            first.stateVersion++;
            repository.save(first);
            repository.recordOperation(first, key, "activities/stop", HASH, 202, "SETTLING", "", Map.of());

            var loaded = repository.find(player, true);
            assertEquals(202, repository.operation(loaded, key).status());
            assertNull(repository.operation(second, key));
            assertNull(repository.operation(another, key));
            assertEquals(new Fraction(1, 2), loaded.activity.progress);
            assertEquals(first.activity.seed, loaded.activity.seed);
            assertTrue(loaded.pendingResume);
            assertTrue(engine.advance(loaded, MIDNIGHT + 60_000));
            assertEquals(MIDNIGHT, loaded.settledAtMs);
            assertEquals(1, loaded.activity.roundNo);
            loaded.offlineFromMs = loaded.lastCompletedAtMs;
            loaded.offlineToMs = loaded.lastCompletedAtMs = loaded.settledAtMs;
            loaded.pendingResume = false;
            loaded.stateVersion++;
            repository.save(loaded);
            var after = repository.find(player, false);
            for (String scope : List.of("offline", "today", "current")) {
                var report = json.valueToTree(repository.report(after, scope));
                assertEquals("1", report.at("/totals/成功轮次").asText());
            }
            assertEquals(5, db.queryForObject("SELECT count(*) FROM inventory_stack WHERE world_id=? AND character_id=?",
                    Integer.class, other, second.characterId));
            assertEquals(0, db.queryForObject("SELECT count(*) FROM settlement_segment WHERE world_id=?", Integer.class, other));
        });
    }

    @Test
    void simultaneousReplayCreditsExactlyOneRoundAndRollbackDoesNotAdvance() throws Exception {
        UUID player = transactions.execute(tx -> {
            UUID id = player();
            gather(create(id, world));
            return id;
        });
        transactions.executeWithoutResult(tx -> {
            var state = repository.find(player, true);
            assertTrue(engine.advance(state, MIDNIGHT));
            state.stateVersion++;
            repository.save(state);
            repository.recordOperation(state, key, "activities/stop", HASH, 202, "SETTLING", "", Map.of());
            tx.setRollbackOnly();
        });
        var barrier = new CyclicBarrier(2);
        Callable<Long> race = () -> {
            barrier.await(10, TimeUnit.SECONDS);
            return transactions.execute(tx -> {
                db.execute("SET LOCAL lock_timeout='5s'");
                var state = repository.find(player, true);
                var old = repository.operation(state, key);
                if (old != null) {
                    assertEquals(200, old.status());
                    return Long.parseLong((String) old.data().get("rounds"));
                }
                assertEquals(0, state.activity.roundNo);
                assertTrue(engine.advance(state, MIDNIGHT));
                long rounds = state.activity.roundNo;
                engine.execute(state, "activities/stop",
                        json.createObjectNode().put("activityId", state.activity.activityId.toString()));
                state.stateVersion++;
                state.lastCompletedAtMs = state.settledAtMs;
                repository.save(state);
                repository.recordOperation(state, key, "activities/stop", HASH, 200,
                        "OK", "已停止", Map.of("rounds", Long.toString(rounds)));
                return rounds;
            });
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(race);
            var b = pool.submit(race);
            assertEquals(1L, a.get(15, TimeUnit.SECONDS));
            assertEquals(1L, b.get(15, TimeUnit.SECONDS));
        }
        transactions.executeWithoutResult(tx -> {
            var finalState = repository.find(player, false);
            assertNull(finalState.activity);
            assertEquals(3, finalState.stateVersion);
            assertEquals("1", json.valueToTree(repository.report(finalState, "today")).at("/totals/成功轮次").asText());
        });
    }
}
