package com.xoao.electricage.client;

import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.xoao.electricage.support.SupportNodes;
import com.xoao.electricage.support.SupportPoleBlockEntity;
import com.xoao.electricage.support.SupportSelection;
import com.xoao.electricage.support.SupportType;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;

/**
 * Draws one support assembly (column + registration arms + circuit arm) at the
 * current pose origin. Shared by the world ghost preview and the placed-pole
 * renderer so both look identical.
 */
final class SupportAssemblyRenderer {
    private SupportAssemblyRenderer() {
    }

    /**
     * The column sits on the anchor. Arms and the circuit arm are authored
     * around their own origins, so they are normally shifted down to hang from
     * the top of the column.
     *
     * @param nodeLocal  contact-wire node of the pointer side relative to the
     *                   pose origin, or {@code null} when no node is available.
     *                   Arms with a {@code base}/{@code pose} pair are then
     *                   leaned against the column and turned toward the node.
     * @param nodeLocalB contact-wire node of the far side of a double-sided
     *                   pole, or {@code null} for a single-sided pole.
     * @param baked      {@code true} draws the shared cached vertex buffers of
     *                   placed poles, {@code false} emits transparent ghost
     *                   geometry through the buffer source.
     */
    static void render(PoseStack poseStack, MultiBufferSource buffers, SupportSelection selection,
                       Vec3 nodeLocal, Vec3 nodeLocalB, float gaugeScale, float gaugeScaleB,
                       float red, float green, float blue, float alpha,
                       int light, boolean translucent, Set<RenderType> usedTypes, boolean baked) {
        SupportType pole = selection.pole();
        float scale = Math.max(0.01F, gaugeScale);

        // Horizontal heading of the registration arms; the column turns with
        // them and each power circuit is mounted on the opposite side.
        Vec3 columnNode = nodeLocal != null ? nodeLocal : nodeLocalB;
        float armYaw = 0.0F;
        boolean hasArmYaw = false;
        if (columnNode != null) {
            double horizontal = Math.sqrt(columnNode.x * columnNode.x + columnNode.z * columnNode.z);
            if (horizontal >= 1.0E-4D) {
                armYaw = (float) Math.atan2(columnNode.x, columnNode.z);
                hasArmYaw = true;
            }
        }
        drawRotated(poseStack, buffers, pole, 0.0F, armYaw, scale,
                red, green, blue, alpha, light, translucent, usedTypes, baked);

        drawAnchor(poseStack, buffers, selection, columnNode, scale,
                red, green, blue, alpha, light, translucent, usedTypes, baked);

        drawSide(poseStack, buffers, selection, nodeLocal, gaugeScale,
                red, green, blue, alpha, light, translucent, usedTypes, baked);
        if (nodeLocalB != null) {
            drawSide(poseStack, buffers, selection, nodeLocalB, gaugeScaleB,
                    red, green, blue, alpha, light, translucent, usedTypes, baked);
        }
    }

    /** Registration arms and circuit arm of one side of the column. */
    private static void drawSide(PoseStack poseStack, MultiBufferSource buffers,
                                 SupportSelection selection, Vec3 nodeLocal, float gaugeScale,
                                 float red, float green, float blue, float alpha, int light,
                                 boolean translucent, Set<RenderType> usedTypes, boolean baked) {
        SupportType pole = selection.pole();
        float scale = Math.max(0.01F, gaugeScale);
        float mastTop = pole == null ? 0.0F : ObjModelRenderer.maxY(pole.model()) * pole.scale() * scale;
        float armYaw = 0.0F;
        boolean hasArmYaw = false;
        if (nodeLocal != null) {
            double horizontal = Math.sqrt(nodeLocal.x * nodeLocal.x + nodeLocal.z * nodeLocal.z);
            if (horizontal >= 1.0E-4D) {
                armYaw = (float) Math.atan2(nodeLocal.x, nodeLocal.z);
                hasArmYaw = true;
            }
        }
        for (SupportType rod : selection.rods()) {
            if (nodeLocal != null
                    && drawTowardsNode(poseStack, buffers, rod, pole, nodeLocal, scale,
                    red, green, blue, alpha, light, translucent, usedTypes, baked)) {
                continue;
            }
            draw(poseStack, buffers, rod,
                    mastTop - ObjModelRenderer.maxY(rod.model()) * rod.scale() * scale, scale,
                    red, green, blue, alpha, light, translucent, usedTypes, baked);
        }
        SupportType circuit = selection.circuit();
        if (circuit != null) {
            // Circuit arm: its own base anchor rests on the column surface and
            // the body is turned away from the registration arms.
            drawCircuit(poseStack, buffers, pole, circuit, armYaw, hasArmYaw, scale,
                    red, green, blue, alpha, light, translucent, usedTypes, baked);
        }
    }

