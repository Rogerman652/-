package com.rogerproject.fishminer.settlement.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rogerproject.fishminer.gamedata.GameConfig;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MasterRealmTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final GameConfig CONFIG = GameConfig.forTests(Path.of("../game-config"));
    private static final long CUT = CONFIG.releases().entrySet().stream()
            .filter(e -> "test-v6".equals(e.getValue().path("version").asText())).findFirst().orElseThrow().getKey();
    private static final long HOUR = 3_600_000L;
    private int roll;
    private final Draw draw = (seed, number, key) -> roll;
    private final GameEngine engine = new GameEngine(CONFIG.releases(), () -> 0L, 10000, draw);
    private final GameState s = engine.newGame(CUT);
    private final Rules r = new Rules(s, CONFIG.version("test-v6"), draw);

    private Map<String,Object> preview(boolean pill) {
        var args = JSON.createObjectNode();
        if (pill) args.put("pillCode", "筑基丹");
        return engine.execute(s, "breakthrough/preview", args);
    }

    private Map<String,Object> submit(String action, Object id) {
        return engine.execute(s, "breakthrough/" + action, JSON.createObjectNode().put("attemptId", id.toString()));
    }

    private void ready(int copies) {
        s.stageIndex = 5;
        s.cultivation = r.required();
        s.reserve = r.cap();
        r.give("聚灵草", 40L * copies, 0, false);
        r.give("铁锭", 10L * copies, 0, false);
    }

    @Test void threeDayBudgetAndCapMatchAcrossSyncBoundaries() {
        s.stageIndex = 6;
        assertEquals(125, Growth.dose(r));
        engine.execute(s, "activities/start", JSON.createObjectNode().put("type", "CULTIVATION"));
        var whole = JSON.convertValue(s, GameState.class);
        int stage = 6;
        for (int hours : new int[]{12, 28, 48}) {
            assertTrue(engine.advance(s, CUT + hours * HOUR - 1000));
            assertEquals(stage, s.stageIndex);
            assertFalse(r.full());
            assertTrue(engine.advance(s, CUT + hours * HOUR + 1000));
            if (hours < 48) assertEquals(++stage, s.stageIndex);
            else assertTrue(r.full());
        }
        assertEquals(new Fraction(3047230), s.cultivation);
        assertNull(preview(false).get("attemptId"));
        assertTrue(engine.advance(whole, CUT + 72 * HOUR));
        assertTrue(engine.advance(s, CUT + 72 * HOUR));
        assertEquals(8, whole.stageIndex);
        assertEquals(new Fraction(609446), s.reserve);
        assertEquals(s.reserve, whole.reserve);
        assertEquals(s.cultivation, whole.cultivation);
        assertNull(s.activity);
        assertNull(whole.activity);
    }

    @Test void continuousTrainingAcrossUpgradeMatchesSeparateSyncsAndStopsBeforeManualBreakthrough() {
        var whole = engine.newGame(CUT - HOUR);
        whole.stageIndex = 5;
        whole.cultivation = new Fraction(180000);
        engine.execute(whole, "activities/start", JSON.createObjectNode().put("type", "CULTIVATION"));
        var split = JSON.convertValue(whole, GameState.class);
        assertTrue(engine.advance(whole, CUT + 2 * HOUR));
        for (long time : new long[]{CUT - 1, CUT, CUT + 300001, CUT + 2 * HOUR}) {
            assertTrue(engine.advance(split, time));
        }
        assertEquals("test-v6", whole.configVersion);
        assertEquals(5, whole.stageIndex);
        assertEquals(new Fraction(39502), whole.reserve);
        assertNull(whole.activity);
        assertNull(split.activity);
        assertEquals(whole.cultivation, split.cultivation);
        assertEquals(whole.reserve, split.reserve);
        assertEquals(whole.mastery.keySet(), split.mastery.keySet());
    }

    @Test void legacyCapSurvivesUpgradeAndOldPlanRequiresNewPreview() {
        var old = engine.newGame(CUT - 1);
        old.stageIndex = 5;
        old.cultivation = new Fraction(197510);
        old.reserve = new Fraction(39502);
        old.power = new Fraction(250);
        old.toxicity = new Fraction(15);
        assertNull(engine.execute(old, "breakthrough/preview", JSON.createObjectNode()).get("attemptId"));
        old.settledAtMs = CUT + 1000;
        assertTrue(engine.advance(old, CUT + 2000));
        assertEquals("test-v6", old.configVersion);
        assertEquals(new Fraction(197510), old.cultivation);
        assertEquals(new Fraction(39502), old.reserve);
        assertEquals(new Fraction(250), old.power);
        assertEquals(new Fraction(15), old.toxicity);
        assertEquals(1, old.mastery.get("筑基丹").level);
        var first = engine.newGame(CUT - 1);
        first.stageIndex = 2;
        first.cultivation = new Fraction(8470);
        var rules = new Rules(first, CONFIG.version("test-v5"), draw);
        rules.give("凝血草", 20, 0, false);
        var id = engine.execute(first, "breakthrough/preview", JSON.createObjectNode()).get("attemptId");
        assertTrue(engine.advance(first, CUT));
        assertThrows(GameRejection.class, () -> engine.execute(first, "breakthrough/confirm",
                JSON.createObjectNode().put("attemptId", id.toString())));
        assertEquals(20, rules.owned("凝血草"));
        assertEquals(0, first.failures);
    }

    @Test void missingCancelledAndChangedAttemptsNeverCharge() {
        ready(1);
        assertEquals("筑基丹", JSON.valueToTree(preview(true)).at("/missing/0/itemCode").asText());
        assertThrows(GameRejection.class, () -> engine.execute(s, "breakthrough/preview",
                JSON.createObjectNode().put("pillCode", "聚气散")));
        var cancelled = preview(false).get("attemptId");
        submit("cancel", cancelled);
        assertThrows(GameRejection.class, () -> submit("confirm", cancelled));
        var id = preview(false).get("attemptId");
        r.remove(r.stack("铁锭", ""), 1);
        assertThrows(GameRejection.class, () -> submit("confirm", id));
        assertEquals("1", JSON.valueToTree(preview(false)).at("/missing/0/shortage").asText());
        assertEquals(40, r.owned("聚灵草"));
        assertEquals(9, r.owned("铁锭"));
        assertEquals(0, s.failures);
    }

    @Test void fourTriesWithoutPillsAndReplayAcrossSuccess() {
        ready(4);
        roll = 999999;
        for (int chance : new int[]{750000, 850000, 950000, 1000000}) {
            var plan = preview(false);
            assertEquals("斗师", plan.get("targetRealm"));
            assertEquals(chance, plan.get("successPpm"));
            assertEquals("9876", plan.get("loss"));
            var id = plan.get("attemptId");
            var result = submit("confirm", id);
            assertEquals(result, submit("confirm", id));
            assertEquals(chance == 1000000, result.get("success"));
            if (chance < 1000000) assertEquals("9876", result.get("restored"));
        }
        assertEquals(6, s.stageIndex);
        assertEquals(new Fraction(39502 - 3 * 9876), s.cultivation);
        assertEquals(Fraction.ZERO, s.reserve);
        assertEquals(0, s.failures);
        assertEquals(0, r.owned("聚灵草"));
        assertEquals(0, r.owned("铁锭"));
    }

    @Test void pillBonusAndPartialReserve() {
        ready(2);
        r.give("筑基丹", 2, 0, false);
        s.reserve = new Fraction(100);
        roll = 950000;
        var plan = preview(true);
        assertEquals(950000, plan.get("successPpm"));
        assertEquals("100", submit("confirm", plan.get("attemptId")).get("restored"));
        assertEquals(new Fraction(187734), s.cultivation);
        assertNull(preview(true).get("attemptId"));
        s.cultivation = r.required();
        assertEquals(850000, preview(false).get("successPpm"));
        var retry = preview(true);
        assertEquals(1000000, retry.get("successPpm"));
        assertEquals(true, submit("confirm", retry.get("attemptId")).get("success"));
        assertEquals(0, r.owned("筑基丹"));
    }

    @Test void craftOptionalPillAtLevelTen() {
        var recipe = JSON.createObjectNode().put("type", "CRAFTING").put("targetCode", "筑基丹");
        r.give("聚灵草", 10, 0, false);
        r.give("凝血草", 5, 0, false);
        r.give("一阶魔核", 2, 0, false);
        assertThrows(GameRejection.class, () -> engine.execute(s, "activities/start", recipe));
        s.skills.get("炼丹").level = 10;
        var plan = engine.execute(s, "activities/preview", recipe);
        assertEquals(900000, plan.get("successPpm"));
        assertEquals(120000L, plan.get("periodMs"));
        engine.execute(s, "activities/start", recipe);
        assertTrue(engine.advance(s, CUT + 120000));
        assertEquals(1, r.owned("筑基丹"));
        assertEquals(0, r.owned("一阶魔核"));
        assertThrows(GameRejection.class, () -> engine.execute(s, "inventory/use", JSON.createObjectNode()
                .put("stackId", r.stack("筑基丹","").stackId.toString()).put("quantity", "1")));
        assertEquals(1, r.owned("筑基丹"));
    }
}
