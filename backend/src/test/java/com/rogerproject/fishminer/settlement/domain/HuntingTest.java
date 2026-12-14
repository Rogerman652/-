package com.rogerproject.fishminer.settlement.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rogerproject.fishminer.gamedata.GameConfig;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HuntingTest {
    static final ObjectMapper JSON = new ObjectMapper();
    static final GameConfig CONFIG = GameConfig.forTests(Path.of("../game-config"));
    static final long CUT = CONFIG.releases().entrySet().stream()
            .filter(e -> "test-v3".equals(e.getValue().path("version").asText())).findFirst().orElseThrow().getKey();
    static final Draw LOW = (seed, number, key) -> 0;
    final GameEngine engine = new GameEngine(CONFIG.releases(), () -> 0L, 10000, LOW);
    final GameState s = engine.newGame(CUT);
    final Rules r = new Rules(s, CONFIG.version("test-v3"), LOW);

    void start(GameState state) {
        engine.execute(state, "activities/start", JSON.createObjectNode().put("type","HUNTING").put("targetCode","灰狼"));
    }

    void equip(String name) {
        s.arts.put(name, new GameState.Progress());
        engine.execute(s, "arts/equip", JSON.createObjectNode().put("targetCode", name));
    }

    @Test void missingAndInterruptedRoundsDoNotSpendOrReward() {
        assertThrows(GameRejection.class, () -> start(s));
        assertNull(s.activity);
        r.give("回血丹", 1, 0, false);
        start(s);
        assertTrue(engine.advance(s, CUT + 19999));
        start(s);
        assertEquals(new Fraction(19999,20000), s.activity.progress);
        engine.execute(s,"activities/stop",JSON.createObjectNode().put("activityId",s.activity.activityId.toString()));
        assertEquals(1,r.owned("回血丹"));
        assertEquals(0,r.owned("魔兽皮"));
        assertEquals(0,s.supplyCenti);
        assertEquals(0,s.wolfKills);
    }

    @Test void lastDoseAndSplitSettlementAgree() {
        r.give("回血丹", 1, 0, false);
        start(s);
        var whole = JSON.convertValue(s, GameState.class);
        assertTrue(engine.advance(whole, CUT + 360000));
        assertTrue(engine.advance(s, CUT + 20000));
        assertEquals(9335,s.supplyCenti);
        assertEquals(0,r.owned("回血丹"));
        assertEquals(100,s.hp);
        assertEquals(52,s.qi);
        assertEquals(1,s.wolfKills);
        assertEquals(new Fraction(2),s.cultivation);
        for (int ms = 21000; ms <= 360000; ms += 1000) assertTrue(engine.advance(s, CUT + ms));
        assertEquals(15,s.wolfKills);
        assertEquals(25,s.supplyCenti);
        assertEquals("CULTIVATION",s.activity.type);
        assertEquals(new Fraction(96),s.cultivation);
        assertEquals(whole.cultivation,s.cultivation);
        assertEquals(whole.supplyCenti,s.supplyCenti);
        assertEquals(whole.activity.activityId,s.activity.activityId);
        assertEquals(whole.wolfKills,s.wolfKills);
        assertEquals(15,r.owned("魔兽皮"));
    }

    @Test void lockedPlanAndNextRoundUseDifferentEquipmentAndMethod() {
        r.give("回血丹",1,0,false);
        start(s);
        engine.advance(s, CUT + 10000);
        var locked = s.activity.huntRound;
        equip("奔雷诀");
        r.give("铁剑",1,0,false);
        var sword = s.inventory.stream().filter(i -> "铁剑".equals(i.itemCode)).findFirst().orElseThrow();
        engine.execute(s,"equipment/equip",JSON.createObjectNode().put("stackId", sword.stackId.toString()).put("slot","武器"));
        assertEquals(locked,s.activity.huntRound);
        var next = engine.hunt(s);
        assertTrue(next.periodMs() < locked.periodMs());
        assertEquals(200000L,next.drops().get("一阶魔核"));
        assertEquals(75000L,next.drops().get("铁甲"));
        assertEquals(15000L,next.drops().get("狼牙坠"));
        assertEquals(next, ((Map<?,?>)engine.methodCatalog(s).get("奔雷诀")).get("hunt"));
        assertTrue(engine.advance(s, CUT + 20000));
        assertEquals(9335,s.supplyCenti);
        assertEquals(next,s.activity.huntRound);
        assertEquals(1,s.wolfKills);
    }

    @Test void sixRoutesAndSupplyFloor() {
        equip("赤炎诀");
        // 12 × 1.08 按人物属性规则先向下取整为 12，再应用 10% 提速。
        assertEquals(18182,engine.hunt(s).periodMs());
        equip("铁壁诀");
        assertEquals(600,engine.hunt(s).costCenti());
        equip("青木诀");
        assertEquals(510,engine.hunt(s).costCenti());
        equip("聚元诀");
        assertEquals(2200000,engine.hunt(s).rewardPpm());
        equip("引雷诀");
        assertEquals(150000L,engine.hunt(s).drops().get("一阶魔核"));
        equip("御风诀");
        assertEquals(500000,engine.hunt(s).extraHidePpm());
        s.defaultActivity = null;
        s.supplyCenti = 700;
        start(s);
        engine.advance(s, CUT + s.activity.huntRound.periodMs());
        assertEquals(2,r.owned("魔兽皮"));
        assertNull(s.activity);
        s.stageIndex = 5;
        equip("玄岩诀");
        assertEquals(100,engine.hunt(s).costCenti());
    }

    @Test void missingPillAfterManualUseAndUpgradeStopsWithoutAward() {
        r.give("回血丹",1,0,false);
        s.hp = 1;
        start(s);
        engine.advance(s,CUT + 15000);
        engine.execute(s,"inventory/use",JSON.createObjectNode()
                .put("stackId",r.stack("回血丹","").stackId.toString()).put("quantity","1"));
        assertEquals(100,s.hp);
        assertEquals("CULTIVATION",s.activity.type);
        assertEquals(0,s.wolfKills);
        assertEquals(0,s.supplyCenti);

        var old = engine.newGame(CUT - 1000);
        start(old);
        old.defaultActivity = new GameState.Target("HUNTING","灰狼");
        assertTrue(engine.advance(old,CUT));
        assertNull(old.activity);
        assertEquals(0,old.wolfKills);
        assertEquals("缺药停战：回血丹",old.segments.getLast().stopReason);
    }

    @Test void seededDropsSurviveBatchesAndPreserveInventory() {
        var batched = new GameEngine(CONFIG.releases(), () -> 0L, 3, Draw::sample);
        var once = new GameEngine(CONFIG.releases(), () -> 0L, 10000, Draw::sample);
        equip("御风诀");
        r.give("回血丹",10,0,false);
        start(s);
        s.activity.seed = "ab".repeat(32);
        var whole = JSON.convertValue(s, GameState.class);
        long end = CUT + 1800000;
        assertTrue(once.advance(whole,end));
        assertFalse(batched.advance(s,end));
        for (int i = 0; s.catchupTargetAtMs != null && i < 100; i++) {
            batched.advance(s, end);
        }
        assertNull(s.catchupTargetAtMs);
        assertEquals(whole.activity.gains,s.activity.gains);
        assertEquals(whole.activity.eventNo,s.activity.eventNo);
        assertEquals(whole.activity.progress,s.activity.progress);
        assertEquals(whole.supplyCenti,s.supplyCenti);
        assertEquals(whole.wolfKills,s.wolfKills);
        var other = new Rules(whole,CONFIG.version("test-v3"),Draw::sample);
        for (var stack : s.inventory) {
            if (stack.slot == null) assertEquals(stack.quantity, other.stack(stack.itemCode,stack.variantKey).quantity);
        }
    }

    @Test void upgradeRetainsVictoriesAndDoesNotReplayOldAttacks() {
        var old = engine.newGame(CUT - 7000);
        new Rules(old,CONFIG.version("test-v2"),LOW).give("回血丹",1,0,false);
        start(old);
        engine.advance(old, CUT - 1);
        long kills = old.wolfKills;
        var late = JSON.convertValue(old, GameState.class);
        engine.advance(old, CUT);
        assertEquals("test-v3", old.configVersion);
        assertNotNull(old.activity.huntRound);
        assertEquals(kills,old.wolfKills);
        assertEquals(Fraction.ZERO,old.activity.progress);
        engine.advance(old, CUT + 20000);
        assertEquals(kills + 1,old.wolfKills);
        late.settledAtMs = CUT + 30000;
        engine.advance(late, CUT + 30000);
        assertEquals(kills,late.wolfKills);
        assertEquals(Fraction.ZERO,late.activity.progress);
        assertEquals(0,late.supplyCenti);
    }
}
