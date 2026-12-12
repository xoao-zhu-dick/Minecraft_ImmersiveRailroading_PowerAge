package com.xoao.electricage.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.support.SupportPoleBlockEntity;
import com.xoao.electricage.support.SupportRegistry;
import com.xoao.electricage.support.SupportSelection;
import com.xoao.electricage.support.SupportType;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Draws the configured assembly of every placed support pole.
 *
 * <p>This deliberately does not use a block-entity renderer. A block-entity is
 * only drawn while its own 16x16x16 section is compiled and visible, and it is
 * skipped by the dispatcher as soon as the camera gets close to the anchor.
 * Both rules made tall columns and the assembly vanish while the player was
 * still standing right next to them - or even inside the anchor block. Drawing
 * from a render-stage event instead gives one unconditional path: every pole
 * within the view distance is submitted each frame, no matter where the camera
 * is.</p>
 */
@EventBusSubscriber(modid = IRElectricAge.MODID, value = Dist.CLIENT)
public final class SupportPoleRenderer {
    private static final int VIEW_DISTANCE = 128;
    /** Poles at or below this radius are always drawn, even when behind the camera. */
    private static final double ALWAYS_DRAW_SQR = 8.0D * 8.0D;
    /** Loaded chunks are rescanned once per second (or after moving 8 blocks). */
    private static final int RESCAN_INTERVAL = 20;

    private static Level cachedLevel;
    private static long nextRescan;
    private static Vec3 lastRescanPos = Vec3.ZERO;
    private static List<SupportPoleBlockEntity> cachedPoles = List.of();

    private SupportPoleRenderer() {
    }

    /** Placed poles found by the last chunk scan. */
    public static List<SupportPoleBlockEntity> poles() {
        return cachedPoles;
    }

    /** True when at least one placed pole stands within {@code radius} of a point. */
    public static boolean hasPoleNear(Vec3 point, double radius) {
        double radiusSqr = radius * radius;
        for (SupportPoleBlockEntity pole : cachedPoles) {
            BlockPos pos = pole.getBlockPos();
            if (pos.distToCenterSqr(point.x, point.y, point.z) <= radiusSqr) {
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Level level = minecraft.level;
        if (level == null) {
            return;
        }
        BakedModelRenderer.setProjection(event.getProjectionMatrix());
        Vec3 camera = event.getCamera().getPosition();
        long gameTime = level.getGameTime();
        if (level != cachedLevel || gameTime >= nextRescan || camera.distanceToSqr(lastRescanPos) > 64.0D) {
            rescan(level, camera, gameTime);
        }
        if (cachedPoles.isEmpty()) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        Set<RenderType> usedTypes = new HashSet<>();
        double maxDistanceSqr = (double) VIEW_DISTANCE * VIEW_DISTANCE;
        for (SupportPoleBlockEntity pole : cachedPoles) {
            if (pole.isRemoved()) {
                continue;
            }
            BlockPos pos = pole.getBlockPos();
            double dx = pos.getX() + 0.5D - camera.x;
            double dy = pos.getY() + 0.5D - camera.y;
            double dz = pos.getZ() + 0.5D - camera.z;
            double distanceSqr = dx * dx + dy * dy + dz * dz;
            if (distanceSqr > maxDistanceSqr) {
                continue;
            }
            // Only cull far poles that are clearly outside the view. Nearby
            // ones (including the block the camera is inside) are always drawn.
            if (distanceSqr > ALWAYS_DRAW_SQR
                    && !event.getFrustum().isVisible(poleBounds(pos))) {
                continue;
            }
            SupportSelection selection = new SupportSelection(pole.poleId(), pole.rodIds(),
                    pole.circuitId(), pole.doubleSide(), SupportSelection.DEFAULT_HEIGHT,
                    pole.anchorId(), pole.anchorMirror());
            // The assembly is centred on the anchor block, not on its corner.
            double centerX = pos.getX() + 0.5D;
            double centerZ = pos.getZ() + 0.5D;
            Vec3 nodeLocal = localNode(pole.node(), centerX, pos.getY(), centerZ);
            Vec3 nodeLocalB = pole.hasSecondSide()
                    ? localNode(pole.node(1), centerX, pos.getY(), centerZ)
                    : null;
            poseStack.pushPose();
            poseStack.translate(centerX - camera.x, pos.getY() - camera.y, centerZ - camera.z);
            SupportAssemblyRenderer.render(poseStack, buffers, selection, nodeLocal, nodeLocalB,
                    pole.gaugeScale(), pole.gaugeScale(1),
                    1.0F, 1.0F, 1.0F, 1.0F, LevelRenderer.getLightColor(level, pos), false, usedTypes, true);
            if (!pole.switchId().isEmpty()) {
                SupportType switchType = SupportRegistry.get(pole.switchId());
                SupportAssemblyRenderer.drawSwitch(poseStack, buffers, selection.pole(), switchType,
                        nodeLocal, pole.gaugeScale(), 1.0F, 1.0F, 1.0F, 1.0F,
                        LevelRenderer.getLightColor(level, pos), false, usedTypes, true,
                        pole, level.getGameTime());
            }
            poseStack.popPose();
        }
        for (RenderType type : usedTypes) {
            buffers.endBatch(type);
        }
    }

    /** Node relative to the anchor centre, or null when that side has no node. */
    private static Vec3 localNode(Vec3 node, double centerX, double centerY, double centerZ) {
        if (node == null || node.lengthSqr() < 1.0E-6D) {
            return null;
        }
        return node.subtract(centerX, centerY, centerZ);
    }

    /** The assembly is at most a couple of blocks thicker than its anchor and never above 16 blocks. */
    private static AABB poleBounds(BlockPos pos) {
        return new AABB(pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1.0D, pos.getY() + 16.0D, pos.getZ() + 1.0D);
    }

    private static void rescan(Level level, Vec3 camera, long gameTime) {
        cachedLevel = level;
        nextRescan = gameTime + RESCAN_INTERVAL;
        lastRescanPos = camera;
        int centerX = (int) Math.floor(camera.x) >> 4;
        int centerZ = (int) Math.floor(camera.z) >> 4;
        int radius = (VIEW_DISTANCE + 15) >> 4;
        List<SupportPoleBlockEntity> found = new ArrayList<>();
        for (int chunkX = centerX - radius; chunkX <= centerX + radius; chunkX++) {
            for (int chunkZ = centerZ - radius; chunkZ <= centerZ + radius; chunkZ++) {
                ChunkAccess chunk = level.getChunkSource()
                        .getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
                if (!(chunk instanceof LevelChunk levelChunk)) {
                    continue;
                }
                for (BlockEntity blockEntity : levelChunk.getBlockEntities().values()) {
                    if (blockEntity instanceof SupportPoleBlockEntity pole) {
                        found.add(pole);
                    }
                }
            }
        }
        cachedPoles = found;
    }
}
