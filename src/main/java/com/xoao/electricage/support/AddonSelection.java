package com.xoao.electricage.support;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * The model chosen on one add-on tool. It is saved when the picker closes and
 * applied the next time the player right-clicks a support column.
 *
 * <p>{@code null} (no component) means "never configured" and opens the picker
 * instead. An empty {@link #id()} is an explicit "none", used to remove the
 * add-on from a column.</p>
 */
public record AddonSelection(String id, boolean mirror) {
    private static final String TAG_ROOT = "irelectricage_addon";
    private static final String TAG_ID = "id";
    private static final String TAG_MIRROR = "mirror";

    public static AddonSelection read(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag root = data.copyTag();
        if (!root.contains(TAG_ROOT, Tag.TAG_COMPOUND)) {
            return null;
        }
        CompoundTag tag = root.getCompound(TAG_ROOT);
        return new AddonSelection(tag.getString(TAG_ID), tag.getBoolean(TAG_MIRROR));
    }

    public void write(ItemStack stack) {
        CompoundTag root = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_ID, this.id);
        tag.putBoolean(TAG_MIRROR, this.mirror);
        root.put(TAG_ROOT, tag);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
    }
}
