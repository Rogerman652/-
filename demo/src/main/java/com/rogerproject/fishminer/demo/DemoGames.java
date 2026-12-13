package com.rogerproject.fishminer.demo;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rogerproject.fishminer.settlement.domain.GameState;
import com.rogerproject.fishminer.settlement.persistence.*;
import java.time.LocalDate;
import java.util.*;

class DemoGames extends GameRepository {
    private final DemoStore store;
    private final ObjectMapper json;

    DemoGames(DemoStore store, ObjectMapper json) {
        super(null, json);
        this.store = store;
        this.json = json;
    }

    @Override public GameState find(UUID playerId, boolean lock) {
        var s = store.data.characters.get(playerId);
        if (s != null && (!playerId.equals(s.playerId) || !store.data.world.equals(s.worldId))) {
            throw new IllegalStateException("存档归属不符");
        }
        return s;
    }

    @Override public void insert(GameState s) {
        if (!store.data.world.equals(s.worldId) || store.data.characters.putIfAbsent(s.playerId, s) != null) {
            throw new IllegalStateException("无法创建重复角色");
        }
        store.dirty = true;
    }

    @Override public void save(GameState s) {
        if (find(s.playerId, true) != s) throw new IllegalStateException("无效存档");
        store.data.segments.computeIfAbsent(s.characterId, id -> new ArrayList<>()).addAll(s.segments);
        store.dirty = true;
    }

    @Override public StoredOperation operation(GameState s, UUID key) {
        return store.data.operations.get(DemoStore.opKey(s.playerId, s.worldId, key));
    }

    @Override public void recordOperation(GameState s, UUID key, String action, byte[] hash, int status,
            String code, String message, Map<String,Object> data) {
        store.data.operations.put(DemoStore.opKey(s.playerId, s.worldId, key),
            new StoredOperation(action, hash, status, code, message, data));
        store.dirty = true;
    }

    @Override protected List<String> segments(GameState s, String scope, LocalDate day) {
        List<String> result = new ArrayList<>();
        for (var seg : store.data.segments.getOrDefault(s.characterId, List.of())) {
            boolean include = switch (scope) {
                case "current" -> s.activity != null && seg.activityId.equals(s.activity.activityId);
                case "today" -> day.toString().equals(seg.day);
                case "offline" -> s.offlineFromMs != null && seg.toMs > s.offlineFromMs && seg.toMs <= s.offlineToMs;
                default -> false;
            };
            if (include) {
                try { result.add(json.writeValueAsString(seg)); }
                catch (JsonProcessingException e) { throw new IllegalStateException("报告编码失败", e); }
            }
        }
        return result;
    }
}
