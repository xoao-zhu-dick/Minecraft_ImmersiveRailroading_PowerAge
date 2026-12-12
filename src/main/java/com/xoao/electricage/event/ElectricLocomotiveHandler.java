package com.xoao.electricage.event;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.xoao.electricage.Config;
import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.rollingstock.ElectricType;
import com.xoao.electricage.rollingstock.LocomotiveNbt;
import com.xoao.electricage.rollingstock.RollingStockProperties;
import com.xoao.electricage.track.TrackMarkerManager;

import cam72cam.immersiverailroading.entity.LocomotiveDiesel;
import cam72cam.immersiverailroading.util.Speed;
import cam72cam.mod.fluid.Fluid;
import cam72cam.mod.fluid.FluidStack;
import cam72cam.mod.fluid.FluidTank;
import cam72cam.mod.world.World;

import net.minecraft.server.level.ServerLevel;

/**
 * Applies EC / CC traction rules to IR diesel locomotives every server tick.
 *
 * <p>Power is cut by shutting the locomotive engine down, which makes IR return
 * zero tractive effort while leaving all of its native rolling physics (and
 * therefore inertia) untouched. The engine state is an IR-synchronized field,
 * so no custom packets are needed.</p>
 */
public final class ElectricLocomotiveHandler {
    /** Base capacitor drain per tick at full throttle, before the global multiplier. */
    private static final double BASE_DISCHARGE_PER_TICK = 5.0D;
    private static final double STATIONARY_SPEED_THRESHOLD = 0.05D;

    private static final Set<UUID> INVALID_TYPE_WARNED = ConcurrentHashMap.newKeySet();

    private ElectricLocomotiveHandler() {
    }

    public static void onWorldTick(World world) {
        if (!world.isServer || !(world.internal instanceof ServerLevel level)) {
            return;
        }
        if (!Config.ENABLE_ELECTRIC_SYSTEM.getAsBoolean()) {
            return;
        }

        for (LocomotiveDiesel locomotive : world.getEntities(LocomotiveDiesel.class)) {
            switch (RollingStockProperties.getElectricType(locomotive)) {
                case EC -> handlePantograph(locomotive, level);
                case CC -> handleCapacitor(locomotive, level);
                case INVALID -> {
                    if (INVALID_TYPE_WARNED.add(locomotive.getUUID())) {
                        IRElectricAge.LOGGER.warn(
                                "Rolling stock definition {} is tagged as both '{}' and '{}'; electric logic disabled for this locomotive.",
                                locomotive.getDefinitionID(), RollingStockProperties.TAG_EC, RollingStockProperties.TAG_CC);
                    }
                    keepElectricFuel(locomotive);
                    applyPowerCut(locomotive, true);
                }
                case NONE -> {
                    // Not an electric locomotive: never touch it.
                }
            }
        }
    }

    private static void handlePantograph(LocomotiveDiesel locomotive, ServerLevel level) {
        keepElectricFuel(locomotive);
        boolean electrified = TrackMarkerManager.isOnElectrifiedTrack(level, locomotive);
        applyPowerCut(locomotive, !electrified);
    }

    private static void handleCapacitor(LocomotiveDiesel locomotive, ServerLevel level) {
        boolean electrified = TrackMarkerManager.isOnElectrifiedTrack(level, locomotive);
        int maxCapacity = Config.CC_MAX_CAPACITY.getAsInt();
        double charge = Math.min(LocomotiveNbt.getCharge(locomotive), maxCapacity);

        if (electrified && isStationary(locomotive)) {
            double gained = Config.CC_BASE_CHARGE_PER_TICK.getAsInt() * Config.GLOBAL_CHARGE_MULTIPLIER.get();
            charge = Math.min(maxCapacity, charge + gained);
        } else if (!electrified && charge > 0.0D) {
            double throttle = Math.abs(locomotive.getThrottle());
            double drawn = BASE_DISCHARGE_PER_TICK * throttle * Config.GLOBAL_POWER_DRAW_MULTIPLIER.get();
            charge = Math.max(0.0D, charge - drawn);
        }

        LocomotiveNbt.setCharge(locomotive, charge);
        keepElectricFuel(locomotive);
        applyPowerCut(locomotive, !electrified && charge <= 0.0D);
    }

    /**
     * Shuts the engine down while no power is available and restores it when
     * power returns, without ever forcing the locomotive speed to zero.
     */
    private static void applyPowerCut(LocomotiveDiesel locomotive, boolean cut) {
        boolean forcedByUs = LocomotiveNbt.isForceCut(locomotive);

        if (cut) {
            if (locomotive.isTurnedOn()) {
                locomotive.setTurnedOn(false);
                LocomotiveNbt.setForceCut(locomotive, true);
            }
        } else if (forcedByUs) {
            locomotive.setTurnedOn(true);
            LocomotiveNbt.setForceCut(locomotive, false);
        }
    }

    private static boolean isStationary(LocomotiveDiesel locomotive) {
        Speed speed = locomotive.getCurrentSpeed();
        return speed == null || Math.abs(speed.metric()) <= STATIONARY_SPEED_THRESHOLD;
    }

    /**
     * Electric locomotives do not consume fuel. If IR is configured to require
     * fuel, keep the tank topped up so the traction logic never stalls on an
     * empty (but conceptually irrelevant) diesel tank.
     */
    private static void keepElectricFuel(LocomotiveDiesel locomotive) {
        if (!cam72cam.immersiverailroading.Config.isFuelRequired(locomotive.gauge)) {
            return;
        }

        FluidTank tank = locomotive.theTank;
        if (tank == null) {
            return;
        }

        int capacity = tank.getCapacity();
        if (capacity <= 0) {
            return;
        }

        FluidStack contents = tank.getContents();
        int amount = contents.getAmount();
        if (amount >= capacity) {
            return;
        }

        Fluid fluid = amount > 0 ? contents.getFluid() : firstAllowedFuel(locomotive);
        if (fluid == null) {
            return;
        }

        tank.fill(new FluidStack(fluid, capacity - amount), false);
    }

    private static Fluid firstAllowedFuel(LocomotiveDiesel locomotive) {
        List<Fluid> filter = locomotive.getFluidFilter();
        return filter == null || filter.isEmpty() ? null : filter.get(0);
    }
}
