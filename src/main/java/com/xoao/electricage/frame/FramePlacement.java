package com.xoao.electricage.frame;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Placement rules shared by the tool and its ghost preview. */
public final class FramePlacement {
    /** Shortest and longest span accepted between the two columns. */
    public static final double MIN_SPAN = 2.0D;
    public static final double MAX_SPAN = 64.0D;

    private FramePlacement() {
    }

    /** Yaw that turns the model's authored -Z bracket side towards a direction. */
    public static float yawTowards(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, -dz));
    }

    /**
     * Direction a lone (left) column faces: where the player looks.
     * Falls back to the body direction when looking straight up or down.
     */
    public static float lookYaw(Player player) {
        Vec3 look = player.getLookAngle();
        double length = Math.sqrt(look.x * look.x + look.z * look.z);
        if (length < 1.0E-4D) {
            float body = (float) Math.toRadians(player.getYRot());
            return yawTowards(-Math.sin(body), Math.cos(body));
        }
        return yawTowards(look.x, look.z);
    }

    /** Yaw from one column position to the other. */
    public static float yawBetween(net.minecraft.core.BlockPos from,
                                   net.minecraft.core.BlockPos to) {
        return yawTowards(to.getX() - from.getX(), to.getZ() - from.getZ());
    }

    public static boolean spanInRange(net.minecraft.core.BlockPos a,
                                      net.minecraft.core.BlockPos b) {
        double distance = Math.sqrt(a.distSqr(b));
        return distance >= MIN_SPAN && distance <= MAX_SPAN && !a.equals(b);
    }
}
