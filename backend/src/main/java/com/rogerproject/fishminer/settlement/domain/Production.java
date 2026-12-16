package com.rogerproject.fishminer.settlement.domain;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import com.rogerproject.fishminer.settlement.domain.GameState.*;
import com.rogerproject.fishminer.settlement.domain.GameState.Stack;
import static com.rogerproject.fishminer.settlement.domain.Rules.*;

/** One completed gathering or manufacturing round, using bonuses before the award. */
final class Production {
    final Rules r;
    final GameState s;
    final JsonNode def, tool;
    final String skill, code;
    final boolean gather, alchemy, forge;
    final int mastery, level;

    Production(Rules r, Target t) {
        this.r = r;
        s = r.s;
        code = t.targetCode;
        gather = t.type.equals("GATHERING");
        def = r.recipe(t);
        skill = def.path("skill").asText();
        alchemy = "炼丹".equals(skill);
        forge = "炼器".equals(skill);
        Stack st = r.equipped(skill);
        tool = r.item(st == null ? "" : st.itemCode);
        mastery = s.mastery.getOrDefault(code, new Progress()).level;
        level = s.skills.getOrDefault(skill, new Progress()).level;
    }

    Fraction period() {
        long speed = tool.path("speedPpm").asLong();
        if (mastery >= 10) speed += 50_000;
        if (gather && mastery >= 50 || forge && mastery >= 75) speed += 100_000;
        if (alchemy && mastery >= 90) speed += 150_000;
        return new Fraction(def.path("periodMs").asLong() * PPM, PPM + speed);
    }

    int saving() {
        return gather ? 0 : Math.min(500_000, def.path("savingPpm").asInt()
                + (mastery >= 25 ? 50_000 : 0) + tool.path("savingPpm").asInt());
    }

    int extra() {
        int n = def.path("extraPpm").asInt();
        if (gather && mastery >= 25) n += 50_000;
        if (!forge && mastery >= 75) n += 100_000;
        return Math.min(n, PPM);
    }

    int rare() {
        int bonus = r.talent("福缘") + (mastery >= 90 ? 20 : 0);
        return (int) Math.min(PPM, def.path("rarePpm").asLong() * (100 + bonus) / 100);
    }

    int success() {
        if (!alchemy) return PPM;
        int bonus = Math.min(50, Math.max(0, level - def.path("level").asInt())) * 1000;
        bonus += tool.path("successPpm").asInt() + r.talent("灵魂力") * 5000;
        if (mastery >= 50) bonus += 50_000;
        return Math.min(PPM, def.path("successPpm").asInt() + bonus);
    }

    void preview(Map<String,Object> out, List<Map<String,String>> missing) {
        out.put("periodMs", period().ceil());
        out.put("successPpm", success());
        out.put("extraPpm", extra());
        out.put("rarePpm", rare());
        out.put("savingPpm", saving());
        String itemCode = def.path("item").asText();
        if ("装备".equals(r.item(itemCode).path("category").asText())) out.put("qualityPpm", distribution());
        out.put("nextReward", nextReward(itemCode));
        out.put("effect", effect(itemCode));
        long max = Long.MAX_VALUE;
        var entries = def.path("inputs").fields();
        while (entries.hasNext()) {
            var e = entries.next();
            long n = e.getValue().asLong();
            if (r.owned(e.getKey()) < n) missing.add(r.material(e.getKey(), n));
            max = Math.min(max, r.owned(e.getKey()) / n);
        }
        if (!gather) out.put("maxRounds", Long.toString(max));
    }

    private String effect(String itemCode) {
        var item = r.item(itemCode);
        long value = item.path("value").asLong();
        String bonus = new Fraction(value, 10_000).decimal();
        return switch (itemCode) {
            case "回血丹" -> "恢复 " + value + " 点生命";
            case "回气丹" -> "恢复 " + value + " 点斗气";
            case "聚灵丹" -> r.c.has("growth")
                    ? "药力 +" + Growth.dose(r) + "，丹毒 +" + r.c.path("growth").path("toxicityPerPill").asInt()
                        + "，挂机修炼时炼化"
                    : "获得 " + value + " 点基础修为，境界提高后收益衰减";
            case "凝神丹" -> "修炼效率 +" + bonus + "%，持续 " + item.path("durationMs").asLong() / 60_000 + " 分钟";
            case "筑基丹" -> "突破斗师成功率增加 " + bonus + " 个百分点";
            case "聚气散" -> "突破斗者成功率增加 " + bonus + " 个百分点";
            case "铁甲" -> "基础防御 +" + value + "，按品质提高";
            case "狼牙坠" -> "基础生命上限 +" + value + "，按品质提高";
            case "铁剑" -> "基础攻击 +" + value + "，按品质提高";
            default -> {
                if (!"工具".equals(item.path("category").asText())) yield "";
                String speed = new Fraction(item.path("speedPpm").asLong(), 10_000).decimal();
                int success = item.path("successPpm").asInt();
                yield item.path("slot").asText() + "速度 +" + speed + "%"
                        + (success == 0 ? "" : "，成功率增加 " + new Fraction(success, 10_000).decimal() + " 个百分点");
            }
        };
    }

