package com.rogerproject.fishminer.demo;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rogerproject.fishminer.auth.persistence.AuthMapper;
import com.rogerproject.fishminer.character.persistence.CreationMapper;
import com.rogerproject.fishminer.settlement.domain.GameState;
import com.rogerproject.fishminer.settlement.persistence.StoredOperation;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** One writer, one local world. Sessions deliberately disappear on process restart. */
final class DemoStore implements AuthMapper, CreationMapper, AutoCloseable {
    static final class Data {
        public int format = 1;
        public UUID world = UUID.randomUUID();
        public Map<String,Account> accounts = new HashMap<>();
        public Map<UUID,GameState> characters = new HashMap<>();
        public Map<String,StoredOperation> operations = new HashMap<>();
        public Map<UUID,List<GameState.Segment>> segments = new HashMap<>();
    }

    private record Login(String player, Instant lastSeen, Instant expires) {}
    private final ObjectMapper json;
    private final Path file;
    private final FileChannel channel;
    private final FileLock lock;
    private Map<String,Login> sessions = new HashMap<>();
    private Map<String,Login> before;
    private Data committed;
    Data data;
    boolean dirty;

    DemoStore(Path folder, ObjectMapper json) throws IOException {
        this.json = json;
        Files.createDirectories(folder);
        file = folder.resolve("save.json");
        channel = FileChannel.open(folder.resolve("writer.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            lock = channel.tryLock();
        } catch (IOException | RuntimeException failure) {
            channel.close();
            throw failure;
        }
        if (lock == null) {
            channel.close();
            throw new IOException("此 Demo 存档正由另一进程使用");
        }
        try {
            committed = Files.exists(file) ? json.readValue(file.toFile(), Data.class) : new Data();
            if (committed.format != 1) throw new IOException("不支持该存档版本");
        } catch (IOException | RuntimeException e) {
            close();
            throw e;
        }
    }

    void begin() {
        // Detach the working copy so failed commands cannot leak partial state to later requests.
        data = json.convertValue(committed, Data.class);
        before = new HashMap<>(sessions);
        dirty = false;
    }

    void finish(boolean success) throws IOException {
        try {
            if (!success) {
                sessions = before;
                return;
            }
            if (!dirty) return;
            Path tmp = Files.createTempFile(file.getParent(), "save-", ".tmp");
            try {
                json.writeValue(tmp.toFile(), data);
                try (FileChannel out = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
                    out.force(true);
                }
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                committed = data;
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException | RuntimeException failure) {
            sessions = before;
            throw failure;
        } finally {
            data = null;
            before = null;
        }
    }

    @Override public void close() throws IOException {
        try { lock.release(); } finally { channel.close(); }
    }

    private Account byId(String id) {
        return data.accounts.values().stream().filter(row -> row.id().equals(id)).findFirst().orElse(null);
    }

    @Override public int register(String account, String password, byte[] recovery, Instant now) {
        if (data.accounts.containsKey(account)) return 0;
        data.accounts.put(account, new Account(UUID.randomUUID().toString(), account, password, recovery));
        dirty = true;
        return 1;
    }

    @Override public Account lock(String account) { return data.accounts.get(account); }

    @Override public void updateCredentials(String id, String password, byte[] recovery, Instant now) {
        String account = Objects.requireNonNull(byId(id)).account();
        data.accounts.put(account, new Account(id, account, password, recovery));
        dirty = true;
    }

    private static String key(byte[] hash) { return HexFormat.of().formatHex(hash); }

    @Override public void create(byte[] hash, String id, Instant now, Instant expiresAt) {
        sessions.values().removeIf(s -> !s.expires.isAfter(now));
        sessions.put(key(hash), new Login(id, now, expiresAt));
    }

    @Override public Session touch(byte[] hash, Instant now) {
        Login login = sessions.get(key(hash));
        if (login == null) return null;
        if (!login.expires.isAfter(now) || !login.lastSeen.plus(1, ChronoUnit.DAYS).isAfter(now)) {
            revoke(hash);
            return null;
        }
        Instant last = login.lastSeen.isAfter(now) ? login.lastSeen : now;
        sessions.put(key(hash), new Login(login.player, last, login.expires));
        Instant idle = last.plus(1, ChronoUnit.DAYS);
        return new Session(login.player, login.player == null ? null : byId(login.player).account(),
            idle.isBefore(login.expires) ? idle : login.expires);
    }

    @Override public Integer checkOwner(byte[] hash, String id) {
        Login session = sessions.get(key(hash));
        return session != null && id.equals(session.player) ? 1 : null;
    }

    @Override public int revoke(byte[] hash) { return sessions.remove(key(hash)) == null ? 0 : 1; }
    @Override public void revokeAll(String id) { sessions.values().removeIf(s -> id.equals(s.player)); }

    @Override public String lockPlayer(String player) { return byId(player) == null ? null : data.world.toString(); }
    @Override public String lockCharacter(String player, String world) {
        GameState state = data.characters.get(UUID.fromString(player));
        return state != null && state.worldId.toString().equals(world) ? state.characterId.toString() : null;
    }

    static String opKey(Object player, Object world, Object key) { return player + "/" + world + "/" + key; }

    @Override public Operation find(String player, String world, String key) {
        StoredOperation existing = data.operations.get(opKey(player, world, key));
        if (existing == null) return null;
        return new Operation(existing.action(), existing.hash(),
            json.createObjectNode().put("code", existing.code()).put("message", existing.message())
                .set("data", json.valueToTree(existing.data())).toString());
    }

    @Override public void save(String player, String world, String key, String character,
                               byte[] hash, String result, Instant now) {
        if (!character.equals(lockCharacter(player, world))) throw new IllegalStateException("存档归属不符");
        try {
            var created = json.readTree(result);
            data.operations.put(opKey(player, world, key), new StoredOperation("characters", hash, 200,
                created.path("code").asText(), created.path("message").asText(),
                json.convertValue(created.get("data"), new com.fasterxml.jackson.core.type.TypeReference<>() {})));
            dirty = true;
        } catch (IOException e) {
            throw new IllegalStateException("角色结果写入失败", e);
        }
    }
}
