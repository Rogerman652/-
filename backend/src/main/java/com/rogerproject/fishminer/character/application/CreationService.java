package com.rogerproject.fishminer.character.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rogerproject.fishminer.auth.domain.IdentityRules;
import com.rogerproject.fishminer.auth.domain.Tokens;
import com.rogerproject.fishminer.character.persistence.CreationMapper;
import com.rogerproject.fishminer.common.web.ApiException;
import com.rogerproject.fishminer.settlement.application.GameService;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CreationService {
    public record Result(String code, String message, Map<String, Object> data) {}
    private final CreationMapper mapper;
    private final GameService game;
    private final Clock clock;
    private final ObjectMapper json;

    public CreationService(CreationMapper mapper, GameService game, Clock clock, ObjectMapper json) {
        this.mapper = mapper;
        this.game = game;
        this.clock = clock;
        this.json = json;
    }

    @Transactional(rollbackFor = Exception.class)
    public Result create(UUID playerId, UUID requestId, String rawName) throws JsonProcessingException {
        String name = IdentityRules.name(rawName);
        String player = playerId.toString();
        String key = requestId.toString();
        byte[] fingerprint = Tokens.hash("characters:" + name);

        // 首次请求没有角色行可锁。已建角时再锁角色，避免和游戏操作抢占相同请求键。
        String world = mapper.lockPlayer(player);
        if (world == null) throw new ApiException(403, "ACCESS_DENIED", "无法进入默认世界");
        String existing = mapper.lockCharacter(player, world);
        var old = mapper.find(player, world, key);
        if (old != null) {
            if (!old.action().equals("characters") || !MessageDigest.isEqual(fingerprint, old.hash())) {
                throw new ApiException(409, "IDEMPOTENCY_CONFLICT", "请求标识已用于其他操作");
            }
            return json.readValue(old.result(), Result.class);
        }
        boolean created = existing == null;
        Instant now = Instant.ofEpochMilli(clock.millis());
        UUID characterId = created ? UUID.randomUUID() : UUID.fromString(existing);
        if (created) game.initialize(playerId, UUID.fromString(world), characterId, name, now);
        var result = new Result("OK", created ? "角色已创建" : "已载入原角色",
                Map.of("created", created, "snapshot", game.snapshot(playerId)));
        mapper.save(player, world, key, characterId.toString(), fingerprint, json.writeValueAsString(result), now);
        return result;
    }
}
