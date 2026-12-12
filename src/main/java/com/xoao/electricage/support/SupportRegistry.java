package com.xoao.electricage.support;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.xoao.electricage.IRElectricAge;

import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModFileInfo;

/**
 * Support-pole catalogue scanned from the electricage addon pack.
 *
 * <p>Definitions live under {@code assets/immersiverailroading/electricage}:
 * {@code stick/column}, {@code stick/pole} and {@code stick/circuit}. The pack
 * can be a zip in the game {@code mods} folder, a folder/zip in
 * {@code config/immersiverailroading}, or the copy embedded in this mod. The
 * legacy {@code assets/irelectricage/support} folder is still read when no
 * pack definition is found.</p>
 */
public final class SupportRegistry extends SimplePreparableReloadListener<Map<String, SupportType>> {
    public static final SupportRegistry INSTANCE = new SupportRegistry();
    public static final String DIRECTORY = "support";
    public static final String JSON_SUFFIX = ".json";
    public static final String COLUMN_DIRECTORY = "stick/column";
    public static final String ROD_DIRECTORY = "stick/pole";
    public static final String CIRCUIT_DIRECTORY = "stick/circuit";
    /** Wire models (one block long, laid end to end between two poles). */
    public static final String WIRE_DIRECTORY = "wire";
    /** Guy-anchor blocks that sit at the column base, their pose anchoring a stay wire. */
    public static final String ANCHOR_DIRECTORY = "stick/anchor";
    /** High-voltage switch models mounted on the column top. */
    public static final String SWITCH_DIRECTORY = "switch";
    /** Jumper clamps that hang from a contact-wire span. */
    public static final String GRID_DIRECTORY = "grid";

    /** New-format JSON roots: all stick configs in one place, all wire configs in one place. */
    public static final String STICK_JSON_ROOT = "stick/_json";
    public static final String WIRE_JSON_ROOT = "wire/_json";
    public static final String SWITCH_JSON_ROOT = "switch/_json";
    public static final String GRID_JSON_ROOT = "grid/_json";

    private static final String ASSET_PREFIX = "assets/" + IRElectricAge.MODID + "/" + DIRECTORY + "/";

    /** Menu path used by entries whose JSON has no {@code box} key. */
    public static final String DEFAULT_BOX = "未分类";

    private static final Collator MENU_COLLATOR = Collator.getInstance(Locale.SIMPLIFIED_CHINESE);
    /** Orders slash separated box paths segment by segment. */
    private static final Comparator<String> BOX_ORDER = (left, right) -> {
        String[] a = left.split("/");
        String[] b = right.split("/");
        int shared = Math.min(a.length, b.length);
        for (int i = 0; i < shared; i++) {
            int compared = MENU_COLLATOR.compare(a[i], b[i]);
            if (compared != 0) {
                return compared;
            }
        }
        return Integer.compare(a.length, b.length);
    };

    private static volatile Map<SupportCategory, List<SupportType>> byCategory = Map.of();

    private SupportRegistry() {
    }

