package com.xoao.electricage.support;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * Pending line-end placement: the rail the player right-clicked to pick a
 * facing direction. The next right click on a free block within 50 blocks
 * places the column away from the track.
 */
public record RemoteTarget(BlockPos rail) {
    private static final String TAG_ROOT = "irelectricage_remote";
    private static final String TAG_RAIL = "rail";

    public static RemoteTarget read(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag root = data.copyTag();
        if (!root.contains(TAG_ROOT, Tag.TAG_COMPOUND)) {
            return null;
        }
        CompoundTag tag = root.getCompound(TAG_ROOT);
        if (!tag.contains(TAG_RAIL)) {
            return null;
        }
        return new RemoteTarget(BlockPos.of(tag.getLong(TAG_RAIL)));
    }

    public static void write(ItemStack stack, BlockPos rail) {
        CompoundTag root = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag tag = new CompoundTag();
        tag.putLong(TAG_RAIL, rail.asLong());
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
