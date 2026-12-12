package com.xoao.electricage.rollingstock;

import cam72cam.immersiverailroading.entity.EntityRollingStock;

import net.minecraft.nbt.CompoundTag;

/**
 * Persistent per-locomotive electric data, stored in the same vanilla NBT
 * compound that IR rolling stock entities already use.
 */
public final class LocomotiveNbt {
    private static final String TAG_CHARGE = "irelectricage:charge";
    private static final String TAG_FORCED_CUT = "irelectricage:forced_cut";

    private LocomotiveNbt() {
    }

    public static double getCharge(EntityRollingStock stock) {
        return persistentData(stock).getDouble(TAG_CHARGE);
    }

    public static void setCharge(EntityRollingStock stock, double charge) {
        persistentData(stock).putDouble(TAG_CHARGE, Math.max(0.0D, charge));
    }

    public static boolean isForceCut(EntityRollingStock stock) {
        return persistentData(stock).getBoolean(TAG_FORCED_CUT);
    }

    public static void setForceCut(EntityRollingStock stock, boolean forceCut) {
        CompoundTag data = persistentData(stock);
        if (forceCut) {
            data.putBoolean(TAG_FORCED_CUT, true);
        } else {
            data.remove(TAG_FORCED_CUT);
        }
    }

    private static CompoundTag persistentData(EntityRollingStock stock) {
        return stock.internal.getPersistentData();
    }
}
