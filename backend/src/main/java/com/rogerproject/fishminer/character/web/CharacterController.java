package com.rogerproject.fishminer.character.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.rogerproject.fishminer.character.application.CreationService;
import com.rogerproject.fishminer.common.web.Api;
import com.rogerproject.fishminer.common.web.ApiResponse;
import com.rogerproject.fishminer.settlement.application.GameService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Collections;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/characters")
public class CharacterController {
    public record Create(@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 2, maxLength = 12, example = "青岚") String name) {}
    private final CreationService creation;
    private final GameService game;

    public CharacterController(CreationService creation, GameService game) {
        this.creation = creation;
        this.game = game;
    }

    @GetMapping("/me")
    @Operation(summary = "查询本人在默认世界的存档", description = "未建角时 snapshot 为 null，不推进结算。")
    public ResponseEntity<ApiResponse> me() {
        return Api.ok(Collections.singletonMap("snapshot", game.snapshot(Api.playerId())));
    }

    @PostMapping
    @Operation(summary = "创建角色", description = "同键同参重放原结果。换键重复创建返回原角色，created 为 false。")
    public ResponseEntity<ApiResponse> create(@RequestBody Create input, @RequestHeader("Idempotency-Key") String key)
            throws JsonProcessingException {
        var result = creation.create(Api.playerId(), Api.requestId(key), input.name());
        return Api.ok(result.message(), result.data());
    }
}
