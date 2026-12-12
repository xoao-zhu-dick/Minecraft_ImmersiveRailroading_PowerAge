package com.xoao.electricage.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.xoao.electricage.catenary.WireGeometry;

import net.minecraft.world.phys.Vec3;

/**
 * Shared wire-tube geometry.
 *
 * <p>The visible catenary is only drawn between support poles (see
 * {@link CatenaryWireRenderer}); there is no automatic wire along electrified
 * track segments any more. This class therefore keeps just the tube builder.</p>
 */
final class CatenaryRenderer {
    private static final int TUBE_SIDES = 6;

    private CatenaryRenderer() {
    }

    static void drawTube(PoseStack poseStack, VertexConsumer consumer, Vec3 from, Vec3 to,
                         double radius, float red, float green, float blue, float alpha) {
        Vec3 delta = to.subtract(from);
        double length = delta.length();
        if (length < WireGeometry.EPSILON) {
            return;
        }
        Vec3 direction = delta.scale(1.0D / length);
        Vec3 u = WireGeometry.normalizeOr(direction.cross(WireGeometry.WORLD_UP), WireGeometry.FORWARD);
        Vec3 v = direction.cross(u);
        Vec3 light = new Vec3(0.35D, 1.0D, 0.45D).normalize();
        PoseStack.Pose pose = poseStack.last();
        for (int i = 0; i < TUBE_SIDES; i++) {
            double a0 = Math.PI * 2.0D * i / TUBE_SIDES;
            double a1 = Math.PI * 2.0D * (i + 1) / TUBE_SIDES;
            Vec3 n0 = u.scale(Math.cos(a0)).add(v.scale(Math.sin(a0)));
            Vec3 n1 = u.scale(Math.cos(a1)).add(v.scale(Math.sin(a1)));
            Vec3 faceNormal = WireGeometry.normalizeOr(n0.add(n1), direction);
            float shade = 0.55F + 0.45F * (float) Math.max(0.0D, faceNormal.dot(light));
            float r = red * shade;
            float g = green * shade;
            float b = blue * shade;
            tubeVertex(consumer, pose, from.add(n0.scale(radius)), r, g, b, alpha);
            tubeVertex(consumer, pose, from.add(n1.scale(radius)), r, g, b, alpha);
            tubeVertex(consumer, pose, to.add(n1.scale(radius)), r, g, b, alpha);
            tubeVertex(consumer, pose, to.add(n0.scale(radius)), r, g, b, alpha);
        }
    }

    private static void tubeVertex(VertexConsumer consumer, PoseStack.Pose pose, Vec3 point,
                                   float red, float green, float blue, float alpha) {
        consumer.addVertex(pose, (float) point.x, (float) point.y, (float) point.z)
                .setColor(red, green, blue, alpha);
    }
}
