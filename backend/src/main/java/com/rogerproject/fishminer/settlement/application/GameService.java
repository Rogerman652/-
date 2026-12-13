package com.rogerproject.fishminer.settlement.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.rogerproject.fishminer.common.web.ApiException;
import com.rogerproject.fishminer.gamedata.GameConfig;
import com.rogerproject.fishminer.settlement.domain.*;
import com.rogerproject.fishminer.settlement.persistence.GameRepository;
import com.rogerproject.fishminer.settlement.persistence.StoredOperation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

@Service
public class GameService {
    private final GameRepository repository;
    private final GameConfig config;
    private final Clock clock;

    public GameService(GameRepository repository, GameConfig config, Clock clock) {
        this.repository = repository;
        this.config = config;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void initialize(UUID playerId, UUID worldId, UUID characterId, String name, Instant now) {
        GameState state = engine().newGame(now.toEpochMilli());
        state.characterId = characterId;
        state.playerId = playerId;
        state.worldId = worldId;
        state.name = name;
        state.createdAtMs = state.lastCompletedAtMs = now.toEpochMilli();
        repository.insert(state);
    }

    // The aggregate spans several tables. Read a single committed version without advancing time.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> snapshot(UUID playerId) {
        GameState state = repository.find(playerId, false);
        return state == null ? null : view(state, engine()).snapshot();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> query(UUID player, String action, JsonNode args) {
        GameState state = requireCharacter(player, false);
        GameEngine engine = engine();
        try {
            return switch (action) {
                case "reports" -> repository.report(state, args.path("scope").asText());
                case "inventory" -> view(state, engine).inventoryPage(args);
                default -> engine.execute(state, action, args);
            };
        } catch (GameRejection refusal) {
            throw new ApiException(status(refusal.code), refusal.code, refusal.getMessage(), refusal.data);
        }
    }

    public record Result(int status, String code, String message, Map<String, Object> data) {}

    @Transactional
    public Result command(UUID player, String action, JsonNode args, UUID key) {
        GameState state = requireCharacter(player, true);
        byte[] hash = key == null ? null : fingerprint(action, args);
        if (key != null) {
            StoredOperation old = repository.operation(state, key);
            if (old != null) {
                if (!old.action().equals(action) || !MessageDigest.isEqual(old.hash(), hash)) {
                    throw new ApiException(409, "IDEMPOTENCY_CONFLICT", "该请求标识已用于其他操作");
                }
                if (old.status() != 202) {
                    return new Result(old.status(), old.code(), old.message(), old.data());
                }
            }
        }

        // Only sync may finish a previous batch. A command arriving during catch-up must be
        // retried after that boundary, otherwise it could run at a historical timestamp.
        boolean sync = "game/sync".equals(action);
        boolean recovering = state.catchupTargetAtMs != null;
        if (recovering && !sync) return pending(state, key, action, hash);

        long now = Math.max(clock.millis(), state.settledAtMs);
        GameEngine engine = engine();
        state.pendingResume |= sync && args.path("resume").asBoolean();
        state.stateVersion = Math.incrementExact(state.stateVersion);
        if (!engine.advance(state, now)) {
            repository.save(state);
            return pending(state, key, action, hash);
        }

        boolean resume = state.pendingResume;
        if (resume) {
            state.offlineFromMs = state.lastCompletedAtMs;
            state.offlineToMs = state.settledAtMs;
            state.pendingResume = false;
        }
        state.lastCompletedAtMs = state.settledAtMs;

        int http = 200;
        String code = "OK";
        String message = "操作成功";
        Map<String, Object> data = new LinkedHashMap<>();
        try {
            if (!sync) data.putAll(engine.execute(state, action, args));
        } catch (GameRejection refusal) {
            // A business refusal commits the previous activity's earnings. Infrastructure
            // failures escape this transaction and roll back the whole batch.
            http = status(refusal.code);
            if (http >= 500) throw new ApiException(http, refusal.code, refusal.getMessage());
            code = refusal.code;
            message = refusal.getMessage();
            data.putAll(refusal.data);
        }

        repository.save(state);
        GameView view = view(state, engine);
        data.put("snapshot", view.snapshot());
        if (sync) {
            view.syncDetails(data, args, resume);
            data.put("offline", resume ? repository.report(state, "offline") : null);
        }
        if (key != null) repository.recordOperation(state, key, action, hash, http, code, message, data);
        return new Result(http, code, message, data);
    }

    private Result pending(GameState state, UUID key, String action, byte[] hash) {
        Map<String, Object> progress = Map.of(
            "settledAtMs", state.settledAtMs, "targetAtMs", state.catchupTargetAtMs,
            "stateVersion", Long.toString(state.stateVersion));
        if (key != null) {
            repository.recordOperation(state, key, action, hash, 202, "SETTLING", "正在补算", progress);
        }
        return new Result(202, "SETTLING", "正在补算", progress);
    }

    private GameState requireCharacter(UUID player, boolean lock) {
        GameState state = repository.find(player, lock);
        if (state == null) throw new ApiException(404, "RESOURCE_NOT_FOUND", "请先创建角色");
        return state;
    }

    private GameEngine engine() {
        return new GameEngine(config.releases());
    }

    private GameView view(GameState state, GameEngine engine) {
        return new GameView(state, engine, config.version(state.configVersion));
    }

    private static int status(String code) {
        return switch (code) {
            case "ACTIVITY_CHANGED", "ATTEMPT_CHANGED", "IDEMPOTENCY_CONFLICT" -> 409;
            case "INVALID_INPUT" -> 400;
            case "RESOURCE_NOT_FOUND" -> 404;
            case "ACCESS_DENIED" -> 403;
            case "CONFIG_UNAVAILABLE" -> 503;
            case "REQUIREMENT_NOT_MET", "CULTIVATION_OVERFLOW" -> 422;
            default -> 500;
        };
    }

    static byte[] fingerprint(String action, JsonNode args) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(action.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            return digest.digest(canonical(args).toString().getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static JsonNode canonical(JsonNode value) {
        if (!value.isObject()) return value;
        var sorted = JsonNodeFactory.instance.objectNode();
        var names = new TreeSet<String>();
        value.fieldNames().forEachRemaining(names::add);
        for (String name : names) sorted.set(name, canonical(value.get(name)));
        return sorted;
    }
}
