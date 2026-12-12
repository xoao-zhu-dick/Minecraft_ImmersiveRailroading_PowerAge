package com.xoao.electricage.frame;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * First (left) column position marked on the frame tool.
 *
 * <p>The first right click only marks a position; the column is not placed
 * until the second (right) position is chosen, so a span is always placed as a
 * pair.</p>
 */
public final class FrameSelection {
    private static final String TAG_ROOT = "irelectricage_frame";
    private static final String TAG_PENDING = "pending";

    private FrameSelection() {
    }

    /** Marked left-column position, or {@code null} when nothing is marked. */
    public static BlockPos pending(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag root = data.copyTag();
        if (!root.contains(TAG_ROOT, Tag.TAG_COMPOUND)) {
            return null;
        }
        CompoundTag tag = root.getCompound(TAG_ROOT);
        return tag.contains(TAG_PENDING) ? BlockPos.of(tag.getLong(TAG_PENDING)) : null;
    }

    public static void setPending(ItemStack stack, BlockPos pos) {
        CompoundTag root = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag tag = new CompoundTag();
        tag.putLong(TAG_PENDING, pos.asLong());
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
