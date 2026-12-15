package com.rogerproject.fishminer.settlement.domain;

import com.rogerproject.fishminer.gamedata.GameConfig;
import com.rogerproject.fishminer.settlement.domain.GameState.Target;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 固定策略试算。预计算各轮耗时和概率，避免反复构造数千万个游戏存档。 */
class ForgePacingTest {
    private static final int RUNS = 30_000;
    private final SplittableRandom draw = new SplittableRandom(20261215);
    private final int[] refund = new int[5], remaining = new int[5];
    private final int[] extra = new int[6000], saving = new int[2000];
    private final int[][] cumulative = new int[1000][5];
    private final double[] oreTime = new double[6000], barTime = new double[2000], craftTime = new double[1000];
    private int fullCost, firstCost, requiredLevel, requiredRounds;

    private void prepare() {
        var config = GameConfig.forTests(Path.of("../game-config")).version("test-v5");
        var s = new GameEngine(config).newGame(0);
        var r = new Rules(s, config, Draw::sample);
        for (int q = 4; q >= 0; q--) {
            var row = config.path("qualities").get(q);
            refund[q] = row.path("essence").asInt();
            if (q < 4) remaining[q] = remaining[q + 1] + row.path("promoteCost").asInt();
        }
        firstCost = config.at("/enhancements/0/cost").asInt();
        for (var step : config.path("enhancements")) {
            fullCost += 3 * step.path("cost").asInt();
            requiredLevel = step.path("forgeLevel").asInt();
        }
        assertEquals(870, fullCost + 3 * remaining[0]);
        for (String code : List.of("铁甲", "狼牙坠")) {
            var recipe = config.path("recipes").path(code).deepCopy();
            ((com.fasterxml.jackson.databind.node.ObjectNode) recipe).put("item", "铁剑");
            assertEquals(config.path("recipes").path("铁剑"), recipe);
        }
        for (String code : List.of("铁矿石", "铁锭", "铁剑")) {
            var target = new Target(code.equals("铁矿石") ? "GATHERING" : "CRAFTING", code);
            var times = switch (code) {
                case "铁矿石" -> oreTime;
                case "铁锭" -> barTime;
                default -> craftTime;
            };
            for (int i = 0; i < times.length; i++) {
                var p = new Production(r, target);
                var period = p.period();
                times[i] = period.num().doubleValue() / period.den().doubleValue() / 3_600_000;
                if (p.gather) extra[i] = p.extra();
                else if (!p.forge) saving[i] = p.saving();
                else {
                    // 三部位共享技能。此范围内配方熟练度只影响速度，按各自打造次数查表。
                    assertTrue(p.mastery < 25);
                    if (p.level < requiredLevel) requiredRounds++;
                    var preview = r.preview(target);
                    var odds = (Map<?,?>) preview.get("qualityPpm");
                    int sum = 0;
                    for (int q = 0; q < 5; q++) {
                        sum += (int) odds.get(config.path("qualities").get(q).path("name").asText());
                        cumulative[i][q] = sum;
                    }
                    assertEquals(Rules.PPM, sum);
                }
                Rules.level(s.skills.get(p.skill), new Fraction(p.def.path("skillXp").asInt()), false, p.gather, false);
                Rules.level(s.mastery.get(code), new Fraction(p.def.path("masteryXp").asInt()), false, p.gather, true);
            }
        }
        assertEquals(66, requiredRounds);
    }

    @Test void threeSlotsFromEmptyInventory() {
        prepare();
        double[][] times = new double[4][RUNS];
        for (int run = 0; run < RUNS; run++) {
            int ore = 0, mined = 0, smelted = 0, essence = 0, turn = 0;
            int[] best = {-1, -1, -1}, crafts = new int[3];
            double hours = 0;
            for (int total = 0; ; total++) {
                for (int bar = 0; bar < 2; bar++) {
                    while (ore < 3) {
                        hours += oreTime[mined];
                        ore += draw.nextInt(Rules.PPM) < extra[mined++] ? 2 : 1;
                    }
                    hours += barTime[smelted];
                    if (draw.nextInt(Rules.PPM) >= saving[smelted++]) ore -= 3;
                }
                int slot = times[1][run] == 0 ? 0 : 1 + turn++ % 2;
                if (slot > 0 && best[slot] == 4 && best[3 - slot] != 4) slot = 3 - slot;
                hours += craftTime[crafts[slot]++];
                int q = 0, roll = draw.nextInt(Rules.PPM);
                while (roll >= cumulative[total][q]) q++;
                if (best[slot] >= 0) essence += refund[Math.min(q, best[slot])];
                best[slot] = Math.max(q, best[slot]);
                if (times[0][run] == 0 && essence >= firstCost) times[0][run] = hours;
                if (times[1][run] == 0 && essence >= firstCost + remaining[best[0]]) {
                    times[1][run] = hours;
                    essence -= remaining[best[0]];
                    best[0] = 4;
                }
                if (best[1] < 0 || best[2] < 0) continue;
                if (times[2][run] == 0 && essence >= firstCost + remaining[best[1]] + remaining[best[2]]) {
                    times[2][run] = hours;
                    essence -= remaining[best[1]] + remaining[best[2]];
                    best[1] = best[2] = 4;
                }
                if (times[2][run] > 0 && essence >= fullCost && total + 1 >= requiredRounds) {
                    times[3][run] = hours;
                    break;
                }
            }
        }
        for (var row : times) {
            Arrays.sort(row);
            System.out.printf(Locale.ROOT, "Forge hours P10/P50/P90: %.3f %.3f %.3f%n",
                    row[RUNS / 10], row[RUNS / 2], row[RUNS * 9 / 10]);
        }
    }
}
