package com.xoao.electricage.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.xoao.electricage.track.TrackMarkerManager;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/**
 * Minimal admin command surface for electrifying IR track segments.
 * No GUI or block interaction is added by the mod.
 */
public final class ElectricAgeCommand {
    private ElectricAgeCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("irelectricage")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("track")
                        .then(Commands.literal("electrify")
                                .executes(context -> setMarker(context, true)))
                        .then(Commands.literal("unelectrify")
                                .executes(context -> setMarker(context, false)))
                        .then(Commands.literal("status")
                                .executes(ElectricAgeCommand::status))));
    }

    private static int setMarker(CommandContext<CommandSourceStack> context, boolean electrified)
            throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        BlockPos marker = findMarker(source);
        if (marker == null) {
            source.sendFailure(Component.translatable("commands.irelectricage.no_track"));
            return 0;
        }

        TrackMarkerManager.setElectrified(source.getLevel(), marker, electrified);
        String key = electrified
                ? "commands.irelectricage.electrified"
                : "commands.irelectricage.unelectrified";
        source.sendSuccess(() -> Component.translatable(key, marker.getX(), marker.getY(), marker.getZ()), true);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        BlockPos marker = findMarker(source);
        if (marker == null) {
            source.sendFailure(Component.translatable("commands.irelectricage.no_track"));
            return 0;
        }

        boolean electrified = TrackMarkerManager.isElectrified(source.getLevel(), marker);
        String key = electrified
                ? "commands.irelectricage.status.electrified"
                : "commands.irelectricage.status.unelectrified";
        source.sendSuccess(() -> Component.translatable(key, marker.getX(), marker.getY(), marker.getZ()), false);
        return 1;
    }

    private static BlockPos findMarker(CommandSourceStack source) throws CommandSyntaxException {
        ServerLevel level = source.getLevel();
        BlockPos origin = BlockPos.containing(source.getPlayerOrException().position());
        return TrackMarkerManager.findTrackMarkerNear(level, origin);
    }
}
