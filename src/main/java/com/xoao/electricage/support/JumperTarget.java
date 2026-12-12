package com.xoao.electricage.support;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * Switch terminal selected with the jumper tool.
 *
 * <p>The player right-clicks a switch (or one of its exposed {@code outN}
 * markers) to store it on the tool; the next contact-wire click then ties the
 * clamp's {@code inN} to exactly this terminal.</p>
 */
public record JumperTarget(BlockPos switchPos, String outGroup) {
    private static final String TAG_ROOT = "irelectricage_jumper_target";
    private static final String TAG_POS = "switch";
    private static final String TAG_OUT = "out";

    public JumperTarget {
        switchPos = switchPos == null ? BlockPos.ZERO : switchPos.immutable();
        outGroup = outGroup == null ? "" : outGroup;
    }

    public static JumperTarget read(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag root = data.copyTag();
        if (!root.contains(TAG_ROOT, Tag.TAG_COMPOUND)) {
            return null;
        }
        CompoundTag tag = root.getCompound(TAG_ROOT);
        String out = tag.getString(TAG_OUT);
        if (out.isEmpty()) {
            return null;
        }
        return new JumperTarget(BlockPos.of(tag.getLong(TAG_POS)), out);
    }

    public static void write(ItemStack stack, JumperTarget target) {
        if (target == null) {
            clear(stack);
            return;
        }
        CompoundTag root = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag tag = new CompoundTag();
        tag.putLong(TAG_POS, target.switchPos().asLong());
        tag.putString(TAG_OUT, target.outGroup());
        root.put(TAG_ROOT, tag);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
    }

    public static void clear(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return;
        }
        CompoundTag root = data.copyTag();
        if (root.contains(TAG_ROOT)) {
            root.remove(TAG_ROOT);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        }
    }
}
