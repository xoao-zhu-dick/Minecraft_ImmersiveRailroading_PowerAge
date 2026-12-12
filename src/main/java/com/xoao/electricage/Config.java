package com.xoao.electricage;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Common (server-side) configuration, written to {@code config/irelectricage.toml}.
 */
public final class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue ENABLE_ELECTRIC_SYSTEM = BUILDER
            .comment("Master switch for all electric locomotive logic.")
            .define("enable_electric_system", true);

    public static final ModConfigSpec.IntValue CC_MAX_CAPACITY = BUILDER
            .comment("Maximum stored charge of a CC supercapacitor locomotive.")
            .defineInRange("cc_max_capacity", 10000, 1, Integer.MAX_VALUE);

    public static final ModConfigSpec.IntValue CC_BASE_CHARGE_PER_TICK = BUILDER
            .comment("Base charge added per tick while a CC locomotive is stationary on electrified track.")
            .defineInRange("cc_base_charge_per_tick", 5, 0, Integer.MAX_VALUE);

    public static final ModConfigSpec.DoubleValue GLOBAL_POWER_DRAW_MULTIPLIER = BUILDER
            .comment("Global multiplier applied to locomotive power draw.")
            .defineInRange("global_power_draw_multiplier", 1.0D, 0.0D, 1000.0D);

    public static final ModConfigSpec.DoubleValue GLOBAL_CHARGE_MULTIPLIER = BUILDER
            .comment("Global multiplier applied to CC charging speed.")
            .defineInRange("global_charge_multiplier", 1.0D, 0.0D, 1000.0D);

    public static final ModConfigSpec.BooleanValue CATENARY_RENDER_MASTS = BUILDER
            .comment("Render catenary masts. Keep off to verify only the red wires first.",
                    "When on: one mast every 5 blocks of wire, none on chords shorter than 5 blocks.")
            .define("catenary_render_masts", false);

    public static final ModConfigSpec.DoubleValue CATENARY_WIRE_EXTENSION = BUILDER
            .comment("Extra straight wire length added outside each segment endpoint, in blocks.",
                    "Only the wire is extended; the track segment itself is untouched.")
            .defineInRange("catenary_wire_extension", 0.8D, 0.0D, 2.0D);

    public static final ModConfigSpec SPEC = BUILDER.build();

    private Config() {
    }
}
