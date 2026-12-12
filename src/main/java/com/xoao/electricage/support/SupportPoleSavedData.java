package com.xoao.electricage.support;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

/**
 * Per-dimension one-to-one binding between contact-wire nodes and support poles.
 *
 * <p>A node is identified by its rounded world position, which is stable because
 * the wire geometry is recomputed deterministically from IR track data.</p>
 */
public final class SupportPoleSavedData extends SavedData {
    private static final String DATA_NAME = "irelectricage_support_poles";
    private static final String TAG_BINDINGS = "bindings";
    private static final String TAG_NODE = "node";
    private static final String TAG_ANCHOR = "anchor";

    private static final SavedData.Factory<SupportPoleSavedData> FACTORY =
            new SavedData.Factory<>(SupportPoleSavedData::new, SupportPoleSavedData::load);

    private final Map<String, Long> bindings = new HashMap<>();

    public static SupportPoleSavedData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static String key(Vec3 node) {
        return String.format(Locale.ROOT, "%.2f_%.2f_%.2f", node.x, node.y, node.z);
    }

    public boolean isBound(Vec3 node) {
        return this.bindings.containsKey(key(node));
    }

    public void bind(Vec3 node, BlockPos anchor) {
        this.bindings.put(key(node), anchor.asLong());
        setDirty();
    }

    public void unbind(Vec3 node) {
        if (this.bindings.remove(key(node)) != null) {
            setDirty();
        }
    }

    public static SupportPoleSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        SupportPoleSavedData data = new SupportPoleSavedData();
        ListTag list = tag.getList(TAG_BINDINGS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            data.bindings.put(entry.getString(TAG_NODE), entry.getLong(TAG_ANCHOR));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<String, Long> entry : this.bindings.entrySet()) {
            CompoundTag data = new CompoundTag();
            data.putString(TAG_NODE, entry.getKey());
            data.putLong(TAG_ANCHOR, entry.getValue());
            list.add(data);
        }
        tag.put(TAG_BINDINGS, list);
        return tag;
    }

    /** All bound node keys, used for validation and diagnostics. */
    public List<String> boundKeys() {
        return List.copyOf(this.bindings.keySet());
    }

    /** Immutable view of node key to pole anchor. */
    public Map<String, Long> bindings() {
        return Map.copyOf(this.bindings);
    }
}
