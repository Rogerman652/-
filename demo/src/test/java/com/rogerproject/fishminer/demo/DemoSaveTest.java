package com.rogerproject.fishminer.demo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rogerproject.fishminer.gamedata.GameConfig;
import com.rogerproject.fishminer.settlement.application.GameService;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class DemoSaveTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final GameConfig config = GameConfig.forTests(Path.of("../game-config"));
    private final UUID player = UUID.randomUUID();
    private final UUID character = UUID.randomUUID();
    private long now = 1_000_000;
    @TempDir Path folder;

    private GameService service(DemoStore store) {
        return new GameService(new DemoGames(store, JSON), config, Clock.fixed(Instant.ofEpochMilli(now), ZoneOffset.UTC));
    }

    // Open from disk for every operation, including each partial settlement.
    private JsonNode command(String action, Object input, UUID key) throws Exception {
        try (var store = new DemoStore(folder, JSON)) {
            store.begin();
            var result = service(store).command(player, action, JSON.valueToTree(input), key);
            store.finish(true);
            assertEquals(200, result.status(), result.message());
            // Compare the actual wire format. Java longs may deserialize as integers in untyped JSON maps.
            return JSON.readTree(JSON.writeValueAsBytes(result.data()));
        }
    }

    private JsonNode start(String type, String code) throws Exception {
        var args = JSON.createObjectNode().put("type",type).put("targetCode",code);
        return command("activities/start", args, UUID.randomUUID());
    }

    private JsonNode after(int seconds) throws Exception {
        now += seconds * 1000L;
        return command("game/sync", Map.of("resume",true), null);
    }

    private void create() throws Exception {
        try (var store = new DemoStore(folder, JSON)) {
            store.begin();
            service(store).initialize(player,store.data.world,character,"青岚", Instant.ofEpochMilli(now));
            store.finish(true);
        }
    }

    private JsonNode item(JsonNode data, String name) {
        for (var row : data.at("/snapshot/inventory")) {
            if (name.equals(row.path("name").asText())) return row;
        }
        throw new AssertionError("Missing item " + name);
    }

    @Test void reloadAcrossGatheringProductionEquipmentAndFirstBreakthrough() throws Exception {
        create();
        start("GATHERING", "铁矿石");
        after(180);
        start("CRAFTING", "铁锭");
        after(60);
        start("CRAFTING", "铁剑");
        JsonNode sword = item(after(60), "铁剑");
        var equipped = command("equipment/equip", Map.of("slot","武器","stackId",sword.path("stackId").asText()),UUID.randomUUID());
        assertTrue(equipped.at("/snapshot/attributes/attack").asInt() >= 17);
        start("GATHERING","凝血草");
        after(30 * 66);
        start("CRAFTING","回血丹");
        assertTrue(item(after(60),"回血丹").path("quantity").asLong() >= 1);
        start("STUDY","碎石掌");
        assertEquals(3, after(1800).at("/snapshot/arts/碎石掌/level").asInt());
        start("HUNTING","灰狼");
        assertTrue(item(after(6),"魔兽皮").path("quantity").asLong() >= 1);
        start("CULTIVATION",null);
        var ready = after(8400);
        assertEquals("660", ready.at("/snapshot/attributes/reserve").asText());
        for (int i=0; i<3; i++) {
            var preview = command("breakthrough/preview", Collections.singletonMap("pillCode",null),null);
            assertTrue(preview.path("available").asBoolean());
            var request = Map.of("attemptId",preview.path("attemptId").asText());
            var result = command("breakthrough/confirm",request,UUID.randomUUID());
            var retry = command("breakthrough/confirm",request,UUID.randomUUID());
            assertEquals(result.at("/snapshot/inventory"),retry.at("/snapshot/inventory"));
            if (result.path("success").asBoolean()) break;
        }
        assertEquals("斗者",after(0).at("/snapshot/realm").asText());
    }

    @Test void abortedBatchDoesNotLeakAndOriginalIntentReplaysFromDisk() throws Exception {
        create();
        var key = UUID.randomUUID();
        var target = Map.of("type","GATHERING","targetCode","凝血草");
        var original = command("activities/start",target,key);
        now += 30_000;
        try (var store = new DemoStore(folder,JSON)) {
            store.begin();
            service(store).command(player,"game/sync",JSON.createObjectNode(),null);
            store.finish(false);
        }
        var recovered = after(0);
        assertEquals("1",recovered.at("/snapshot/activity/roundNo").asText());
        assertEquals(original,command("activities/start",target,key));
        assertEquals("1",after(0).at("/snapshot/activity/roundNo").asText());
        assertEquals(character.toString(),recovered.at("/snapshot/characterId").asText());
    }
}
