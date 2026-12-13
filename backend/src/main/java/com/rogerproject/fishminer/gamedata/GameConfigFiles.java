package com.rogerproject.fishminer.gamedata;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.NavigableMap;
import java.util.TreeMap;

/** 文件校验和运行库登记分开，便于在无数据库的领域测试中读取同一份配置。 */
public final class GameConfigFiles {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    record Release(String version, long timeMs, byte[] digest, JsonNode data) {}

    private GameConfigFiles() {}

    public static JsonNode loadTest(Path root) {
        return read(root).lastEntry().getValue().data();
    }

    static NavigableMap<Long, Release> read(Path root) {
        var releases = new TreeMap<Long, Release>();
        try (var paths = Files.list(root)) {
            for (Path dir : paths.filter(p -> Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)).sorted().toList()) {
                var release = readRelease(dir);
                if (releases.putIfAbsent(release.timeMs(), release) != null) {
                    throw new IllegalStateException("重复生效时间 " + dir);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("读取配置失败 " + root, e);
        }
        if (releases.isEmpty()) {
            throw new IllegalStateException("缺少配置版本 " + root);
        }
        return releases;
    }

    private static Release readRelease(Path dir) throws IOException {
        var manifestBytes = bytes(dir.resolve("manifest.json"));
        JsonNode manifest = JSON.readTree(manifestBytes);
        String version = manifest.path("version").asText("");
        if (!version.matches("[A-Za-z0-9._-]+") || !dir.getFileName().toString().equals(version)
                || !"test".equals(manifest.path("profile").asText())) {
            throw new IllegalStateException("目录与版本或测试用途不符 " + dir);
        }
        var effectiveAt = Instant.parse(manifest.path("effectiveAt").asText());
        if (!Instant.ofEpochMilli(effectiveAt.toEpochMilli()).equals(effectiveAt)) {
            throw new IllegalStateException("配置生效时间超过毫秒精度 " + version);
        }
        ObjectNode data = JSON.createObjectNode().put("version", version);
        var files = manifest.path("files");
        if (!files.isArray() || files.isEmpty()) {
            throw new IllegalStateException("缺少配置文件列表 " + version);
        }
        var seen = new HashSet<String>();
        for (var entry : files) {
            var name = entry.path("path").asText("");
            if (!name.matches("[A-Za-z0-9_-]+\\.json") || name.equals("manifest.json") || !seen.add(name)) {
                throw new IllegalStateException("配置文件名非法或重复 " + name);
            }
            var file = dir.resolve(name);
            var content = bytes(file);
            if (!HexFormat.of().formatHex(digest(content)).equals(entry.path("sha256").asText())) {
                throw new IllegalStateException("配置文件摘要不匹配 " + file);
            }
            var node = JSON.readTree(content);
            if (!node.isObject() || node.isEmpty()) {
                throw new IllegalStateException("配置文件内容无效 " + file);
            }
            node.properties().forEach(field -> {
                if (data.has(field.getKey())) {
                    throw new IllegalStateException("重复配置键 " + field.getKey() + " " + file);
                }
                data.set(field.getKey(), field.getValue());
            });
        }
        GameConfigValidator.check(data);
        return new Release(version, effectiveAt.toEpochMilli(), digest(manifestBytes), data);
    }

    private static byte[] bytes(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("配置文件缺失或不是普通文件 " + path);
        }
        return Files.readAllBytes(path);
    }

    static byte[] digest(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
