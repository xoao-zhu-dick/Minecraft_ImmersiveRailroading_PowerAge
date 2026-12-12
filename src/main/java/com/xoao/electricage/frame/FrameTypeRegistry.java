package com.xoao.electricage.frame;

import java.text.Collator;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.support.SupportPack;

/**
 * Column and node model catalogue for the soft cross-span table.
 *
 * <p>Reads {@code frame/_json/*.json} from the addon pack: entries with
 * category {@code frame} are column types and {@code frame_node} are node
 * (hanger) types. When no JSON metadata is installed both model folders are
 * scanned directly so the pickers still offer the available OBJ files.</p>
 */
public final class FrameTypeRegistry {
    public enum Kind {
        COLUMN,
        NODE
    }

    public record FrameType(String id, Kind kind, String model, String displayName,
                            boolean defaultSelected, String style) {
    }

    private static final String JSON_ROOT = "frame/_json";
    private static final String COLUMN_FOLDER = "frame/column";
    private static final String NODE_FOLDER = "frame/pole";
    private static final Map<Kind, List<FrameType>> CACHE = new EnumMap<>(Kind.class);

    private FrameTypeRegistry() {
    }

    public static synchronized List<FrameType> all(Kind kind) {
        if (CACHE.isEmpty()) {
            load();
        }
        return CACHE.getOrDefault(kind, List.of());
    }

    public static FrameType byId(Kind kind, String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        for (FrameType type : all(kind)) {
            if (type.id().equals(id)) {
                return type;
            }
        }
        return null;
    }

    public static FrameType defaultType(Kind kind) {
        List<FrameType> list = all(kind);
        if (list.isEmpty()) {
            return null;
        }
        for (FrameType type : list) {
            if (type.defaultSelected()) {
                return type;
            }
        }
        return list.get(0);
    }

    public static String defaultId(Kind kind) {
        FrameType type = defaultType(kind);
        return type == null ? "" : type.id();
    }

    private static void load() {
        Map<Kind, List<FrameType>> grouped = new EnumMap<>(Kind.class);
        for (Kind kind : Kind.values()) {
            grouped.put(kind, new ArrayList<>());
        }
        Set<String> seen = new HashSet<>();
        for (String relative : SupportPack.list(JSON_ROOT, ".json")) {
            String text = SupportPack.readText(relative);
            if (text == null) {
                continue;
            }
            String fileName = relative.substring(relative.lastIndexOf('/') + 1);
            String id = fileName.substring(0, fileName.length() - ".json".length());
            try {
                JsonObject json = JsonParser.parseString(text).getAsJsonObject();
                Kind kind = kindOf(json.has("category") ? json.get("category").getAsString() : null);
                if (kind == null) {
                    continue;
                }
                String modelName = json.has("model") ? json.get("model").getAsString() : id + ".obj";
                String model = modelName.indexOf('/') >= 0 ? modelName
                        : (kind == Kind.COLUMN ? COLUMN_FOLDER : NODE_FOLDER) + "/" + modelName;
                String displayName = json.has("display_name")
                        ? json.get("display_name").getAsString() : id;
                boolean defaultSelected = json.has("default") && json.get("default").getAsBoolean();
                String style = json.has("style") ? json.get("style").getAsString() : "";
                if (seen.add(kind + ":" + id)) {
                    grouped.get(kind).add(new FrameType(id, kind, model, displayName,
                            defaultSelected, style));
                }
            } catch (RuntimeException exception) {
                IRElectricAge.LOGGER.warn("Failed to read frame type {}", relative, exception);
            }
        }
        // No metadata: fall back to the model files themselves.
        for (Kind kind : Kind.values()) {
            if (!grouped.get(kind).isEmpty()) {
                continue;
            }
            String folder = kind == Kind.COLUMN ? COLUMN_FOLDER : NODE_FOLDER;
            for (String relative : SupportPack.list(folder, ".obj")) {
                String fileName = relative.substring(relative.lastIndexOf('/') + 1);
                String id = fileName.substring(0, fileName.length() - ".obj".length());
                if (seen.add(kind + ":" + id)) {
                    grouped.get(kind).add(new FrameType(id, kind, relative, id, false, ""));
                }
            }
        }
        Collator collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE);
        for (Kind kind : Kind.values()) {
            // Every picker is ordered by the displayed text.
            grouped.get(kind).sort((a, b) -> {
                int byName = collator.compare(a.displayName(), b.displayName());
                return byName != 0 ? byName : a.id().compareTo(b.id());
            });
            CACHE.put(kind, List.copyOf(grouped.get(kind)));
        }
    }

    /** Sort key: the first number in the id, so hang5/hang5z come before hang10. */
    private static int leadingNumber(String id) {
        int index = 0;
        while (index < id.length() && !Character.isDigit(id.charAt(index))) {
            index++;
        }
        int start = index;
        while (index < id.length() && Character.isDigit(id.charAt(index))) {
            index++;
        }
        if (start == index) {
            return Integer.MAX_VALUE;
        }
        try {
            return Integer.parseInt(id.substring(start, index));
        } catch (NumberFormatException exception) {
            return Integer.MAX_VALUE;
        }
    }

    private static Kind kindOf(String category) {
        if (category == null) {
            return null;
        }
        return switch (category.toLowerCase(Locale.ROOT)) {
            case "frame" -> Kind.COLUMN;
            case "frame_node" -> Kind.NODE;
            default -> null;
        };
    }
}
