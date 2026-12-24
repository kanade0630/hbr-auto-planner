package com.hbr.planner.pipeline.normalize;

import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/** 仅覆盖展示文本，绝不改写日文原始数值字段。 */
public final class LocalizationOverlay {

    private final Map<String, String> zhCnById = new HashMap<>();
    private final Map<String, String> zhCnByLabel = new HashMap<>();
    private final Map<String, String> zhTw = new HashMap<>();

    public LocalizationOverlay(Path rawDir) throws IOException {
        loadCn(rawDir.resolve("cn"));
        loadZhTw(rawDir.resolve("zhTW.json"));
    }

    public LocalizedText text(String ja, String label) {
        String cn = zhCnById.getOrDefault(label, zhCnByLabel.getOrDefault(label, ""));
        String tw = zhTw.getOrDefault(label, zhTw.getOrDefault(label + ".name", ""));
        return new LocalizedText(ja, cn, tw);
    }

    public String zhCn(String idOrLabel) {
        return zhCnById.getOrDefault(idOrLabel, zhCnByLabel.getOrDefault(idOrLabel, ""));
    }

    public String zhTw(String key) {
        return zhTw.getOrDefault(key, "");
    }

    private void loadCn(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (var paths = Files.list(directory)) {
            for (Path path : paths.filter(item -> item.toString().endsWith(".json")).toList()) {
                JsonNode root = JsonSupport.read(path);
                JsonNode entries = root.isArray() ? root : root.get("root");
                if (entries == null || !entries.isArray()) {
                    continue;
                }
                for (JsonNode entry : entries) {
                    String id = JsonSupport.text(entry, "id");
                    String label = JsonSupport.text(entry, "label");
                    String name = JsonSupport.text(entry, "name");
                    if (!id.isBlank() && !name.isBlank()) {
                        zhCnById.put(id, name);
                    }
                    if (!label.isBlank() && !name.isBlank()) {
                        zhCnByLabel.put(label, name);
                    }
                    String desc = firstText(entry, "desc", "description");
                    if (!label.isBlank() && !desc.isBlank()) {
                        zhCnByLabel.put(label + ".desc", desc);
                    }
                    String text = JsonSupport.text(entry, "text");
                    if (!label.isBlank() && !text.isBlank()) {
                        zhCnByLabel.put(label + ".text", text);
                    }
                }
            }
        }
    }

    private void loadZhTw(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            return;
        }
        JsonNode root = JsonSupport.read(path);
        for (var table : root.properties()) {
            JsonNode fields = table.getValue();
            if (!fields.isObject()) {
                continue;
            }
            for (var field : fields.properties()) {
                JsonNode entries = field.getValue();
                if (!entries.isObject()) {
                    continue;
                }
                String fieldName = field.getKey();
                boolean nameField = fieldName.equals("name") || fieldName.equals("boostername")
                        || fieldName.equals("rulename") || fieldName.equals("difficultyname");
                boolean descField = fieldName.equals("description") || fieldName.equals("text")
                        || fieldName.equals("info") || fieldName.equals("battledescription")
                        || fieldName.equals("sub");
                for (var entry : entries.properties()) {
                    if (!entry.getValue().isString()) {
                        continue;
                    }
                    String label = entry.getKey();
                    String text = entry.getValue().asString();
                    if (nameField) {
                        zhTw.putIfAbsent(label, text);
                        zhTw.putIfAbsent(label + ".name", text);
                    } else if (descField) {
                        zhTw.putIfAbsent(label + ".desc", text);
                        zhTw.putIfAbsent(label + ".text", text);
                    }
                }
            }
        }
    }

    private static String firstText(JsonNode node, String... fields) {
        for (String field : fields) {
            String value = JsonSupport.text(node, field);
            if (!value.isBlank()) {
                return value;
            }
        }
        return "";
    }
}
