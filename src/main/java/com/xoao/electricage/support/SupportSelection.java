package com.xoao.electricage.support;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * Catalogue selection stored on the handheld pole tool.
 *
 * <p>The selection screen writes it into the item's custom data, so right
 * clicking in the world can place the same assembly without reopening the
 * screen. Ids are used instead of indices so a pack update cannot silently
 * change what gets placed.</p>
 */
public record SupportSelection(String poleId, List<String> rodIds, String circuitId, boolean doubleSide,
                               float height, String anchorId, boolean anchorMirror) {
    private static final String TAG_ROOT = "irelectricage_support";
    private static final String TAG_POLE = "pole";
    private static final String TAG_RODS = "rods";
    private static final String TAG_CIRCUIT = "circuit";
    private static final String TAG_DOUBLE_SIDE = "double_side";
    private static final String TAG_HEIGHT = "height";
    private static final String TAG_ANCHOR = "anchor";
    private static final String TAG_ANCHOR_MIRROR = "anchor_mirror";

    /** Catenary height used when nothing else is configured. */
    public static final float DEFAULT_HEIGHT = 6.5F;

    public static final SupportSelection EMPTY = new SupportSelection("", List.of(), "", false, DEFAULT_HEIGHT, "", false);

    public SupportSelection {
        if (!(height > 0.0F)) {
            height = DEFAULT_HEIGHT;
        }
        if (anchorId == null) {
            anchorId = "";
        }
    }

    public static SupportSelection read(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return EMPTY;
        }
        CompoundTag root = data.copyTag();
        if (!root.contains(TAG_ROOT, Tag.TAG_COMPOUND)) {
            return EMPTY;
        }
        CompoundTag tag = root.getCompound(TAG_ROOT);
        List<String> rods = new ArrayList<>();
        ListTag list = tag.getList(TAG_RODS, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            rods.add(list.getString(i));
        }
        String anchorId = tag.contains(TAG_ANCHOR) ? tag.getString(TAG_ANCHOR) : "";
        boolean anchorMirror = tag.contains(TAG_ANCHOR_MIRROR) && tag.getBoolean(TAG_ANCHOR_MIRROR);
        return new SupportSelection(tag.getString(TAG_POLE), List.copyOf(rods),
                tag.getString(TAG_CIRCUIT), tag.getBoolean(TAG_DOUBLE_SIDE),
                tag.getFloat(TAG_HEIGHT), anchorId, anchorMirror);
    }

    public void write(ItemStack stack) {
        CompoundTag root = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_POLE, this.poleId);
        ListTag rods = new ListTag();
        for (String id : this.rodIds) {
            rods.add(StringTag.valueOf(id));
        }
        tag.put(TAG_RODS, rods);
        tag.putString(TAG_CIRCUIT, this.circuitId);
        tag.putBoolean(TAG_DOUBLE_SIDE, this.doubleSide);
        tag.putFloat(TAG_HEIGHT, this.height);
        tag.putString(TAG_ANCHOR, this.anchorId);
        tag.putBoolean(TAG_ANCHOR_MIRROR, this.anchorMirror);
        root.put(TAG_ROOT, tag);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
    }

    public boolean isComplete() {
        // Only the column is mandatory; the registration arm and the circuit
        // arm may both be "none".
        return !this.poleId.isEmpty();
    }

    public SupportType pole() {
        return SupportRegistry.get(this.poleId);
    }

    public List<SupportType> rods() {
        List<SupportType> types = new ArrayList<>(this.rodIds.size());
        for (String id : this.rodIds) {
            SupportType type = SupportRegistry.get(id);
            if (type != null) {
                types.add(type);
            }
        }
        return types;
    }

    public SupportType circuit() {
        return SupportRegistry.get(this.circuitId);
    }

    public SupportType anchor() {
        return SupportRegistry.get(this.anchorId);
    }
}