    private String nextReward(String itemCode) {
        if (mastery < 10) return "Lv.10 速度 +5%";
        if (mastery < 25) return gather ? "Lv.25 额外产出率 +5 个百分点" : "Lv.25 节省率 +5 个百分点";
        if (gather) {
            if (mastery < 50) return "Lv.50 速度 +10%";
            if (mastery < 75) return "Lv.75 额外产出率 +10 个百分点";
            if (mastery < 90 && def.has("rareItem")) return "Lv.90 稀有掉落率相对提高 20%";
            if (mastery < 100) return "Lv.100 基础产量 +1";
        } else if (forge) {
            boolean equipment = "装备".equals(r.item(itemCode).path("category").asText());
            if (equipment && mastery < 50) return "Lv.50 稀有品质概率 +5 个百分点";
            if (mastery < 75) return "Lv.75 速度 +10%";
            if (equipment && mastery < 90) return "Lv.90 稀有品质概率 +5 个百分点";
            if (equipment && mastery < 100) return "Lv.100 最低为优良品质";
        } else {
            if (alchemy && mastery < 50) return "Lv.50 成功率 +5 个百分点";
            if (mastery < 75) return "Lv.75 双倍产出率 +10 个百分点";
            if (alchemy && mastery < 90) return "Lv.90 速度 +15%";
            if (alchemy && mastery < 100) return "Lv.100 基础产量 +1";
        }
        return "已解锁全部奖励";
    }

    int roll(String key) { return r.draw.roll(s.activity.seed, s.activity.roundNo, key); }
    boolean hit(String key, int ppm) { return ppm >= PPM || ppm > 0 && roll(key) < ppm; }

    private Map<String,Integer> distribution() {
        var table = r.c.path("qualities");
        int normal = table.get(0).path("probabilityPpm").asInt();
        int shift = Math.min(normal, (level / 10) * 10_000 + (mastery >= 50 ? 50_000 : 0)
                + (mastery >= 90 ? 50_000 : 0) + r.talent("灵魂力") * 5000 + tool.path("qualityPpm").asInt());
        int toGreen = mastery == 100 ? normal - shift : 0;
        Map<String,Integer> result = new LinkedHashMap<>();
        for (int i = 0; i < table.size(); i++) {
            int value = table.get(i).path("probabilityPpm").asInt();
            if (i == 0) value -= shift + toGreen;
            if (i == 1) value += toGreen;
            if (i == 2) value += shift;
            result.put(table.get(i).path("name").asText(), value);
        }
        return result;
    }

    int quality() {
        int value = roll("quality");
        int i = 0;
        for (int probability : distribution().values()) {
            value -= probability;
            if (value < 0) return i;
            i++;
        }
        throw new IllegalStateException("装备品质概率错误");
    }

    void complete() {
        if (!gather && !hit("saving", saving())) {
            def.path("inputs").fields().forEachRemaining(e -> {
                long n = e.getValue().asLong();
                r.remove(r.stack(e.getKey(), ""), n);
                r.gain("消耗-" + e.getKey(), new Fraction(-n));
            });
        } else if (!gather) {
            r.gain("节省轮次", Fraction.ONE);
        }
        boolean ok = hit("success", success());
        r.gain(ok ? "成功轮次" : "失败轮次", Fraction.ONE);
        if (ok) {
            String output = def.path("item").asText();
            long quantity = def.path("quantity").asLong() + ((alchemy || gather) && mastery == 100 ? 1 : 0);
            if (!forge && hit("extra", extra())) {
                quantity += gather ? 1 : quantity;
                r.gain("额外产出轮次", Fraction.ONE);
            }
            r.give(output, quantity, r.item(output).path("category").asText().equals("装备") ? quality() : 0, true);
            if (gather && hit("rare", rare())) r.give(def.path("rareItem").asText(), 1, 0, true);
        }
        Fraction xp = new Fraction(def.path("skillXp").asLong(), ok ? 1 : 2);
        Fraction mxp = new Fraction(def.path("masteryXp").asLong(), ok ? 1 : 2);
        r.gain(skill + "经验", xp.sub(Rules.level(s.skills.get(skill), xp, false, gather, false)));
        r.gain(code + "熟练度", mxp.sub(Rules.level(s.mastery.computeIfAbsent(code, k -> new Progress()),
                mxp, false, gather, true)));
    }
}
