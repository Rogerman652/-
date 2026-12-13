package com.rogerproject.fishminer.settlement.domain;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import com.rogerproject.fishminer.settlement.domain.GameState.*;
import com.rogerproject.fishminer.settlement.domain.GameState.Stack;
import static com.rogerproject.fishminer.settlement.domain.Rules.*;

final class Combat {
    private final Rules r;
    private final GameState s;
    private final Activity a;
    private final JsonNode base, enemy;
    private final long now;

    Combat(Rules r) {
        this.r = r;
        s = r.s;
        a = s.activity;
        base = r.c.path("base");
        enemy = r.c.path("monsters").path(a.targetCode);
        now = s.settledAtMs;
    }

    long nextTime(long end) {
        for (long time : new long[]{a.respawnAtMs, a.nextPlayerAtMs, a.nextEnemyAtMs, s.potionReadyAtMs}) {
            if (time > now) end = Math.min(time, end);
        }
        return end;
    }

    private void log(String type, String text, long amount) {
        a.events.add(new Event(++a.eventSeq, now, type, text, amount));
        if (a.events.size() > 100) a.events.remove(0);
    }

    private boolean hit(String key, long ppm) {
        return ppm >= PPM || ppm > 0 && r.draw.roll(a.seed, a.eventNo, key) < ppm;
    }

    // Opening and respawn always schedule a complete interval. Player acts first on ties.
    int tick(boolean entry) {
        long first = a.eventNo;
        boolean refresh = entry || now == a.respawnAtMs && a.respawnAtMs != 0;
        boolean attack = a.nextPlayerAtMs == now || a.nextEnemyAtMs == now;
        if (!refresh && !attack && s.potionReadyAtMs != now) return 0;
        r.segment(now, now);
        if (refresh) {
            a.eventNo++;
            a.enemyHp = enemy.path("hp").asLong();
            a.nextPlayerAtMs = now + base.path("attackIntervalMs").asLong();
            a.nextEnemyAtMs = now + enemy.path("attackIntervalMs").asLong();
            a.respawnAtMs = 0;
            log("SPAWN", a.targetCode + "出现", 0);
        }
        if (a.nextPlayerAtMs == now) {
            a.eventNo++;
            long damage = damage(true);
            a.enemyHp -= damage;
            r.gain("造成伤害", new Fraction(damage));
            if (a.enemyHp == 0) victory();
            else a.nextPlayerAtMs += base.path("attackIntervalMs").asLong();
        }
        if (a.nextEnemyAtMs == now && a.enemyHp > 0) {
            a.eventNo++;
            long damage = damage(false);
            s.hp -= damage;
            r.gain("受到伤害", new Fraction(damage));
            if (s.hp == 0) {
                s.hp = 1;
                log("DEFEAT", "战败，以 1 点生命脱战", 0);
                r.stop("战败", true);
                return (int) (a.eventNo - first);
            }
            a.nextEnemyAtMs += enemy.path("attackIntervalMs").asLong();
        }
        if (now >= s.potionReadyAtMs && !autoPotion(true)) autoPotion(false);
        return (int) (a.eventNo - first);
    }

    private long damage(boolean player) {
        long multiplier = PPM;
        String name = player ? "普攻" : a.targetCode + "攻击";
        if (player) {
            JsonNode art = r.c.path("arts").path("碎石掌");
            if (s.skillReadyAtMs <= now && s.qi >= art.path("cost").asLong()) {
                long cost = art.path("cost").asLong();
                s.qi -= cost;
                s.skillReadyAtMs = now + art.path("cooldownMs").asLong();
                multiplier = art.path("multiplierPpm").asLong()
                        + (s.arts.get("碎石掌").level - 1) * art.path("perLevelPpm").asLong();
                name = "碎石掌";
                r.gain("消耗-斗气", new Fraction(-cost));
            }
        }
        JsonNode attacker = player ? base : enemy;
        JsonNode defender = player ? enemy : base;
        if (hit("dodge", defender.path("dodgePpm").asInt())) {
            log("DODGE", name + "被闪避", 0);
            return 0;
        }
        boolean critical = hit("critical", attacker.path("critChancePpm").asInt());
        long crit = critical ? attacker.path("critMultiplierPpm").asLong(PPM) : PPM;
        long attack = player ? r.stat("attack") : enemy.path("attack").asLong();
        long defense = player ? enemy.path("defense").asLong() : r.stat("defense");
        long amount = Math.max(1L, (attack * multiplier - defense * PPM) * crit / PPM / PPM);
        amount = Math.min(amount, player ? a.enemyHp : s.hp);
        log(critical ? "CRITICAL" : "HIT", name + (critical ? "暴击" : "") + "造成 " + amount + " 点伤害", amount);
        return amount;
    }

    private void victory() {
        a.kills++;
        a.respawnAtMs = now + enemy.path("respawnMs").asLong();
        a.nextEnemyAtMs = a.nextPlayerAtMs = 0;
        log("KILL", "击败" + a.targetCode, 1);
        r.gain("击败" + a.targetCode, Fraction.ONE);
        Fraction reward = new Fraction(enemy.path("cultivation").asLong());
        Fraction granted = r.cultivation(reward, false);
        r.gain("修为", granted);
        r.gain("溢出修为", reward.sub(granted));
        enemy.path("drops").fields().forEachRemaining(e -> {
            long probability = e.getValue().asLong();
            if (e.getKey().equals("狼牙坠")) probability = probability * (100 + r.talent("福缘")) / 100;
            if (hit("drop:" + e.getKey(), probability)) r.give(e.getKey(), 1, 0, true);
        });
    }

    private boolean autoPotion(boolean hp) {
        int threshold = hp ? s.hpThresholdPct : s.qiThresholdPct;
        long value = hp ? s.hp : s.qi;
        if (threshold == 0 || value * 100 > threshold * r.stat(hp ? "maxHp" : "maxQi")) return false;
        String name = hp ? "回血丹" : "回气丹";
        var stack = r.stack(name, "");
        if (stack == null) {
            if (!s.stopOnMissing) return false;
            r.stop("缺药停战：" + name, true);
            return true;
        }
        new Operations(r).restore(stack);
        a.eventNo++;
        r.gain("消耗-" + name, new Fraction(-1));
        log("POTION", "使用" + name, (hp ? s.hp : s.qi) - value);
        return true;
    }
}
