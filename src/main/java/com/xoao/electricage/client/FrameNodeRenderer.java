package com.xoao.electricage.client;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.xoao.electricage.frame.FramePoleBlockEntity;
import com.xoao.electricage.frame.FrameTrackData;
import com.xoao.electricage.frame.FrameTypeRegistry;
import com.xoao.electricage.frame.FrameTypeRegistry.FrameType;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Draws the selected node models along a span.
 *
 * <p>Implements the "style A" group contract: the invisible {@code *_dis}
 * groups are anchors, their children follow the corresponding rope points, and
 * the {@code line}/{@code pole} parts are stretched between their anchors. The
 * {@code pose_dis} anchor is the contact-wire point, so the whole model is
 * placed relative to it.</p>
 */
final class FrameNodeRenderer {
    private static final Set<String> H_MAIN = Set.of("h_main");
    private static final Set<String> L_MAIN = Set.of("l_main");
    private static final Set<String> CLIP = Set.of("clip");
    private static final Set<String> CT = Set.of("ct");
    private static final Set<String> CL = Set.of("cl");
    private static final Set<String> LINE = Set.of("line");
    private static final Set<String> POLE = Set.of("pole");

    /** Table values pushed by the open screen, used before the block sync. */
    private static final Map<BlockPos, List<FrameTrackData>> PREVIEW = new HashMap<>();

    /**
     * Small upward nudge of the hanging clamp, because the authored
     * {@code top_p} marker sits slightly below the visual hook that should
     * carry the messenger.
     */
    private static final double TOP_CLAMP_LIFT = 0.04D;

    private FrameNodeRenderer() {
    }

    static void setPreview(BlockPos pos, List<FrameTrackData> tracks) {
        if (pos != null && tracks != null) {
            PREVIEW.put(pos.immutable(), List.copyOf(tracks));
        }
    }

    private static List<FrameTrackData> tracksFor(FramePoleBlockEntity left,
                                                  FramePoleBlockEntity right) {
        List<FrameTrackData> preview = PREVIEW.get(left.getBlockPos());
        if (preview == null) {
            preview = PREVIEW.get(right.getBlockPos());
        }
        return preview != null ? preview : left.tracks();
    }

    static void render(PoseStack poseStack, MultiBufferSource buffers,
                       FramePoleBlockEntity left, FramePoleBlockEntity right,
                       Vec3 upperL, Vec3 upperR, Vec3 lowerL, Vec3 lowerR,
                       Vec3 rotL, Vec3 rotR, double sag, Set<RenderType> usedTypes) {
        List<FrameTrackData> tracks = tracksFor(left, right);
        if (tracks.isEmpty()) {
            return;
        }
        double dx = right.getBlockPos().getX() - left.getBlockPos().getX();
        double dz = right.getBlockPos().getZ() - left.getBlockPos().getZ();
        double spanLength = Math.sqrt(dx * dx + dz * dz);
        if (spanLength < 1.0E-4D) {
            return;
        }
        Vec3 axis = new Vec3(upperR.x - upperL.x, 0.0D, upperR.z - upperL.z);
        if (axis.length() < 1.0E-4D) {
            return;
        }
        axis = axis.normalize();
        // drawSpan may pass the pole pair in either order; the saved offsets are
        // measured from the screen's left pole, so mirror when necessary.
        boolean mirrored = left.right();
        int light = LightTexture.FULL_BRIGHT;
        double baseY = left.getBlockPos().getY();

        for (FrameTrackData track : tracks) {
            if (track.platform() || track.nonElectric() || track.offset() < 0.0D
                    || track.nodeType() == null || track.nodeType().isEmpty()) {
                continue;
            }
            FrameType type = FrameTypeRegistry.byId(FrameTypeRegistry.Kind.NODE, track.nodeType());
            if (type == null) {
                continue;
            }
            String model = type.model();
            List<String> names = ObjModelRenderer.groupNames(model);
            String anchor = anchorGroup(model);
            ObjModelRenderer.Bounds pose = anchor == null ? null : group(model, anchor);
            if (pose == null) {
                continue;
            }

            double raw = Math.max(0.0D, Math.min(1.0D, track.offset() / spanLength));
            double u = mirrored ? 1.0D - raw : raw;
            Vec3 frame = upperL.add(upperR.subtract(upperL).scale(u));
            Vec3 lateral = mirrored ? axis.scale(-1.0D) : axis;
            Vec3 poseCenter = center(pose);
            // The node model is authored at roughly three times the gauge
            // scale, so the real 250 needs a 3x lateral travel for 反定位.
            double stagger = (track.reverse() ? 3.0D : 1.0D) * track.pull() / 1000.0D;
            Vec3 contact = new Vec3(
                    frame.x + lateral.x * stagger,
                    baseY + track.contactHeight(),
                    frame.z + lateral.z * stagger);
            double yaw = Math.atan2(lateral.x, lateral.z) + (track.reverse() ? Math.PI : 0.0D);
            // Models with clamps hang from the messenger: each top/topN sits on
            // the sagging cable and each line/lineN is stretched underneath it.
            boolean hung = rotL != null && rotR != null
                    && names.stream().anyMatch(n -> n.toLowerCase(Locale.ROOT).startsWith("top"));

            poseStack.pushPose();
            poseStack.translate(contact.x, contact.y, contact.z);
            poseStack.mulPose(Axis.YP.rotation((float) yaw));
            poseStack.translate(-poseCenter.x, -poseCenter.y, -poseCenter.z);
            // Anchor markers (op / pose / hpose) are never drawn; the rest are
            // drawn in the order they are authored in.
            for (String name : names) {
                if (name.equals("op") || name.startsWith("pose") || name.startsWith("hpose")
                        || name.toLowerCase(Locale.ROOT).contains("dis")) {
                    continue;
                }
                if (hung && (name.startsWith("line") || name.startsWith("top"))) {
                    continue;
                }
                draw(poseStack, buffers, model, Set.of(name), light, usedTypes);
            }
            poseStack.popPose();

            if (hung) {
                drawHung(poseStack, buffers, model, names, pose, contact, yaw,
                        rotL, rotR, sag, light, usedTypes);
            }
        }
    }