    @Override
    protected Map<String, SupportType> prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<String, SupportType> loaded = new HashMap<>();
        // Old format: each sub-folder has its own *.json
        loadPack(COLUMN_DIRECTORY, SupportCategory.POLE, loaded);
        loadPack(ROD_DIRECTORY, SupportCategory.ROD, loaded);
        loadPack(CIRCUIT_DIRECTORY, SupportCategory.CIRCUIT, loaded);
        loadPack(WIRE_DIRECTORY, SupportCategory.WIRE, loaded);
        loadPack(ANCHOR_DIRECTORY, SupportCategory.ANCHOR, loaded);
        loadPack(GRID_DIRECTORY, SupportCategory.GRID, loaded);
        // New format: stick/_json/*.json and wire/_json/*.json (single root, category-driven)
        loadFromJsonRoot(STICK_JSON_ROOT, loaded);
        loadFromJsonRoot(WIRE_JSON_ROOT, loaded);
        loadFromJsonRoot(SWITCH_JSON_ROOT, loaded);
        loadFromJsonRoot(GRID_JSON_ROOT, loaded);
        if (loaded.isEmpty()) {
            loadLegacy(loaded);
        }
        return loaded;
    }

    private static void loadPack(String folder, SupportCategory category, Map<String, SupportType> loaded) {
        for (String relative : SupportPack.list(folder, JSON_SUFFIX)) {
            String text = SupportPack.readText(relative);
            if (text == null) {
                continue;
            }
            String fileName = relative.substring(relative.lastIndexOf('/') + 1);
            String id = fileName.substring(0, fileName.length() - JSON_SUFFIX.length());
            try {
                JsonObject json = JsonParser.parseString(text).getAsJsonObject();
                String modelName = json.has("model") ? json.get("model").getAsString() : id + ".obj";
                String model = modelName.indexOf('/') >= 0 ? modelName : folder + "/" + modelName;
                String displayName = json.has("display_name") ? json.get("display_name").getAsString() : id;
                String box = json.has("box") ? json.get("box").getAsString() : "";
                boolean defaultSelected = json.has("default") && json.get("default").getAsBoolean();
                float scale = json.has("scale") ? json.get("scale").getAsFloat() : 1.0F;
                boolean soft = json.has("soft") && json.get("soft").getAsBoolean();
                boolean messenger = json.has("messenger") && json.get("messenger").getAsBoolean();
                loaded.putIfAbsent(id, new SupportType(id, category, model, displayName, box,
                        defaultSelected, scale, soft, messenger, animations(json)));
            } catch (Exception exception) {
                IRElectricAge.LOGGER.warn("Failed to read support type {}", relative, exception);
            }
        }
    }

    /**
     * New-format loader: all JSON files live in one flat root
     * (e.g. {@code stick/_json/} or {@code wire/_json/}). Each JSON has a
     * {@code category} string so we know which sub-folder to look in.
     * Model field can be either a bare filename (resolved via category) or a
     * full path ({@code stick/pole/pole_n.obj}).
     */
    private static void loadFromJsonRoot(String jsonRoot, Map<String, SupportType> loaded) {
        for (String relative : SupportPack.list(jsonRoot, JSON_SUFFIX)) {
            String text = SupportPack.readText(relative);
            if (text == null) {
                continue;
            }
            String fileName = relative.substring(relative.lastIndexOf('/') + 1);
            String id = fileName.substring(0, fileName.length() - JSON_SUFFIX.length());
            try {
                JsonObject json = JsonParser.parseString(text).getAsJsonObject();
                SupportCategory category = SupportCategory.byName(
                        json.has("category") ? json.get("category").getAsString() : null);
                if (category == null) {
                    IRElectricAge.LOGGER.warn("New-format JSON {} has no valid 'category'", relative);
                    continue;
                }
                String modelName = json.has("model") ? json.get("model").getAsString() : id + ".obj";
                String model;
                if (modelName.indexOf('/') >= 0) {
                    // Already a path; accept both "stick/pole/pole_n.obj" and bare "pole/pole_n.obj"
                    model = (modelName.startsWith("stick/") || modelName.startsWith("wire/")
                            || modelName.startsWith("switch/") || modelName.startsWith("grid/"))
                            ? modelName : "stick/" + modelName;
                } else {
                    // Bare filename → resolve via category → folder
                    String folder = folderFor(category);
                    model = folder + "/" + modelName;
                }
                String displayName = json.has("display_name") ? json.get("display_name").getAsString() : id;
                String box = json.has("box") ? json.get("box").getAsString() : "";
                boolean defaultSelected = json.has("default") && json.get("default").getAsBoolean();
                float scale = json.has("scale") ? json.get("scale").getAsFloat() : 1.0F;
                boolean soft = json.has("soft") && json.get("soft").getAsBoolean();
                boolean messenger = json.has("messenger") && json.get("messenger").getAsBoolean();
                loaded.putIfAbsent(id, new SupportType(id, category, model, displayName, box,
                        defaultSelected, scale, soft, messenger, animations(json)));
            } catch (Exception exception) {
                IRElectricAge.LOGGER.warn("Failed to read new-format support type {}", relative, exception);
            }
        }
    }

    /** Category → the asset sub-folder where OBJ/MTL files live. */
    private static String folderFor(SupportCategory category) {
        return switch (category) {
            case POLE -> COLUMN_DIRECTORY;
            case ROD -> ROD_DIRECTORY;
            case CIRCUIT -> CIRCUIT_DIRECTORY;
            case WIRE -> WIRE_DIRECTORY;
            case ANCHOR -> ANCHOR_DIRECTORY;
            case SWITCH -> SWITCH_DIRECTORY;
            case GRID -> GRID_DIRECTORY;
        };
    }

    private static void loadLegacy(Map<String, SupportType> loaded) {
        IModFileInfo modFile = ModList.get().getModFileById(IRElectricAge.MODID);
        if (modFile == null) {
            IRElectricAge.LOGGER.warn("Unable to locate the {} mod file while loading support types", IRElectricAge.MODID);
            return;
        }
        Path path = modFile.getFile().getFilePath();
        try {
            if (Files.isDirectory(path)) {
                loadFromDirectory(path, loaded);
            } else {
                loadFromJar(path, loaded);
            }
        } catch (Exception exception) {
            IRElectricAge.LOGGER.warn("Failed to scan support type definitions", exception);
        }
    }

    @Override
    protected void apply(Map<String, SupportType> prepared, ResourceManager manager, ProfilerFiller profiler) {
        Map<SupportCategory, List<SupportType>> grouped = new EnumMap<>(SupportCategory.class);
        Collator collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE);
        for (SupportCategory category : SupportCategory.values()) {
            List<SupportType> list = new ArrayList<>();
            for (SupportType type : prepared.values()) {
                if (type.category() == category) {
                    list.add(type);
                }
            }
            // Every wrench menu is ordered by the displayed text.
            list.sort((a, b) -> {
                int byName = collator.compare(a.displayName(), b.displayName());
                return byName != 0 ? byName : a.id().compareTo(b.id());
            });
            grouped.put(category, List.copyOf(list));
        }
        byCategory = Map.copyOf(grouped);
    }

    private static void loadFromDirectory(Path modPath, Map<String, SupportType> loaded) throws IOException {
        Path directory = modPath.resolve(ASSET_PREFIX);
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (var files = Files.list(directory)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                if (!name.endsWith(JSON_SUFFIX)) {
                    continue;
                }
                String id = name.substring(0, name.length() - JSON_SUFFIX.length());
                try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    readOne(loaded, id, reader, file.toString());
                }
            }
        }
    }

    private static void loadFromJar(Path jarPath, Map<String, SupportType> loaded) throws IOException {
        try (ZipFile zip = new ZipFile(jarPath.toFile(), StandardCharsets.UTF_8)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.startsWith(ASSET_PREFIX) || !name.endsWith(JSON_SUFFIX)) {
                    continue;
                }
                String relative = name.substring(ASSET_PREFIX.length(), name.length() - JSON_SUFFIX.length());
                if (relative.indexOf('/') >= 0) {
                    continue;
                }
                try (InputStream stream = zip.getInputStream(entry);
                     Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    readOne(loaded, relative, reader, name);
                }
            }
        }
    }

    private static void readOne(Map<String, SupportType> loaded, String id, Reader reader, String source) {
        try {
            JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
            SupportCategory category = SupportCategory.byName(json.has("category") ? json.get("category").getAsString() : null);
            if (category == null) {
                IRElectricAge.LOGGER.warn("Support type {} has no valid 'category' (pole/rod/circuit)", source);
                return;
            }
            String model = json.has("model") ? json.get("model").getAsString() : "";
            String displayName = json.has("display_name") ? json.get("display_name").getAsString() : id;
            String box = json.has("box") ? json.get("box").getAsString() : "";
            boolean defaultSelected = json.has("default") && json.get("default").getAsBoolean();
            float scale = json.has("scale") ? json.get("scale").getAsFloat() : 1.0F;
            boolean soft = json.has("soft") && json.get("soft").getAsBoolean();
            boolean messenger = json.has("messenger") && json.get("messenger").getAsBoolean();
            loaded.put(id, new SupportType(id, category, model, displayName, box,
                    defaultSelected, scale, soft, messenger, animations(json)));
        } catch (Exception exception) {
            IRElectricAge.LOGGER.warn("Failed to read support type {}", source, exception);
        }
    }

    /**
     * 读取原版列车 JSON 那样的 {@code animations} 数组。
     *
     * <p>字段与列车完全一致：{@code control_group} 或 {@code readout} 二选一，
     * 外加 {@code animatrix}、{@code mode}、{@code offset}、{@code invert}、
     * {@code frames_per_tick}、{@code sound}。</p>
     */
    private static List<AnimationDef> animations(JsonObject json) {
        if (!json.has("animations") || !json.get("animations").isJsonArray()) {
            return List.of();
        }
        List<AnimationDef> result = new ArrayList<>();
        for (JsonElement element : json.getAsJsonArray("animations")) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject entry = element.getAsJsonObject();
            AnimationDef def = new AnimationDef(
                    text(entry, "control_group"), text(entry, "readout"), text(entry, "animatrix"),
                    AnimatorMode.byName(text(entry, "mode")),
                    entry.has("offset") ? entry.get("offset").getAsFloat() : 0.0F,
                    entry.has("invert") && entry.get("invert").getAsBoolean(),
                    entry.has("frames_per_tick") ? entry.get("frames_per_tick").getAsFloat() : 3.0F,
                    text(entry, "sound"));
            if (def.valid()) {
                result.add(def);
            }
        }
        return result;
    }

    private static String text(JsonObject json, String key) {
        return json.has(key) ? json.get(key).getAsString() : "";
    }

    public static List<SupportType> all(SupportCategory category) {
        return byCategory.getOrDefault(category, List.of());
    }

    /**
     * All box paths of one category, parents included. Paths come from the
     * pack JSONs, so a new {@code box} value registers itself automatically.
     */
    public static List<String> boxes(SupportCategory category) {
        List<String> paths = new ArrayList<>();
        for (SupportType type : all(category)) {
            String box = boxOf(type);
            int from = 0;
            while (true) {
                int slash = box.indexOf('/', from);
                String path = slash < 0 ? box : box.substring(0, slash);
                if (!paths.contains(path)) {
                    paths.add(path);
                }
                if (slash < 0) {
                    break;
                }
                from = slash + 1;
            }
        }
        paths.sort(BOX_ORDER);
        return paths;
    }

    /** Entries directly in {@code box}; sub-boxes are separate menu rows. */
    public static List<SupportType> inBox(SupportCategory category, String box) {
        String target = normalizeBox(box);
        List<SupportType> result = new ArrayList<>();
        for (SupportType type : all(category)) {
            String value = boxOf(type);
            if (target.isEmpty() || value.equals(target)) {
                result.add(type);
            }
        }
        return result;
    }

    private static String boxOf(SupportType type) {
        String box = normalizeBox(type.box());
        return box.isEmpty() ? DEFAULT_BOX : box;
    }

    private static String normalizeBox(String box) {
        String value = box == null ? "" : box.trim();
        while (value.startsWith("/")) {
            value = value.substring(1);
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    public static SupportType byIndex(SupportCategory category, int index) {
        List<SupportType> list = all(category);
        if (list.isEmpty()) {
            return null;
        }
        return list.get(Math.floorMod(index, list.size()));
    }

    public static SupportType get(String id) {
        for (List<SupportType> list : byCategory.values()) {
            for (SupportType type : list) {
                if (type.id().equals(id)) {
                    return type;
                }
            }
        }
        return null;
    }

    public static int defaultIndex(SupportCategory category) {
        List<SupportType> list = all(category);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).defaultSelected()) {
                return i;
            }
        }
        return 0;
    }
}
