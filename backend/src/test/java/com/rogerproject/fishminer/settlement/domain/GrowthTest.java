package com.rogerproject.fishminer.settlement.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rogerproject.fishminer.gamedata.GameConfig;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GrowthTest {
    static final ObjectMapper JSON = new ObjectMapper();
    static final GameConfig CONFIG = GameConfig.forTests(Path.of("../game-config"));
    static final long CUT = CONFIG.releases().entrySet().stream()
            .filter(e -> "test-v4".equals(e.getValue().path("version").asText())).findFirst().orElseThrow().getKey();
    static final Draw LOW = (seed, number, key) -> 0;
    final GameEngine engine = new GameEngine(CONFIG.releases(), () -> 0L, 10000, LOW);
    final GameState s = engine.newGame(CUT);
    final Rules r = new Rules(s, CONFIG.version("test-v4"), LOW);

    void train(GameState state) {
        engine.execute(state, "activities/start", JSON.createObjectNode().put("type","CULTIVATION"));
    }

    void take(int count) {
        engine.execute(s, "inventory/use", JSON.createObjectNode()
                .put("stackId", r.stack("聚灵丹","").stackId.toString()).put("quantity", Integer.toString(count)));
    }

    @Test void basePacingAcrossBothRealms() {
        for (int realm = 0; realm < 2; realm++) {
            var state = engine.newGame(CUT);
            state.stageIndex = 3 * realm;
            train(state);
            long target = CUT + (realm == 0 ? 120 : 840) * 60000L;
            assertTrue(engine.advance(state, target - 50));
            assertEquals(3 * realm + 2, state.stageIndex);
            assertEquals(Fraction.ZERO, state.reserve);
            assertTrue(engine.advance(state, target));
            assertTrue(state.reserve.compareTo(Fraction.ZERO) > 0);
            assertTrue(engine.advance(state, target + 86400000));
            assertNull(state.activity);
            assertEquals(new Fraction(realm == 0 ? 1694 : 39502), state.reserve);
        }
    }

    @Test void progressNodesAndMethodPreviewUseCurrentStage() {
        int[] expected = {660,678,720,792,900,900,900};
        int index = 0;
        for (int pct : new int[]{0,20,40,55,70,80,90}) {
            s.cultivation = r.required().mul(pct).div(100);
            assertEquals(new Fraction(expected[index++],10), new Growth(r).rate);
        }
        s.power = new Fraction(500);
        for (int level : new int[]{3,5,7,10}) {
            s.arts.get("纳气诀").level = level;
            assertEquals(Map.of(3,50000L,5,100000L,7,150000L,10,200000L).get(level),
                    new Growth(r).view().get("methodBonusPpm"));
        }
        assertEquals(new Fraction(722,5), new Growth(r).rate);
        s.arts.put("铁壁诀", new GameState.Progress());
        var catalog = JSON.valueToTree(engine.methodCatalog(s));
        assertEquals("128.2", catalog.at("/铁壁诀/after/cultivationPerMinute").asText());
        assertEquals("纳气诀", s.equippedMethod);
        s.cultivation = r.required().mul(7).div(10);
        // 60 × (1 + 19% + 40%) + 60 × (20% + 20%) / 3 + 25
        assertEquals(new Fraction(642,5), new Growth(r).rate);
    }

    @Test void doseLimitIsAtomicAndIncludesExactToxicityBoundary() {
        r.give("聚灵丹", 10, 0, false);
        var overflow = assertThrows(GameRejection.class, () -> take(5));
        assertEquals("4", overflow.data.get("maxUsable"));
        assertEquals(10, r.owned("聚灵丹"));
        take(4);
        assertEquals(new Fraction(2000), s.power);
        assertEquals(new Fraction(60), s.toxicity);
        assertEquals(Fraction.ZERO, s.cultivation);
        engine.advance(s, CUT + 60000);
        assertEquals(new Fraction(2000), s.power);
        s.stageIndex = 3;
        s.power = Fraction.ZERO;
        s.toxicity = new Fraction(65);
        assertEquals("2", assertThrows(GameRejection.class, () -> take(3)).data.get("maxUsable"));
        assertEquals(new Fraction(65), s.toxicity);
        take(2);
        assertEquals(new Fraction(500), s.power);
        assertEquals(new Fraction(95), s.toxicity);
        assertEquals("0", assertThrows(GameRejection.class, () -> take(1)).data.get("maxUsable"));
        assertEquals(4, r.owned("聚灵丹"));
    }

    @Test void toxicityStepsRefineAtExactRatesAndStopAtPowerExhaustion() {
        s.stageIndex = 5;
        s.power = new Fraction(2000);
        s.toxicity = new Fraction(95);
        train(s);
        int[] factors = {250000,500000,750000,900000,1000000};
        int i = 0;
        for (int minutes : new int[]{0,15,35,55,75}) {
            assertTrue(engine.advance(s, CUT + minutes * 60000L));
            assertEquals((long) factors[i++], new Growth(r).view().get("factorPpm"));
        }
        assertEquals(new Fraction(3325,4), s.power);
        assertTrue(engine.advance(s, CUT + 109 * 60000L));
        assertEquals(Fraction.ZERO, s.power);
        assertEquals(Fraction.ZERO, s.toxicity);
        assertEquals("0", new Growth(r).view().get("refinePerMinute"));
    }

    @Test void storeOnlyDetoxesAndNeverConsumesPower() {
        s.stageIndex = 2;
        s.cultivation = r.required();
        r.give("聚灵丹", 1, 0, false);
        take(1);
        train(s);
        engine.advance(s, CUT + 60000);
        assertEquals(new Fraction(500), s.power);
        assertEquals(new Fraction(14), s.toxicity);
        assertEquals(new Fraction(405,4), s.reserve);
    }

    @Test void splitAndWholeMatchThroughMidnightBuffExhaustionAndAutoPromotion() {
        long begin = Instant.parse("2026-12-14T15:59:01Z").toEpochMilli();
        s.settledAtMs = begin;
        s.arts.get("纳气诀").level = 7;
        s.buffUntilMs = begin + 1123456;
        r.give("聚灵丹", 3, 0, false);
        take(3);
        train(s);
        var split = JSON.convertValue(s, GameState.class);
        long end = begin + 90 * 60000L;
        assertTrue(engine.advance(s, end));
        var batched = new GameEngine(CONFIG.releases(), () -> 0L, 2, LOW);
        for (long t = begin + 173123; t < end; t += 173123) {
            while (!batched.advance(split, t)) assertNotNull(split.catchupTargetAtMs);
        }
        while (!batched.advance(split, end)) assertNotNull(split.catchupTargetAtMs);
        assertEquals(2, s.stageIndex);
        assertEquals(s.stageIndex, split.stageIndex);
        assertEquals(s.cultivation, split.cultivation);
        assertEquals(s.reserve, split.reserve);
        assertEquals(s.power, split.power);
        assertEquals(s.toxicity, split.toxicity);
        assertEquals(s.activity.gains, split.activity.gains);
    }

    @Test void migrationOncePreservesLockedHuntAndFractionalProgress() {
        var old = engine.newGame(CUT - 10000);
        var legacy = new Rules(old, CONFIG.version("test-v3"), LOW);
        old.cultivation = new Fraction(990);
        legacy.give("回血丹", 1, 0, false);
        engine.execute(old,"activities/start",JSON.createObjectNode().put("type","HUNTING").put("targetCode","灰狼"));
        var locked = old.activity.huntRound;
        engine.advance(old, CUT);
        assertEquals("test-v4", old.configVersion);
        assertSame(locked, old.activity.huntRound);
        assertEquals(new Fraction(1,2), old.activity.progress);
        assertEquals(new Fraction(2255,2), old.cultivation);
        engine.advance(old, CUT + 10000);
        assertEquals(1, old.wolfKills);
        assertEquals(9335, old.supplyCenti);
        assertEquals(new Fraction(2259,2), old.cultivation);
        var late = engine.newGame(CUT - 1);
        late.settledAtMs = CUT + 20000;
        late.stageIndex = 2;
        late.cultivation = new Fraction(3300);
        late.reserve = new Fraction(330);
        engine.advance(late, late.settledAtMs);
        engine.advance(late, late.settledAtMs);
        assertEquals(new Fraction(8470), late.cultivation);
        assertEquals(new Fraction(847), late.reserve);
    }
}
