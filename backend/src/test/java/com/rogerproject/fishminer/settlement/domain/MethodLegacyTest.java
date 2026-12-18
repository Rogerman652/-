package com.rogerproject.fishminer.settlement.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rogerproject.fishminer.gamedata.GameConfig;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

class MethodLegacyTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final GameConfig CONFIG = GameConfig.forTests(Path.of("../game-config"));
    private static final long CUT = CONFIG.releases().entrySet().stream()
            .filter(e -> "test-v7".equals(e.getValue().path("version").asText())).findFirst().orElseThrow().getKey();
    private final Draw draw = (seed, number, key) -> 999999;
    private final GameEngine engine = new GameEngine(CONFIG.releases(), () -> 0L, 10000, draw);
    private final GameState s = engine.newGame(CUT);
    private final JsonNode config = CONFIG.version("test-v7");

    private void setLevel(GameState state, String name, int level) {
        state.arts.computeIfAbsent(name, k -> new GameState.Progress()).level = level;
    }

    private JsonNode catalog(GameState state) {
        return JSON.valueToTree(engine.methodCatalog(state));
    }

    private void learn(String name) {
        engine.execute(s, "arts/learn", JSON.createObjectNode().put("targetCode", name));
    }

    @ParameterizedTest
    @CsvSource({"3,50000,22.5,2,12.5,false", "4,50000,22.5,2,12.5,false", "5,100000,45,3,15,false",
            "6,100000,45,3,15,false", "7,200000,90,4,30,false", "9,200000,90,4,30,false", "10,300000,135,5,35,false",
            "3,50000,28.5,2,18.5,true", "5,100000,57,3,27,true", "7,200000,114,5,14,true", "10,300000,171,6,21,true"})
    void allSixLinesUseTheHighestTierOnce(int level, int ratio, String xp, int start, String remainder, boolean plateau) {
        if (plateau) assertTrue(engine.advance(s, CONFIG.releases().lastKey()));
        s.stageIndex = 4;
        var rules = new Rules(s, CONFIG.version(s.configVersion), draw);
        var lines = Map.of("赤炎诀","烈焰诀", "铁壁诀","玄岩诀", "青木诀","枯木回春诀",
                "轻风诀","御风诀", "引雷诀","奔雷诀", "聚元诀","混元诀");
        lines.forEach((pre, name) -> {
            setLevel(s, pre, level);
            rules.c.path("arts").path(name).path("inputs").properties()
                    .forEach(i -> rules.give(i.getKey(), i.getValue().asLong(), 0, false));
        });
        var preview = catalog(s);
        lines.forEach((pre, name) -> {
            var inherited = preview.path(name).path("inheritance");
            assertEquals(ratio, inherited.path("ratioPpm").asInt());
            assertEquals(xp, inherited.path("totalXp").textValue());
            assertEquals(start, inherited.path("level").asInt());
            assertEquals(remainder, inherited.path("xp").textValue());
            assertEquals(String.valueOf(start * 10), inherited.path("requiredXp").textValue());
            assertFalse(s.arts.containsKey(name));
            learn(name);
            assertEquals(level, s.arts.get(pre).level);
            setLevel(s, pre, 10);
            assertThrows(GameRejection.class, () -> learn(name));
            assertEquals(start, s.arts.get(name).level);
            assertEquals(remainder, s.arts.get(name).xp.decimal());
        });
        assertEquals("纳气诀", s.equippedMethod);
        assertFalse(catalog(s).path("烈焰诀").has("inheritance"));
    }

    @Test void basicMethodUnlocksButDoesNotPassOnExperience() {
        s.stageIndex = 4;
        setLevel(s, "纳气诀", 10);
        setLevel(s, "赤炎诀", 2);
        new Rules(s, config, draw).give("聚灵草", 20, 0, false);
        var preview = catalog(s);
        assertFalse(preview.path("聚元诀").has("inheritance"));
        assertEquals(0, preview.at("/烈焰诀/inheritance/ratioPpm").intValue());
        assertThrows(GameRejection.class, () -> learn("烈焰诀"));
        learn("聚元诀");
        assertEquals(1, s.arts.get("聚元诀").level);
        assertEquals(Fraction.ZERO, s.arts.get("聚元诀").xp);
    }

    @Test void allInsightsStackWithPrimaryAndRemainAfterSwitch() {
        config.path("arts").fieldNames().forEachRemaining(name -> setLevel(s, name, 10));
        var total = Map.of("cultivation",60000L,"attack",30000L,"maxHp",60000L,
                "defense",45000L,"speedPpm",30000L,"coreBonusPpm",60000L);
        assertEquals(total, engine.insights(s));
        assertEquals("75", engine.attributes(s).get("cultivationPerMinute"));
        assertEquals(106L, engine.attributes(s).get("maxHp"));
        assertEquals(100, s.hp);
        assertEquals(106000L, engine.hunt(s).drops().get("一阶魔核"));
        s.stageIndex = 8;
        var preview = catalog(s);
        for (String name : new String[]{"烈焰诀", "玄岩诀", "奔雷诀"}) {
            engine.execute(s, "arts/equip", JSON.createObjectNode().put("targetCode", name));
            assertEquals(total, engine.insights(s));
            assertEquals(preview.path(name).path("after"), JSON.valueToTree(engine.attributes(s)));
            assertEquals(preview.path(name).path("hunt"), JSON.valueToTree(engine.hunt(s)));
            if (name.equals("烈焰诀")) assertEquals(33L, engine.attributes(s).get("attack"));
            if (name.equals("玄岩诀")) assertEquals(19L, engine.attributes(s).get("defense"));
        }
        assertEquals(206000L, engine.hunt(s).drops().get("一阶魔核"));
    }

    @Test void finishingNonPrimaryImmediatelyAffectsDefaultCultivation() {
        setLevel(s, "聚元诀", 9);
        s.arts.get("聚元诀").xp = new Fraction(179, 2);
        engine.execute(s, "activities/start", JSON.createObjectNode().put("type","STUDY").put("targetCode","聚元诀"));
        var split = JSON.convertValue(s, GameState.class);
        assertTrue(engine.advance(s, CUT + 90000));
        for (int ms : new int[]{29999,30000,30001,90000}) assertTrue(engine.advance(split, CUT + ms));
        assertEquals(10, s.arts.get("聚元诀").level);
        assertEquals("CULTIVATION", s.activity.type);
        assertEquals(new Fraction(336,5), s.cultivation);
        assertEquals(s.cultivation, split.cultivation);
        assertEquals(engine.insights(s), engine.insights(split));
    }

    @Test void oldSavesKeepExperienceAndInFlightRoundAcrossRelease() {
        var old = engine.newGame(CUT - 10000);
        setLevel(old, "轻风诀", 10);
        setLevel(old, "御风诀", 1);
        old.arts.get("御风诀").xp = new Fraction(3,2);
        old.supplyCenti = 10000;
        engine.execute(old, "activities/start", JSON.createObjectNode().put("type","HUNTING").put("targetCode","灰狼"));
        assertTrue(engine.insights(old).isEmpty());
        assertFalse(catalog(old).path("轻风诀").has("insight"));
        var split = JSON.convertValue(old, GameState.class);
        assertTrue(engine.advance(split, CUT));
        assertEquals(20000, split.activity.huntRound.periodMs());
        assertEquals(19802, engine.hunt(split).periodMs());
        assertTrue(engine.advance(old, CUT + 50000));
        assertTrue(engine.advance(split, CUT + 50000));
        assertEquals(3, old.wolfKills);
        assertEquals(old.activity.huntRound, split.activity.huntRound);
        assertEquals(old.activity.progress, split.activity.progress);
        assertEquals(old.supplyCenti, split.supplyCenti);
        assertEquals(1, old.arts.get("御风诀").level);
        assertEquals(new Fraction(3,2), old.arts.get("御风诀").xp);
    }

    @Test void lateUpgradeDoesNotReplayPriorCultivation() {
        var old = engine.newGame(CUT - 1);
        setLevel(old, "纳气诀", 10);
        engine.execute(old, "activities/start", JSON.createObjectNode().put("type","CULTIVATION"));
        old.settledAtMs = CUT + 60000;
        assertTrue(engine.advance(old, CUT + 120000));
        assertEquals(new Fraction(72), old.cultivation);
    }
}
