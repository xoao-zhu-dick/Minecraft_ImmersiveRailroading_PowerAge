package com.xoao.electricage.catenary;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.xoao.electricage.IRElectricAge;

import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModFileInfo;

/**
 * Catenary catalogue scanned from {@code assets/irelectricage/catenary/*.json}.
 *
 * <p>The mod file itself is scanned (jar entries or the development resource
 * directory) instead of the server resource manager, because dedicated servers
 * do not load {@code assets} into their {@code SERVER_DATA} resource manager.
 * Client and server therefore always build the exact same ordered list.</p>
 */
public final class CatenaryRegistry extends SimplePreparableReloadListener<Map<String, CatenaryType>> {
    public static final CatenaryRegistry INSTANCE = new CatenaryRegistry();
    public static final String DIRECTORY = "catenary";
    public static final String JSON_SUFFIX = ".json";

    private static final String ASSET_PREFIX = "assets/" + IRElectricAge.MODID + "/" + DIRECTORY + "/";

    private static volatile List<CatenaryType> ordered = List.of();
    private static volatile Map<String, CatenaryType> byId = Map.of();

    private CatenaryRegistry() {
    }

    @Override
    protected Map<String, CatenaryType> prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<String, CatenaryType> loaded = new HashMap<>();
        IModFileInfo modFile = ModList.get().getModFileById(IRElectricAge.MODID);
        if (modFile == null) {
            IRElectricAge.LOGGER.warn("Unable to locate the {} mod file while loading catenaries", IRElectricAge.MODID);
            return loaded;
        }

        Path path = modFile.getFile().getFilePath();
        try {
            if (Files.isDirectory(path)) {
                loadFromDirectory(path, loaded);
            } else {
                loadFromJar(path, loaded);
            }
        } catch (Exception exception) {
            IRElectricAge.LOGGER.warn("Failed to scan catenary definitions", exception);
        }
        return loaded;
    }

    @Override
    protected void apply(Map<String, CatenaryType> prepared, ResourceManager manager, ProfilerFiller profiler) {
        List<CatenaryType> list = new ArrayList<>(prepared.values());
        // The wrench lists the styles alphabetically by their displayed name,
        // using a Chinese collator so 拼音 order is kept.
        Collator collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE);
        list.sort((a, b) -> {
            int byName = collator.compare(a.displayName(), b.displayName());
            return byName != 0 ? byName : a.id().compareTo(b.id());
        });
        ordered = List.copyOf(list);
        byId = Map.copyOf(prepared);
    }

    private static void loadFromDirectory(Path modPath, Map<String, CatenaryType> loaded) throws IOException {
        Path directory = modPath.resolve(ASSET_PREFIX);
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (Stream<Path> files = Files.list(directory)) {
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

    private static void loadFromJar(Path jarPath, Map<String, CatenaryType> loaded) throws IOException {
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

    private static void readOne(Map<String, CatenaryType> loaded, String id, Reader reader, String source) {
        try {
            JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
            if (!json.has("model")) {
                IRElectricAge.LOGGER.warn("Catenary {} is missing the mandatory 'model' field", source);
                return;
            }
            String model = json.get("model").getAsString();
            String displayName = json.has("display_name") ? json.get("display_name").getAsString() : id;
            boolean sagging = json.has("sagging") && json.get("sagging").getAsBoolean();
            boolean rigid = json.has("rigid") && json.get("rigid").getAsBoolean();
            boolean straight = json.has("straight") && json.get("straight").getAsBoolean();
            String component = json.has("component") ? json.get("component").getAsString().trim() : "";
            loaded.put(id, new CatenaryType(id, model, displayName, sagging, rigid, straight, component));
        } catch (Exception exception) {
            // A single broken json must never take the game down.
            IRElectricAge.LOGGER.warn("Failed to read catenary {}", source, exception);
        }
    }

    public static List<CatenaryType> all() {
        return ordered;
    }

    public static CatenaryType get(String id) {
        return byId.get(id);
    }

    public static CatenaryType byIndex(int index) {
        List<CatenaryType> list = ordered;
        if (list.isEmpty()) {
            return null;
        }
        return list.get(Math.floorMod(index, list.size()));
    }

    public static int indexOf(String id) {
        List<CatenaryType> list = ordered;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    public static String firstId() {
        CatenaryType first = byIndex(0);
        return first == null ? "" : first.id();
    }

    /** Soft catenary used when no explicit type was chosen. */
    public static String defaultId() {
        if (byId.containsKey("simple_catenary")) {
            return "simple_catenary";
        }
        return firstId();
    }
}
