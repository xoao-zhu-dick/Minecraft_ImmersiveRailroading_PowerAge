package com.xoao.electricage.support;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import com.xoao.electricage.IRElectricAge;

import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Read-only view of the {@code assets/immersiverailroading/electricage} folder.
 *
 * <p>Sources, in priority order: zips dropped into the game {@code mods}
 * folder, zips/folders in {@code config/immersiverailroading}, then the assets
 * embedded in this mod's own file.</p>
 */
public final class SupportPack {
    public static final String ROOT = "assets/immersiverailroading/electricage/";

    private static final List<Path> ZIP_SOURCES = new ArrayList<>();
    private static final List<Path> FOLDER_SOURCES = new ArrayList<>();
    private static Path modPath;
    private static boolean initialized;

    private SupportPack() {
    }

    /** Relative paths (below {@link #ROOT}) of every {@code suffix} file in the folder. */
    public static synchronized List<String> list(String folder, String suffix) {
        init();
        String prefix = folder + "/";
        Set<String> found = new LinkedHashSet<>();
        for (Path zipPath : ZIP_SOURCES) {
            collectZip(zipPath, prefix, suffix, found);
        }
        for (Path folderPath : FOLDER_SOURCES) {
            collectFolder(folderPath.resolve(folder), folder, suffix, found);
        }
        if (modPath != null) {
            if (Files.isDirectory(modPath)) {
                collectFolder(modPath.resolve(ROOT + folder), folder, suffix, found);
            } else {
                collectZip(modPath, prefix, suffix, found);
            }
        }
        return List.copyOf(found);
    }

    /** Raw bytes of one relative path, or {@code null} when no source has it. */
    public static synchronized byte[] read(String relative) {
        init();
        String entryName = ROOT + relative;
        for (Path zipPath : ZIP_SOURCES) {
            byte[] data = readZip(zipPath, entryName);
            if (data != null) {
                return data;
            }
        }
        for (Path folderPath : FOLDER_SOURCES) {
            Path file = folderPath.resolve(relative);
            if (Files.isRegularFile(file)) {
                try {
                    return Files.readAllBytes(file);
                } catch (IOException exception) {
                    IRElectricAge.LOGGER.warn("Failed to read pack file {}", file, exception);
                }
            }
        }
        if (modPath != null) {
            if (Files.isDirectory(modPath)) {
                Path file = modPath.resolve(entryName);
                if (Files.isRegularFile(file)) {
                    try {
                        return Files.readAllBytes(file);
                    } catch (IOException exception) {
                        IRElectricAge.LOGGER.warn("Failed to read pack file {}", file, exception);
                    }
                }
            } else {
                return readZip(modPath, entryName);
            }
        }
        return null;
    }

    public static synchronized String readText(String relative) {
        byte[] data = read(relative);
        return data == null ? null : new String(data, StandardCharsets.UTF_8);
    }

    public static synchronized boolean exists(String relative) {
        return read(relative) != null;
    }

    private static void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        try {
            Path gameDir = FMLPaths.GAMEDIR.get();
            addZipFolder(gameDir.resolve("mods"));
            Path config = FMLPaths.CONFIGDIR.get().resolve("immersiverailroading");
            addZipFolder(config);
            if (Files.isDirectory(config)) {
                try (var entries = Files.list(config)) {
                    entries.filter(Files::isDirectory).sorted().forEach(FOLDER_SOURCES::add);
                }
            }
        } catch (Throwable throwable) {
            IRElectricAge.LOGGER.warn("Failed to scan extra support-pack folders", throwable);
        }
        var modFile = ModList.get().getModFileById(IRElectricAge.MODID);
        if (modFile != null) {
            modPath = modFile.getFile().getFilePath();
        }
    }

    private static void addZipFolder(Path folder) {
        if (!Files.isDirectory(folder)) {
            return;
        }
        try (var entries = Files.list(folder)) {
            entries.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".zip"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .forEach(ZIP_SOURCES::add);
        } catch (IOException exception) {
            IRElectricAge.LOGGER.warn("Failed to scan {}", folder, exception);
        }
    }

    private static void collectZip(Path zipPath, String prefix, String suffix, Set<String> found) {
        try (ZipFile zip = new ZipFile(zipPath.toFile(), StandardCharsets.UTF_8)) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.startsWith(ROOT + prefix) || !name.endsWith(suffix)) {
                    continue;
                }
                String relative = name.substring(ROOT.length());
                String tail = relative.substring(prefix.length());
                if (tail.indexOf('/') < 0) {
                    found.add(relative);
                }
            }
        } catch (IOException exception) {
            // Not a readable pack; ignore silently so unrelated zips do not spam the log.
        }
    }

    private static void collectFolder(Path directory, String relativeFolder, String suffix, Set<String> found) {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (var entries = Files.list(directory)) {
            entries.filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.endsWith(suffix))
                    .sorted()
                    .forEach(name -> found.add(relativeFolder + "/" + name));
        } catch (IOException exception) {
            IRElectricAge.LOGGER.warn("Failed to list {}", directory, exception);
        }
    }

    private static byte[] readZip(Path zipPath, String entryName) {
        try (ZipFile zip = new ZipFile(zipPath.toFile(), StandardCharsets.UTF_8)) {
            ZipEntry entry = zip.getEntry(entryName);
            if (entry == null) {
                return null;
            }
            try (InputStream stream = zip.getInputStream(entry)) {
                return stream.readAllBytes();
            }
        } catch (IOException exception) {
            return null;
        }
    }
}
