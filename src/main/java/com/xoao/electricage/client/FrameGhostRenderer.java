package com.xoao.electricage.client;

import java.util.HashSet;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.xoao.electricage.Config;
import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.frame.FramePlacement;
import com.xoao.electricage.frame.FramePoleBlockEntity;
import com.xoao.electricage.frame.FrameSelection;
import com.xoao.electricage.item.CatenaryFrameItem;
import com.xoao.electricage.item.CatenaryPoleItem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Placement preview of the frame tool.
 *
 * <p>Before the first column is marked the aimed block shows the left column.
 * After marking, the marked column pulses (scale up and down) in green, and the
 * aimed block shows the right column already facing it. The second click places
 * both.</p>
 */
@EventBusSubscriber(modid = IRElectricAge.MODID, value = Dist.CLIENT)
public final class FrameGhostRenderer {
    private static final float VALID_RED = 0.45F;
    private static final float VALID_GREEN = 1.0F;
    private static final float VALID_BLUE = 0.55F;
    private static final float GHOST_ALPHA = 0.55F;
    private static final double PULSE_AMPLITUDE = 0.035D;
    private static final double PULSE_SPEED = 0.25D;

    private FrameGhostRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        Level level = minecraft.level;
        if (player == null || level == null || !Config.ENABLE_ELECTRIC_SYSTEM.getAsBoolean()) {
            return;
        }
        ItemStack stack = heldTool(player);
        if (!(stack.getItem() instanceof CatenaryFrameItem)) {
            return;
        }
        BlockPos pending = FrameSelection.pending(stack);
        BlockPos anchor = CatenaryPoleItem.aimedAnchor(player);
        boolean anchorFree = anchor != null && placeable(level, anchor) && !aimsAtColumn(player, level);

        Vec3 camera = event.getCamera().getPosition();
        PoseStack poseStack = event.getPoseStack();
        Set<RenderType> usedTypes = new HashSet<>();

        if (pending != null) {
            // Second position: show the right column already facing the marker.
            if (anchorFree && !anchor.equals(pending)
                    && FramePlacement.spanInRange(pending, anchor)) {
                renderAt(poseStack, minecraft, level, camera, anchor,
                        FramePlacement.yawBetween(anchor, pending), true, 1.0D, usedTypes);
            }
            // Marked left column keeps pulsing until the pair is placed.
            if (placeable(level, pending)) {
                float yaw = anchorFree && !anchor.equals(pending)
                        ? FramePlacement.yawBetween(pending, anchor)
                        : FramePlacement.lookYaw(player);
                double time = level.getGameTime();
                double pulse = 1.0D + PULSE_AMPLITUDE * Math.sin(time * PULSE_SPEED);
                renderAt(poseStack, minecraft, level, camera, pending, yaw, false, pulse, usedTypes);
            }
        } else if (anchorFree) {
            renderAt(poseStack, minecraft, level, camera, anchor,
                    FramePlacement.lookYaw(player), false, 1.0D, usedTypes);
        }

        for (RenderType type : usedTypes) {
            minecraft.renderBuffers().bufferSource().endBatch(type);
        }
    }

    private static void renderAt(PoseStack poseStack, Minecraft minecraft, Level level,
                                 Vec3 camera, BlockPos pos, float yaw, boolean right,
                                 double scale, Set<RenderType> usedTypes) {
        poseStack.pushPose();
        poseStack.translate(pos.getX() + 0.5D - camera.x, pos.getY() - camera.y,
                pos.getZ() + 0.5D - camera.z);
        poseStack.scale((float) scale, (float) scale, (float) scale);
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        FrameColumnRenderer.render(poseStack, buffers, FrameColumnRenderer.defaultModel(),
                yaw, right,
                FramePoleBlockEntity.DEFAULT_UPPER, FramePoleBlockEntity.DEFAULT_LOWER,
                false, 0.0F,
                VALID_RED, VALID_GREEN, VALID_BLUE, GHOST_ALPHA,
                LevelRenderer.getLightColor(level, pos), true, usedTypes);
        poseStack.popPose();
    }

    private static boolean placeable(Level level, BlockPos pos) {
        return level.isLoaded(pos)
                && level.getBlockState(pos).canBeReplaced()
                && level.getBlockEntity(pos) == null;
    }

    /** Aiming straight at a placed column: do not stack a ghost on top of it. */
    private static boolean aimsAtColumn(LocalPlayer player, Level level) {
        HitResult hit = player.pick(CatenaryPoleItem.REACH, 1.0F, false);
        return hit instanceof BlockHitResult blockHit
                && hit.getType() == HitResult.Type.BLOCK
                && level.getBlockEntity(blockHit.getBlockPos()) instanceof FramePoleBlockEntity;
    }

    private static ItemStack heldTool(LocalPlayer player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof CatenaryFrameItem) {
            return main;
        }
        ItemStack offhand = player.getOffhandItem();
        if (offhand.getItem() instanceof CatenaryFrameItem) {
            return offhand;
        }
        return ItemStack.EMPTY;
    }
}
