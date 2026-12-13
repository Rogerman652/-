package com.rogerproject.fishminer.gamedata;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 只校验当前开放范围，不让模拟专用材料进入玩家存档。 */
final class GameConfigValidator {
    private static final int ONE = 1_000_000;
    private static final Set<String> GATHER = Set.of("采药", "挖矿");
    private static final Set<String> CRAFT = Set.of("炼丹", "材料加工", "炼器");
    private static final List<String> QUALITY_NAMES = List.of("普通", "优良", "稀有", "史诗", "传说");

    private GameConfigValidator() {}

    static void check(JsonNode root) {
        checkCharacter(root);
        checkEquipment(root);
        var items = object(root, "items");
        var tools = object(root.path("base"), "tools");
        var reachable = new HashSet<String>();
        for (var skill : List.of("采药", "挖矿", "炼丹", "材料加工", "炼器")) {
            String tool = tools.path(skill).asText();
            var definition = items.path(tool);
            require("工具".equals(definition.path("category").asText())
                    && skill.equals(definition.path("slot").asText())
                    && definition.path("level").asInt() == 1, "初始工具 " + skill);
            reachable.add(tool);
        }
        var gathering = object(root, "gathering");
        var recipes = object(root, "recipes");
        for (var task : gathering.properties()) {
            var resource = task.getValue();
            checkTask(task.getKey(), resource, items, GATHER);
            require(resource.path("inputs").isEmpty(), "采集原料 " + task.getKey());
            if (resource.path("level").asInt() == 1) {
                reachable.add(task.getKey());
            }
        }
        for (var task : recipes.properties()) {
            var recipe = task.getValue();
            checkTask(task.getKey(), recipe, items, CRAFT);
            require(!recipe.path("inputs").isEmpty(), "制造原料 " + task.getKey());
        }
        // 仅沿必得且不依赖战斗的路线推导，不能用稀有掉落或互相依赖的配方证明自给。
        expand(recipes, reachable, Set.of());
        var breakthrough = object(root, "breakthrough");
        require(reachable.contains(breakthrough.path("item").asText()), "首破材料不可达");
        require(reachable.containsAll(Set.of("铁剑", "回血丹", "聚灵丹")), "基础生产路线不可达");
        checkCombat(root, items, reachable);
        var trainable = new HashSet<String>();
        for (var recipe : recipes) {
            if (recipe.path("level").asInt() == 1 && recipe.path("inputs").properties().stream()
                    .allMatch(e -> reachable.contains(e.getKey()))) {
                trainable.add(recipe.path("skill").asText());
            }
        }
        expand(recipes, reachable, trainable);
        require(reachable.contains(breakthrough.path("pill").asText()), "辅助丹药不可达");
        recipes.fieldNames().forEachRemaining(name -> require(reachable.contains(name), "配方不可达 " + name));
    }

    private static void expand(JsonNode recipes, Set<String> reachable, Set<String> trainable) {
        int before;
        do {
            before = reachable.size();
            for (var recipe : recipes) {
                if (recipe.path("level").asInt() > 1 && !trainable.contains(recipe.path("skill").asText())) {
                    continue;
                }
                if (recipe.path("inputs").properties().stream().allMatch(e -> reachable.contains(e.getKey()))) {
                    reachable.add(recipe.path("item").asText());
                }
            }
        } while (reachable.size() != before);
    }

    private static void checkCharacter(JsonNode root) {
        var stages = root.path("stages");
        require(stages.isArray() && stages.size() == 6, "阶段数量");
        for (int i = 0; i < stages.size(); i++) {
            var stage = stages.get(i);
            require((i < 3 ? "斗之气" : "斗者").equals(stage.path("realm").asText())
                    && List.of("前期", "中期", "后期").get(i % 3).equals(stage.path("stage").asText()), "阶段 " + i);
            positive(stage, "required", "rate", "maxHp", "maxQi", "attack", "defense");
        }
        var base = object(root, "base");
        positive(base, "attackIntervalMs");
        range(base, "critMultiplierPpm", ONE, Integer.MAX_VALUE);
        probabilities(base, "critChancePpm", "dodgePpm");
        var talents = object(base, "talents");
        require(talents.size() == 5, "天赋数量");
        for (var name : List.of("根骨", "悟性", "资质", "福缘", "灵魂力")) {
            range(talents, name, 10, 30);
        }
        var breakthrough = object(root, "breakthrough");
        positive(breakthrough, "quantity");
        probabilities(breakthrough, "successPpm", "lossPpm", "pityPpm");
        var arts = object(root, "arts");
        probabilities(object(arts, "纳气诀"), "bonusPpm", "perLevelPpm");
        positive(object(arts, "碎石掌"), "cost", "cooldownMs", "multiplierPpm", "perLevelPpm");
    }

