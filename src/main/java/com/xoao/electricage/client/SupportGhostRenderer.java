package com.xoao.electricage.client;

import java.util.HashSet;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.xoao.electricage.Config;
import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.item.CatenaryPoleItem;
import com.xoao.electricage.support.RemoteTarget;
import com.xoao.electricage.support.SupportPlacement;
import com.xoao.electricage.support.SupportSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * In-world placement preview.
 *
 * <p>While the configured pole tool is held, the aimed block position shows the
 * full assembly: green when the position is beside a track and free, red
 * otherwise. A plain right click then performs the placement.</p>
 */
@EventBusSubscriber(modid = IRElectricAge.MODID, value = Dist.CLIENT)
public final class SupportGhostRenderer {
    private static final float VALID_RED = 0.45F;
    private static final float VALID_GREEN = 1.0F;
    private static final float VALID_BLUE = 0.55F;
    private static final float INVALID_RED = 1.0F;
    private static final float INVALID_GREEN = 0.35F;
    private static final float INVALID_BLUE = 0.35F;
    private static final float GHOST_ALPHA = 0.55F;

    private SupportGhostRenderer() {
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
        if (stack.isEmpty()) {
            return;
        }
        SupportSelection selection = SupportSelection.read(stack);
        if (!selection.isComplete()) {
            return;
        }
        // Only skip when the anchor block itself is occupied. Hiding the
        // preview because a pole merely stood nearby made it vanish while it
        // was still clearly apart from the real column.
        BlockPos anchor = CatenaryPoleItem.aimedAnchor(player);
        if (anchor == null
                || !level.getBlockState(anchor).canBeReplaced()
                || level.getBlockEntity(anchor) != null) {
            return;
        }
        RemoteTarget remote = RemoteTarget.read(stack);
        if (remote != null) {
            renderRemotePreview(event, level, anchor, selection, remote);
            return;
        }

        // Preview uses the same aiming rule as placement, so the ghost always
        // shows the direction, side count, size and gauge the placed pole will take.
        Vec3 facing = player.getLookAngle();
        SupportPlacement.Aim aim = SupportPlacement.aim(level, anchor, selection.height(), facing);
        SupportPlacement.Aim opposite = selection.doubleSide()
                ? SupportPlacement.secondSide(level, anchor, selection.height(), aim)
                : null;
        // Green must mean "place will succeed": without a resolvable rail the
        // placement returns NO_NODE, so the ghost was green yet a right click
        // opened the menu instead.
        boolean valid = aim != null && SupportPlacement.spaceFree(level, anchor);
        float red = valid ? VALID_RED : INVALID_RED;
        float green = valid ? VALID_GREEN : INVALID_GREEN;
        float blue = valid ? VALID_BLUE : INVALID_BLUE;

        Vec3 camera = event.getCamera().getPosition();
        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.translate(anchor.getX() + 0.5D - camera.x, anchor.getY() - camera.y,
                anchor.getZ() + 0.5D - camera.z);

        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        Set<RenderType> usedTypes = new HashSet<>();
        int light = LevelRenderer.getLightColor(level, anchor);
        Vec3 nodeLocal = localNode(aim, anchor);
        Vec3 nodeLocalB = localNode(opposite, anchor);
        float gaugeScale = aim == null || aim.railPos() == null
                ? 1.0F
                : SupportPlacement.gaugeScaleAt(level, aim.railPos());
        float gaugeScaleB = opposite == null || opposite.railPos() == null
                ? 1.0F
                : SupportPlacement.gaugeScaleAt(level, opposite.railPos());
        SupportAssemblyRenderer.render(poseStack, buffers, selection, nodeLocal, nodeLocalB,
                gaugeScale, gaugeScaleB, red, green, blue, GHOST_ALPHA, light, true, usedTypes, false);
        for (RenderType type : usedTypes) {
            buffers.endBatch(type);
        }
        poseStack.popPose();
    }

    /**
     * Line-end preview: the column is shown at the aimed block with its wire
     * node on the rail the player right-clicked, green within 50 blocks.
     */
    private static void renderRemotePreview(RenderLevelStageEvent event, Level level, BlockPos anchor,
                                            SupportSelection selection, RemoteTarget remote) {
        boolean valid = anchor.distSqr(remote.rail()) <= 50.0D * 50.0D;
        float red = valid ? VALID_RED : INVALID_RED;
        float green = valid ? VALID_GREEN : INVALID_GREEN;
        float blue = valid ? VALID_BLUE : INVALID_BLUE;
        Vec3 camera = event.getCamera().getPosition();
        Vec3 nodeWorld = new Vec3(remote.rail().getX() + 0.5D,
                remote.rail().getY() + selection.height(),
                remote.rail().getZ() + 0.5D);
        Vec3 nodeLocal = nodeWorld.subtract(anchor.getX() + 0.5D, anchor.getY(), anchor.getZ() + 0.5D);
        float gaugeScale = SupportPlacement.gaugeScaleAt(level, remote.rail());

        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.translate(anchor.getX() + 0.5D - camera.x, anchor.getY() - camera.y,
                anchor.getZ() + 0.5D - camera.z);
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        Set<RenderType> usedTypes = new HashSet<>();
        // 端头支柱不用架线杆：预览改为柱体 + 默认堕轮（滑轮）朝向轨道。
        SupportSelection preview = new SupportSelection(selection.poleId(), java.util.List.of(),
                "", false, selection.height(), SupportPlacement.defaultAnchorId(), false);
        SupportAssemblyRenderer.render(poseStack, buffers, preview, nodeLocal, null,
                gaugeScale, gaugeScale, red, green, blue, GHOST_ALPHA,
                LevelRenderer.getLightColor(level, anchor), true, usedTypes, false);
        for (RenderType type : usedTypes) {
            buffers.endBatch(type);
        }
        poseStack.popPose();
    }

    private static Vec3 localNode(SupportPlacement.Aim aim, BlockPos anchor) {
        return aim == null
                ? null
                : aim.point().subtract(anchor.getX() + 0.5D, anchor.getY(), anchor.getZ() + 0.5D);
    }

    private static ItemStack heldTool(LocalPlayer player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof CatenaryPoleItem) {
            return main;
        }
        ItemStack offhand = player.getOffhandItem();
        if (offhand.getItem() instanceof CatenaryPoleItem) {
            return offhand;
        }
        return ItemStack.EMPTY;
    }
}
