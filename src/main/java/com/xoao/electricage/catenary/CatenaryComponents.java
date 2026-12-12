package com.xoao.electricage.catenary;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.support.SupportPack;

import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

/**
 * Add-on components of the catenary, loaded from
 * {@code wire/component/_json/*.json}.
 *
 * <p>A component always inherits the built-in catenary. It either replaces one
 * part ({@code replace}: {@code hang} 吊索, {@code wire} 接触线,
 * {@code cable} 承力索) or adds a one-off structure ({@code special}: currently
 * {@code wire}). {@code distance} places the special structure: the first
 * letter is {@code s}/{@code m}/{@code e} (start/middle/end) and the trailing
 * number is the distance in centimetres, so the default {@code e50} means
 * 50 cm from the end of the span.</p>
 */
public final class CatenaryComponents
        extends SimplePreparableReloadListener<Map<String, CatenaryComponents.Component>> {
    public static final CatenaryComponents INSTANCE = new CatenaryComponents();
    private static final String ROOT = "wire/component/_json";
    private static final String JSON_SUFFIX = ".json";

    public record Component(String id, String model, String displayName,
                            String continueFrom, String replace, String special,
                            String distance, float scale) {
    }

    private static volatile Map<String, Component> byId = Map.of();
    private static volatile List<Component> specials = List.of();

    private CatenaryComponents() {
    }

    @Override
    protected Map<String, Component> prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<String, Component> loaded = new HashMap<>();
        for (String relative : SupportPack.list(ROOT, JSON_SUFFIX)) {
            String text = SupportPack.readText(relative);
            if (text == null) {
                continue;
            }
            String fileName = relative.substring(relative.lastIndexOf('/') + 1);
            String id = fileName.substring(0, fileName.length() - JSON_SUFFIX.length());
            try {
                JsonObject json = JsonParser.parseString(text).getAsJsonObject();
                String modelName = json.has("model")
                        ? json.get("model").getAsString() : id + ".obj";
                String model;
                if (modelName.indexOf('/') >= 0) {
                    model = modelName.startsWith("wire/") ? modelName : "wire/" + modelName;
                } else {
                    model = "wire/component/" + modelName;
                }
                String displayName = json.has("display_name")
                        ? json.get("display_name").getAsString() : id;
                String continueFrom = json.has("continue")
                        ? json.get("continue").getAsString() : "";
                String replace = json.has("replace")
                        ? json.get("replace").getAsString().trim() : "";
                String special = json.has("special")
                        ? json.get("special").getAsString().trim() : "";
                String distance = json.has("distance")
                        ? json.get("distance").getAsString().trim() : "";
                float scale = json.has("scale") ? json.get("scale").getAsFloat() : 1.0F;
                loaded.putIfAbsent(id, new Component(id, model, displayName,
                        continueFrom, replace, special, distance, scale));
            } catch (Exception exception) {
                IRElectricAge.LOGGER.warn("Failed to read catenary component {}", relative, exception);
            }
        }
        return loaded;
    }

    @Override
    protected void apply(Map<String, Component> prepared, ResourceManager manager, ProfilerFiller profiler) {
        List<Component> list = new ArrayList<>(prepared.values());
        list.sort(Comparator.comparing(Component::id));
        byId = Map.copyOf(prepared);
        List<Component> addOns = new ArrayList<>();
        for (Component component : list) {
            if (!component.special().isEmpty()) {
                addOns.add(component);
            }
        }
        specials = List.copyOf(addOns);
    }

    public static Component get(String id) {
        return id == null || id.isEmpty() ? null : byId.get(id);
    }

    /** Special components shown as checkboxes in the wrench, ordered by id. */
    public static List<Component> specials() {
        return specials;
    }
}