    /**
     * Places the circuit by its authored {@code base} anchor on the column
     * surface. The pose of the same mount is the circuit's wire endpoint.
     */
    private static void drawCircuit(PoseStack poseStack, MultiBufferSource buffers, SupportType pole,
                                    SupportType circuit, float armYaw, boolean hasArmYaw, float gaugeScale,
                                    float red, float green, float blue, float alpha, int light,
                                    boolean translucent, Set<RenderType> usedTypes, boolean baked) {
        SupportNodes.Mount mount = SupportNodes.circuitMount(pole, circuit, armYaw, hasArmYaw,
                gaugeScale, Vec3.ZERO);
        if (mount == null) {
            return;
        }
        poseStack.pushPose();
        poseStack.translate(mount.translateX(), mount.translateY(), mount.translateZ());
        poseStack.mulPose(Axis.YP.rotation(mount.yaw()));
        poseStack.scale(mount.scale(), mount.scale(), mount.scale());
        poseStack.translate(-mount.baseX(), -mount.baseY(), -mount.baseZ());
        drawModel(poseStack, buffers, circuit.model(), red, green, blue, alpha, light,
                translucent, usedTypes, baked);
        poseStack.popPose();
    }

    /**
     * Places one arm so its {@code base} anchor rests on the column surface and
     * its {@code pose} keeps the node's height. The arm is only turned in the
     * horizontal plane and keeps its authored length and cross-section.
     *
     * @return {@code false} when the model has no base/pose anchors
     */
    private static boolean drawTowardsNode(PoseStack poseStack, MultiBufferSource buffers, SupportType rod,
                                           SupportType pole, Vec3 nodeLocal, float gaugeScale,
                                           float red, float green, float blue, float alpha, int light,
                                           boolean translucent, Set<RenderType> usedTypes, boolean baked) {
        SupportNodes.Mount mount = SupportNodes.mount(pole, rod, nodeLocal, Vec3.ZERO, gaugeScale);
        if (mount == null) {
            return false;
        }
        poseStack.pushPose();
        poseStack.translate(mount.translateX(), mount.translateY(), mount.translateZ());
        poseStack.mulPose(Axis.YP.rotation(mount.yaw()));
        poseStack.scale(mount.scale(), mount.scale(), mount.scale());
        poseStack.translate(-mount.baseX(), -mount.baseY(), -mount.baseZ());
        drawModel(poseStack, buffers, rod.model(), red, green, blue, alpha, light,
                translucent, usedTypes, baked);
        poseStack.popPose();
        return true;
    }

    private static void draw(PoseStack poseStack, MultiBufferSource buffers, SupportType type, float offsetY,
                             float gaugeScale,
                             float red, float green, float blue, float alpha, int light,
                             boolean translucent, Set<RenderType> usedTypes, boolean baked) {
        if (type == null) {
            return;
        }
        float scale = type.scale() * gaugeScale;
        poseStack.pushPose();
        poseStack.translate(0.0F, offsetY, 0.0F);
        poseStack.scale(scale, scale, scale);
        drawModel(poseStack, buffers, type.model(), red, green, blue, alpha, light,
                translucent, usedTypes, baked);
        poseStack.popPose();
    }

    /** Draws a part at a vertical offset, turned around the column axis. */
    private static void drawRotated(PoseStack poseStack, MultiBufferSource buffers, SupportType type,
                                    float offsetY, float yaw, float gaugeScale,
                                    float red, float green, float blue, float alpha, int light,
                                    boolean translucent, Set<RenderType> usedTypes, boolean baked) {
        if (type == null) {
            return;
        }
        float scale = type.scale() * gaugeScale;
        poseStack.pushPose();
        poseStack.translate(0.0F, offsetY, 0.0F);
        poseStack.mulPose(Axis.YP.rotation(yaw));
        poseStack.scale(scale, scale, scale);
        drawModel(poseStack, buffers, type.model(), red, green, blue, alpha, light,
                translucent, usedTypes, baked);
        poseStack.popPose();
    }

    /**
     * Draws one model: placed poles reuse one GPU vertex buffer per model,
     * while ghosts keep the alpha-blended immediate path.
     */
    private static void drawModel(PoseStack poseStack, MultiBufferSource buffers, String model,
                                  float red, float green, float blue, float alpha, int light,
                                  boolean translucent, Set<RenderType> usedTypes, boolean baked) {
        drawModel(poseStack, buffers, model, null, red, green, blue, alpha, light,
                translucent, usedTypes, baked);
    }