    private static void checkEquipment(JsonNode root) {
        var qualities = root.path("qualities");
        require(qualities.isArray() && qualities.size() == QUALITY_NAMES.size(), "品质档位");
        int sum = 0;
        for (int i = 0; i < qualities.size(); i++) {
            var quality = qualities.get(i);
            require(QUALITY_NAMES.get(i).equals(quality.path("name").asText()), "品质顺序");
            positive(quality, "multiplierPpm");
            sum += range(quality, "probabilityPpm", 0, ONE);
        }
        require(sum == ONE, "品质概率之和");
        var items = object(root, "items");
        for (var entry : items.properties()) {
            require(!entry.getKey().isBlank(), "物品编号");
            var item = entry.getValue();
            switch (item.path("category").asText()) {
                case "消耗品" -> positive(item, "tier", "value");
                case "装备" -> {
                    positive(item, "tier", "value");
                    require(Set.of("武器", "护甲", "饰品").contains(item.path("slot").asText()), "装备部位");
                    require(Set.of("attack", "defense", "maxHp").contains(item.path("stat").asText()), "装备属性");
                }
                case "工具" -> {
                    positive(item, "tier", "level");
                    probabilities(item, "speedPpm", "successPpm");
                    require(root.path("base").path("tools").has(item.path("slot").asText()), "工具归属技能");
                }
                case "材料" -> { }
                default -> throw new IllegalStateException("未知物品分类 " + entry.getKey());
            }
        }
        positive(items.path("凝神丹"), "durationMs");
        for (String pill : List.of("凝神丹", "聚气散")) {
            probabilities(items.path(pill), "value");
        }
    }

    private static void checkCombat(JsonNode root, JsonNode items, Set<String> reachable) {
        var combat = object(root, "combat");
        range(combat, "hpThresholdPct", 0, 99);
        range(combat, "qiThresholdPct", 0, 99);
        require(combat.path("stopOnMissing").isBoolean(), "缺药停战");
        positive(combat, "cooldownMs");
        var monsters = object(root, "monsters");
        require(monsters.has("灰狼"), "首战目标");
        for (var monster : monsters) {
            positive(monster, "hp", "attack", "defense", "attackIntervalMs", "respawnMs", "cultivation");
            range(monster, "qi", 0, Integer.MAX_VALUE);
            probabilities(monster, "critChancePpm", "dodgePpm");
            var drops = object(monster, "drops");
            for (var drop : drops.properties()) {
                require(items.has(drop.getKey()), "掉落引用 " + drop.getKey());
                if (range(drops, drop.getKey(), 0, ONE) == ONE) {
                    reachable.add(drop.getKey());
                }
            }
        }
    }

    private static void checkTask(String code, JsonNode task, JsonNode items, Set<String> skills) {
        require(skills.contains(task.path("skill").asText()), "技能 " + code);
        require(items.has(code) && code.equals(task.path("item").asText()), "成品引用 " + code);
        range(task, "level", 1, 100);
        positive(task, "periodMs", "quantity", "skillXp", "masteryXp", "successPpm");
        probabilities(task, "successPpm", "extraPpm", "rarePpm");
        if (task.has("rareItem") || task.path("rarePpm").asInt() > 0) {
            require(items.has(task.path("rareItem").asText()), "稀有引用 " + code);
        }
        var inputs = task.path("inputs");
        require(inputs.isObject(), "原料表 " + code);
        for (var entry : inputs.properties()) {
            require(items.has(entry.getKey()), "原料引用 " + entry.getKey());
            positive(inputs, entry.getKey());
        }
    }

    private static JsonNode object(JsonNode node, String name) {
        var value = node.path(name);
        require(value.isObject() && !value.isEmpty(), name);
        return value;
    }

    private static void probabilities(JsonNode node, String... fields) {
        for (var field : fields) {
            range(node, field, 0, ONE);
        }
    }

    private static void positive(JsonNode node, String... fields) {
        for (var field : fields) {
            range(node, field, 1, Integer.MAX_VALUE);
        }
    }

    private static int range(JsonNode node, String field, int min, int max) {
        var value = node.path(field);
        require(value.isIntegralNumber() && value.canConvertToInt()
                && value.intValue() >= min && value.intValue() <= max, field);
        return value.intValue();
    }

    private static void require(boolean valid, String context) {
        if (!valid) {
            throw new IllegalStateException("配置校验失败 " + context);
        }
    }
}
