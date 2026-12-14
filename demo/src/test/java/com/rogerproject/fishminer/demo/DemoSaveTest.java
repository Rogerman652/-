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

    @Test void methodUpgradeDoesNotRecountOldKillsOrLoseProgress() throws Exception {
        create();
        start("STUDY", "纳气诀");
        after(1800);
        start("HUNTING","灰狼");
        var old = after(6);
        assertEquals("0", old.at("/snapshot/wolfKills").asText());
        start("CULTIVATION",null);
        after(1800);
        now = config.releases().entrySet().stream().filter(e -> "test-v2".equals(e.getValue().path("version").asText()))
                .findFirst().orElseThrow().getKey();
        var upgraded = after(0).path("snapshot");
        assertEquals("0", upgraded.path("wolfKills").asText());
        assertEquals(3, upgraded.at("/arts/纳气诀/level").asInt());
        assertEquals(old.at("/snapshot/attributes/qi"), upgraded.at("/attributes/qi"));
        start("GATHERING", "铁矿石");
        after(450);
        start("CRAFTING", "铁锭");
        after(150);
        var target = Map.of("targetCode", "铁壁诀");
        var key = UUID.randomUUID();
        var learned = command("arts/learn",target,key);
        command("arts/equip",target,UUID.randomUUID());
        assertEquals(learned,command("arts/learn",target,key));
        start("HUNTING","灰狼");
        after(6);
        var saved = after(0).path("snapshot");
        assertEquals("铁壁诀",saved.path("equippedMethod").asText());
        assertEquals("1",saved.path("wolfKills").asText());
        assertEquals(3,saved.path("arts").size());
    }

    @Test void pillRetryAndRefiningSurviveReload() throws Exception {
        now = config.releases().lastKey();
        create();
        start("GATHERING", "凝血草");
        after(60);
        start("GATHERING", "聚灵草");
        after(150);
        start("CRAFTING", "聚灵丹");
        var stack = item(after(45), "聚灵丹");
        var input = Map.of("stackId",stack.path("stackId").asText(), "quantity","1");
        UUID key = UUID.randomUUID();
        var result = command("inventory/use",input,key);
        assertEquals(result,command("inventory/use",input,key));
        assertEquals("0",result.at("/snapshot/attributes/cultivation").asText());
        assertEquals("500",result.at("/snapshot/attributes/growth/power").asText());
        start("CULTIVATION",null);
        var saved = after(60).at("/snapshot/attributes");
        assertEquals("91",saved.path("cultivation").asText());
        assertEquals("475",saved.at("/growth/power").asText());
        assertEquals("14",saved.at("/growth/toxicity").asText());
        start("GATHERING", "凝血草");
        assertEquals(saved,after(30).at("/snapshot/attributes"));
    }

    @Test void huntingReloadKeepsLockedRoundLeftoverAndRetry() throws Exception {
        now = config.releases().lastKey();
        create();
        start("GATHERING", "凝血草");
        after(90);
        start("CRAFTING", "回血丹");
        after(60);
        UUID key = UUID.randomUUID();
        var request = Map.of("type","HUNTING","targetCode","灰狼");
        var opened = command("activities/start", request, key);
        assertEquals(665, opened.at("/snapshot/activity/huntRound/costCenti").asInt());
        assertEquals(500000, after(10).at("/snapshot/activity/progressPpm").asInt());
        assertEquals(9335, after(10).at("/snapshot/supplyCenti").asInt());
        assertEquals(opened, command("activities/start", request, key));
        var stopped = after(280).path("snapshot");
        assertEquals("15", stopped.path("wolfKills").asText());
        assertEquals(25, stopped.path("supplyCenti").asInt());
        assertEquals("CULTIVATION", stopped.at("/activity/type").asText());
        assertEquals(25, after(1).at("/snapshot/supplyCenti").asInt());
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