    /**
     * 带 Animatrix 帧变换的绘制。有动画时必须走即时路径，缓存的
     * GPU 顶点缓冲烘焙不了逐帧变化的几何体。
     */
    private static void drawModel(PoseStack poseStack, MultiBufferSource buffers, String model,
                                  java.util.Map<String, org.joml.Matrix4f> transforms,
                                  float red, float green, float blue, float alpha, int light,
                                  boolean translucent, Set<RenderType> usedTypes, boolean baked) {
        boolean animated = transforms != null && !transforms.isEmpty();
        if (baked && !animated) {
            BakedModelRenderer.render(poseStack, model);
            return;
        }
        RenderType renderType = ObjModelRenderer.renderWorld(
                poseStack, buffers, model, null, transforms, red, green, blue, alpha, light, translucent);
        if (renderType != null) {
            usedTypes.add(renderType);
        }
    }

    /**
     * Draws a high-voltage switch with its authored {@code pose} marker at the
     * highest point of the column. Models without a {@code pose} object fall
     * back to their authored origin, which is where the switch exporters put
     * the mounting point. The switch turns with the column, so its blade stays
     * parallel to the track the arms point at.
     */
    static void drawSwitch(PoseStack poseStack, MultiBufferSource buffers, SupportType pole,
                           SupportType switchType, Vec3 columnNode, float gaugeScale,
                           float red, float green, float blue, float alpha, int light,
                           boolean translucent, Set<RenderType> usedTypes, boolean baked,
                           SupportPoleBlockEntity poleEntity, long gameTime) {
        if (pole == null || switchType == null || poleEntity == null) {
            return;
        }
        float scale = Math.max(0.01F, gaugeScale);
        float mastTop = ObjModelRenderer.maxY(pole.model()) * pole.scale() * scale;
        ObjModelRenderer.Point pose = ObjModelRenderer.point(switchType.model(), "pose");
        float poseX;
        float poseY;
        float poseZ;
        if (pose != null) {
            poseX = pose.x();
            poseY = pose.y();
            poseZ = pose.z();
        } else {
            // continue.obj names its marker plane instead of pose; the authored
            // origin is the same mounting point.
            Vec3 origin = ObjModelRenderer.origin(switchType.model());
            poseX = (float) origin.x;
            poseY = (float) origin.y;
            poseZ = (float) origin.z;
        }
        float yaw = 0.0F;
        if (columnNode != null) {
            double horizontal = Math.sqrt(columnNode.x * columnNode.x + columnNode.z * columnNode.z);
            if (horizontal >= 1.0E-4D) {
                yaw = (float) Math.atan2(columnNode.x, columnNode.z);
            }
        }
        float modelScale = switchType.scale() * scale;
        // READOUT/Control 和 Animatrix 共用这根支柱的控制组状态。
        String animationKey = Long.toString(poleEntity.getBlockPos().asLong());
        java.util.Map<String, org.joml.Matrix4f> transforms = new java.util.HashMap<>(
                Animatrix.transforms(switchType, animationKey, gameTime, poleEntity::controlPosition));
        transforms.putAll(ReadoutControls.transforms(switchType, poleEntity));
        poseStack.pushPose();
        poseStack.translate(0.0F, mastTop, 0.0F);
        poseStack.mulPose(Axis.YP.rotation(yaw));
        poseStack.scale(modelScale, modelScale, modelScale);
        poseStack.translate(-poseX, -poseY, -poseZ);
        drawModel(poseStack, buffers, switchType.model(), transforms, red, green, blue, alpha, light,
                translucent, usedTypes, baked);
        poseStack.popPose();
    }

    /** 下锚模型的 pose 对准接触网高度，左右方向由 mount 的 yaw 决定。 */
    private static void drawAnchor(PoseStack poseStack, MultiBufferSource buffers,
                                   SupportSelection selection, Vec3 columnNode, float scale,
                                   float red, float green, float blue, float alpha, int light,
                                   boolean translucent, Set<RenderType> usedTypes, boolean baked) {
        SupportType anchor = selection == null ? null : selection.anchor();
        if (anchor == null) {
            return;
        }
        Vec3 node = columnNode != null ? columnNode : new Vec3(0.0D, selection.height(), 0.0D);
        SupportNodes.Mount mount = SupportNodes.anchorMount(selection.pole(), anchor, node,
                Vec3.ZERO, scale, selection.anchorMirror(), selection.rods().isEmpty());
        if (mount == null) {
            return;
        }
        float modelScale = mount.scale();

        poseStack.pushPose();
        poseStack.translate(mount.translateX(), mount.translateY(), mount.translateZ());
        poseStack.mulPose(Axis.YP.rotation(mount.yaw()));
        poseStack.scale(modelScale, modelScale, modelScale);
        poseStack.translate(-mount.baseX(), -mount.baseY(), -mount.baseZ());
        drawModel(poseStack, buffers, anchor.model(), red, green, blue, alpha, light,
                translucent, usedTypes, baked);
        poseStack.popPose();
    }
}
