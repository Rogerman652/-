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
            playerAttack();
            if (a.enemyHp == 0) victory();
            else a.nextPlayerAtMs += base.path("attackIntervalMs").asLong();
        }
        if (a.nextEnemyAtMs == now && a.enemyHp > 0) {
            a.eventNo++;
            long damage = strike(false, a.targetCode + "攻击", PPM, "").damage();
            s.hp -= damage;
            r.gain("受到伤害", new Fraction(damage));
            if (s.hp == 0) {
                s.hp = 1;
                log("DEFEAT", "战败，以 1 点生命脱战", 0);
                r.stop("战败", true);
                return (int) (a.eventNo - first);
            }
            if (damage > 0) extraDamage("反伤", r.stat("defense") * r.passive("reflectPpm") / PPM);
            if (a.enemyHp == 0) victory();
            else a.nextEnemyAtMs += enemy.path("attackIntervalMs").asLong();
        }
        if (now >= s.potionReadyAtMs && !autoPotion(true)) autoPotion(false);
        return (int) (a.eventNo - first);
    }

    private void playerAttack() {
        var skill = r.skill();
        long cost = skill.get("cost");
        boolean casting = s.skillReadyAtMs <= now && s.qi >= cost;
        if (casting) {
            s.qi -= cost;
            s.skillReadyAtMs = now + skill.get("cooldownMs");
            r.gain("消耗-斗气", new Fraction(-cost));
        }
        var hit = strike(true, casting ? "碎石掌" : "普攻", casting ? skill.get("effectPpm") : PPM, "");
        deal(hit.damage());
        if (hit.damage() == 0 || a.enemyHp == 0) return;
        if (hit.critical()) extraDamage("火伤", r.stat("attack") * r.passive("firePpm") / PPM);
        if (!casting && a.enemyHp > 0 && hit("follow", r.passive("followChancePpm"))) {
            deal(strike(true, "追击", r.passive("followMultiplierPpm"), "follow:").damage());
        }
    }

    private void deal(long damage) {
        a.enemyHp -= damage;
        r.gain("造成伤害", new Fraction(damage));
        heal("吸血", damage * r.passive("drainPpm") / PPM);
    }

    private void heal(String name, long amount) {
        if (amount <= 0) return;
        long gained = Math.min(amount, r.stat("maxHp") - s.hp);
        if (gained <= 0) return;
        s.hp += gained;
        log("HEAL", name + "恢复 " + gained + " 点生命", gained);
        r.gain("恢复生命", new Fraction(gained));
    }

    private void extraDamage(String name, long amount) {
        if (amount <= 0) return;
        long damage = Math.min(a.enemyHp, amount);
        a.enemyHp -= damage;
        r.gain("造成伤害", new Fraction(damage));
        log("HIT", name + "造成 " + damage + " 点伤害", damage);
    }

    private record Strike(long damage, boolean critical) {}

    private Strike strike(boolean player, String name, long multiplier, String prefix) {
        long dodge = player ? enemy.path("dodgePpm").asLong() : r.combatStat("dodgePpm");
        if (hit(prefix + "dodge", dodge)) {
            log("DODGE", name + "被闪避", 0);
            return new Strike(0, false);
        }
        long chance = player ? r.combatStat("critChancePpm") : enemy.path("critChancePpm").asLong();
        boolean critical = hit(prefix + "critical", chance);
        long crit = player ? r.combatStat("critMultiplierPpm") : enemy.path("critMultiplierPpm").asLong(PPM);
        long attack = player ? r.stat("attack") : enemy.path("attack").asLong();
        long defense = player ? enemy.path("defense").asLong() : r.stat("defense");
        long amount = (attack * multiplier - defense * PPM) * (critical ? crit : PPM) / PPM / PPM;
        if (!player) amount -= r.passive("reduction");
        amount = Math.min(Math.max(1L, amount), player ? a.enemyHp : s.hp);
        log(critical ? "CRITICAL" : "HIT", name + (critical ? "暴击" : "") + "造成 " + amount + " 点伤害", amount);
        return new Strike(amount, critical);
    }

    private void victory() {
        a.kills++;
        if ("灰狼".equals(a.targetCode) && r.c.path("arts").path("纳气诀").has("grade")) s.wolfKills = Math.incrementExact(s.wolfKills);
        heal("击杀", r.stat("maxHp") * r.passive("killHealPpm") / PPM);
        a.respawnAtMs = now + enemy.path("respawnMs").asLong();
        a.nextEnemyAtMs = a.nextPlayerAtMs = 0;
        log("KILL", "击败" + a.targetCode, 1);
        r.gain("击败" + a.targetCode, Fraction.ONE);
        Fraction reward = new Fraction(enemy.path("cultivation").asLong()).mul(PPM + r.passive("rewardPpm")).div(PPM);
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
