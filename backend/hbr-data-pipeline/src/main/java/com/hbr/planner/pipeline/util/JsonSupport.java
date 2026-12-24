package com.hbr.planner.pipeline.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** JSON 读取的集中工具，统一使用 Jackson 3。 */
public final class JsonSupport {

    public static final JsonMapper MAPPER = JsonMapper.builder().build();

    private JsonSupport() {
    }

    public static JsonNode read(Path path) throws IOException {
        return MAPPER.readTree(Files.readAllBytes(path));
    }

    public static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? "" : value.asString();
    }

    public static int integer(JsonNode node, String field, int defaultValue) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? defaultValue : value.asInt();
    }

    public static long longValue(JsonNode node, String field, long defaultValue) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? defaultValue : value.asLong();
    }

    public static double decimal(JsonNode node, String field, double defaultValue) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? defaultValue : value.asDouble();
    }

    public static boolean bool(JsonNode node, String field, boolean defaultValue) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? defaultValue : value.asBoolean();
    }

    public static List<String> texts(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        List<String> result = new ArrayList<>();
        if (value != null && value.isArray()) {
            value.forEach(item -> result.add(item.asString()));
        }
        return result;
    }

    public static List<Double> doubles(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        List<Double> result = new ArrayList<>();
        if (value != null && value.isArray()) {
            value.forEach(item -> result.add(item.asDouble()));
        }
        return result;
    }

    public static List<Integer> integers(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        List<Integer> result = new ArrayList<>();
        if (value != null && value.isArray()) {
            value.forEach(item -> {
                if (item.isNumber()) {
                    result.add(item.asInt());
                }
            });
        } else if (value != null && value.isNumber()) {
            result.add(value.asInt());
        }
        return result;
    }

    public static List<Long> longs(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        List<Long> result = new ArrayList<>();
        if (value != null && value.isArray()) {
            value.forEach(item -> result.add(item.asLong()));
        }
        return result;
    }

    public static List<JsonNode> array(JsonNode node, String field) {
        if (node != null && node.isArray() && "root".equals(field)) {
            List<JsonNode> root = new ArrayList<>();
            node.forEach(root::add);
            return root;
        }
        JsonNode value = node == null ? null : node.get(field);
        List<JsonNode> result = new ArrayList<>();
        if (value != null && value.isArray()) {
            value.forEach(result::add);
        }
        return result;
    }

    public static Map<String, Integer> intMap(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        Map<String, Integer> result = new LinkedHashMap<>();
        if (value != null && value.isObject()) {
            value.properties().forEach(entry -> result.put(entry.getKey(), entry.getValue().asInt()));
        }
        return result;
    }

    public static Map<String, List<Integer>> intListMap(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        Map<String, List<Integer>> result = new LinkedHashMap<>();
        if (value != null && value.isObject()) {
            value.properties().forEach(entry -> {
                JsonNode item = entry.getValue();
                List<Integer> values = new ArrayList<>();
                if (item.isArray()) {
                    item.forEach(element -> values.add(element.asInt()));
                } else {
                    values.add(item.asInt());
                }
                result.put(entry.getKey(), values);
            });
        }
        return result;
    }
}