    /**
     * Draws a node whose clamps are suspended from the messenger. Every
     * {@code top}/{@code topN} group is moved onto the cable at its own
     * horizontal position, and every {@code line}/{@code lineN} group is
     * stretched from its base up to the underside of the nearest clamp.
     */
    private static void drawHung(PoseStack poseStack, MultiBufferSource buffers, String model,
                                 List<String> names, ObjModelRenderer.Bounds pose,
                                 Vec3 contact, double yaw, Vec3 rotL, Vec3 rotR, double sag,
                                 int light, Set<RenderType> usedTypes) {
        Vec3 poseCenter = center(pose);
        Map<String, ObjModelRenderer.Bounds> clamps = new LinkedHashMap<>();
        for (String name : names) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.contains("dis") || !lower.matches("top\\d*")) {
                continue;
            }
            ObjModelRenderer.Bounds bounds = group(model, name);
            if (bounds != null) {
                clamps.put(name, bounds);
            }
        }
        if (clamps.isEmpty()) {
            // Older exports only ship the invisible top_p marker.
            ObjModelRenderer.Bounds marker = group(model, "top_p");
            if (marker != null) {
                clamps.put("top_p", marker);
            }
        }
        if (clamps.isEmpty()) {
            return;
        }

        Map<String, Vec3> centres = new HashMap<>();
        for (Map.Entry<String, ObjModelRenderer.Bounds> entry : clamps.entrySet()) {
            Vec3 authored = center(entry.getValue());
            Vec3 world = anchorPoint(authored, contact, yaw, poseCenter);
            double t = FrameColumnRenderer.messengerParameter(rotL, rotR, world);
            double y = FrameColumnRenderer.messengerPoint(rotL, rotR, sag, t).y + TOP_CLAMP_LIFT;
            Vec3 centre = new Vec3(world.x, y, world.z);
            centres.put(entry.getKey(), centre);
            poseStack.pushPose();
            poseStack.translate(centre.x, centre.y, centre.z);
            poseStack.mulPose(Axis.YP.rotation((float) yaw));
            poseStack.translate(-authored.x, -authored.y, -authored.z);
            draw(poseStack, buffers, model, Set.of(entry.getKey()), light, usedTypes);
            poseStack.popPose();
        }

        for (String name : names) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.contains("dis") || !lower.matches("line\\d*")) {
                continue;
            }
            ObjModelRenderer.Bounds line = group(model, name);
            if (line == null) {
                continue;
            }
            Vec3 lineTop = new Vec3((line.minX() + line.maxX()) * 0.5D, line.maxY(),
                    (line.minZ() + line.maxZ()) * 0.5D);
            String clamp = nearestClamp(clamps, lineTop);
            if (clamp == null) {
                continue;
            }
            ObjModelRenderer.Bounds clampBounds = clamps.get(clamp);
            double clampBottom = centres.get(clamp).y + clampBounds.minY()
                    - center(clampBounds).y;
            double bottom = line.minY();
            double source = line.maxY() - bottom;
            if (source <= 1.0E-4D) {
                continue;
            }
            // Stretch vertically from the authored base up to the clamp: the
            // bottom stays put, x/z keep the authored run, only the height
            // follows the messenger.
            double targetTop = clampBottom - contact.y + poseCenter.y;
            double ratio = (targetTop - bottom) / source;
            if (ratio <= 0.01D) {
                continue;
            }
            poseStack.pushPose();
            poseStack.translate(contact.x, contact.y, contact.z);
            poseStack.mulPose(Axis.YP.rotation((float) yaw));
            poseStack.translate(-poseCenter.x, -poseCenter.y, -poseCenter.z);
            poseStack.translate(0.0D, bottom, 0.0D);
            poseStack.scale(1.0F, (float) ratio, 1.0F);
            poseStack.translate(0.0D, -bottom, 0.0D);
            draw(poseStack, buffers, model, Set.of(name), light, usedTypes);
            poseStack.popPose();
        }
    }

    /** Clamp whose authored position is closest to the given point (x/z). */
    private static String nearestClamp(Map<String, ObjModelRenderer.Bounds> clamps, Vec3 point) {
        String best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Map.Entry<String, ObjModelRenderer.Bounds> entry : clamps.entrySet()) {
            Vec3 centre = center(entry.getValue());
            double dx = centre.x - point.x;
            double dz = centre.z - point.z;
            double distance = dx * dx + dz * dz;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = entry.getKey();
            }
        }
        return best;
    }

    /** Applies the node's anchor transform (translate, yaw, anchor centre). */
    private static Vec3 anchorPoint(Vec3 local, Vec3 contact, double yaw, Vec3 poseCenter) {
        double dx = local.x - poseCenter.x;
        double dy = local.y - poseCenter.y;
        double dz = local.z - poseCenter.z;
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        return new Vec3(contact.x + dx * cos + dz * sin,
                contact.y + dy,
                contact.z - dx * sin + dz * cos);
    }

    /**
     * Bottom anchor group of a node model, in priority order: {@code op},
     * {@code pose}, then the lowest-numbered {@code poseN}. Legacy
     * {@code pose_dis} exports are still accepted.
     */
    private static String anchorGroup(String model) {
        List<String> names = ObjModelRenderer.groupNames(model);
        if (names.contains("op")) {
            return "op";
        }
        if (names.contains("pose")) {
            return "pose";
        }
        String best = null;
        int bestIndex = Integer.MAX_VALUE;
        for (String name : names) {
            if (!name.startsWith("pose")) {
                continue;
            }
            String suffix = name.substring("pose".length());
            if (suffix.startsWith(".")) {
                suffix = suffix.substring(1);
            }
            if (suffix.isEmpty()) {
                continue;
            }
            try {
                int index = Integer.parseInt(suffix);
                if (index < bestIndex) {
                    bestIndex = index;
                    best = name;
                }
            } catch (NumberFormatException ignored) {
                // Non-numeric marker such as pose_dis; handled by the fallback.
            }
        }
        if (best != null) {
            return best;
        }
        return names.contains("pose_dis") ? "pose_dis" : null;
    }

    private static void draw(PoseStack poseStack, MultiBufferSource buffers, String model,
                             Set<String> groups, int light, Set<RenderType> usedTypes) {
        RenderType type = ObjModelRenderer.renderWorld(poseStack, buffers, model, groups,
                1.0F, 1.0F, 1.0F, 1.0F, light, false);
        if (type != null) {
            usedTypes.add(type);
        }
    }

    private static ObjModelRenderer.Bounds group(String model, String name) {
        return ObjModelRenderer.groupBounds(model, name);
    }

    private static Vec3 center(ObjModelRenderer.Bounds bounds) {
        return new Vec3((bounds.minX() + bounds.maxX()) * 0.5D,
                (bounds.minY() + bounds.maxY()) * 0.5D,
                (bounds.minZ() + bounds.maxZ()) * 0.5D);
    }

    private static Vec3 top(ObjModelRenderer.Bounds bounds) {
        Vec3 center = center(bounds);
        return new Vec3(center.x, bounds.maxY(), center.z);
    }

    private static Vec3 bottom(ObjModelRenderer.Bounds bounds) {
        Vec3 center = center(bounds);
        return new Vec3(center.x, bounds.minY(), center.z);
    }
}
