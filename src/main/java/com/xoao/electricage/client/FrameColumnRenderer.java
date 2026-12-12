package com.xoao.electricage.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.frame.FramePoleBlockEntity;
import com.xoao.electricage.frame.FrameTypeRegistry;
import com.xoao.electricage.frame.FrameTypeRegistry.FrameType;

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
 * Draws every placed soft cross-span column.
 *
 * <p>The model is split by its authored object groups: the base sits on the
 * anchor, the upper and lower retaining-rope clamps are shifted to the stored
 * rope heights, and the top rotator stays at its authored height while the
 * whole column is turned so the brackets face the span. {@code *_normal} parts
 * belong to the left column, {@code *_reverse} parts to the right one.</p>
 *
 * <p>Like the support-pole renderer this runs from a render-stage event instead
 * of a block-entity renderer, so a tall column never vanishes when the camera
 * is close or inside its anchor block.</p>
 */
@EventBusSubscriber(modid = IRElectricAge.MODID, value = Dist.CLIENT)
public final class FrameColumnRenderer {
    static final String MODEL = "frame/column/frame1.obj";
    /**
     * Column model chosen in the span table for this column: the left column
     * uses {@code leftType}, the right one {@code rightType}. Falls back to the
     * embedded frame1 when the pack defines no column type.
     */
    static String modelOf(FramePoleBlockEntity column) {
        String id = column.right() ? column.rightColumnType() : column.leftColumnType();
        FrameType type = FrameTypeRegistry.byId(FrameTypeRegistry.Kind.COLUMN, id);
        return type == null ? MODEL : type.model();
    }

    /** Model of the default column type, used by the placement ghost. */
    static String defaultModel() {
        FrameType type = FrameTypeRegistry.defaultType(FrameTypeRegistry.Kind.COLUMN);
        return type == null ? MODEL : type.model();
    }

    private static final Set<String> BASE = Set.of("base");
    private static final Set<String> UPPER_LEFT = Set.of("hsoild", "hsoild_normal");
    private static final Set<String> UPPER_RIGHT = Set.of("hsoild", "hsoild_reverse");
    private static final Set<String> LOWER_LEFT = Set.of("lsoild", "lsoild_normal");
    private static final Set<String> LOWER_RIGHT = Set.of("lsoild", "lsoild_reverse");
    private static final Set<String> ROT_COMMON = Set.of("rot", "rot_main");
    /** Double transverse messenger: authored as the "dob" rotator. */
    private static final Set<String> ROT_DOUBLE = Set.of("rot_main_dob",
            "rot_main_dob_line1", "rot_main_dob_line2");
    /** Single transverse messenger: authored as the "sin" rotator. */
    private static final Set<String> ROT_SINGLE = Set.of("rot_main_sin", "rot_main_sin_line");

    // Span lines between the two columns. Radii are halved from the earlier
    // values so the messenger and retaining ropes look thinner.
    private static final double ROPE_RADIUS = 0.015D;
    private static final double MESSENGER_RADIUS = 0.0125D;
    private static final double DROPPER_RADIUS = 0.0075D;
    private static final double DROPPER_SPACING = 2.5D;
    private static final int MESSENGER_SEGMENTS = 18;
    private static final float[] ROPE_COLOR = {0.72F, 0.72F, 0.70F};
    private static final float[] MESSENGER_COLOR = {0.33F, 0.33F, 0.36F};

    private static final int VIEW_DISTANCE = 192;
    /** Columns at or below this radius are always drawn, even behind the camera. */
    private static final double ALWAYS_DRAW_SQR = 8.0D * 8.0D;
    private static final int RESCAN_INTERVAL = 20;

    private static Level cachedLevel;
    private static long nextRescan;
    private static Vec3 lastRescanPos = Vec3.ZERO;
    private static List<FramePoleBlockEntity> cachedColumns = List.of();

    /** Columns of the last rescan; used by the wiring overlay and its picking. */
    public static List<FramePoleBlockEntity> columns() {
        return cachedColumns;
    }

    private FrameColumnRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        // Translucent stage keeps tall columns visible even when the camera is
        // right next to (or inside) the anchor block.
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Level level = minecraft.level;
        if (level == null) {
            return;
        }
        Vec3 camera = event.getCamera().getPosition();
        long gameTime = level.getGameTime();
        if (level != cachedLevel || gameTime >= nextRescan || camera.distanceToSqr(lastRescanPos) > 64.0D) {
            rescan(level, camera, gameTime);
        }
        if (cachedColumns.isEmpty()) {
            return;
        }

        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        Set<RenderType> usedTypes = new HashSet<>();
        double maxDistanceSqr = (double) VIEW_DISTANCE * VIEW_DISTANCE;
        for (FramePoleBlockEntity column : cachedColumns) {
            if (column.isRemoved()) {
                continue;
            }
            BlockPos pos = column.getBlockPos();
            double centerX = pos.getX() + 0.5D;
            double centerZ = pos.getZ() + 0.5D;
            double dx = centerX - camera.x;
            double dy = pos.getY() + 0.5D - camera.y;
            double dz = centerZ - camera.z;
            double distanceSqr = dx * dx + dy * dy + dz * dz;
            if (distanceSqr > maxDistanceSqr) {
                continue;
            }
            if (distanceSqr > ALWAYS_DRAW_SQR && !event.getFrustum().isVisible(columnBounds(pos))) {
                continue;
            }
            FramePoleBlockEntity mate = mateOf(level, column);
            float pitch = mate == null ? 0.0F : rotPitch(column, mate);
            poseStack.pushPose();
            poseStack.translate(centerX - camera.x, pos.getY() - camera.y, centerZ - camera.z);
            render(poseStack, buffers, modelOf(column), column.yaw(), column.right(),
                    column.upperHeight(), column.lowerHeight(), column.doubleMessenger(), pitch,
                    1.0F, 1.0F, 1.0F, 1.0F, LevelRenderer.getLightColor(level, pos),
                    false, usedTypes);
            poseStack.popPose();
        }
        // Spans are drawn independently of the per-column frustum check: when
        // standing at one column the other one is behind the camera, and tying
        // the whole span to it made the wires disappear up close.
        for (FramePoleBlockEntity column : cachedColumns) {
            if (column.isRemoved()) {
                continue;
            }
            FramePoleBlockEntity mate = mateOf(level, column);
            BlockPos pos = column.getBlockPos();
            if (mate == null || pos.asLong() > mate.getBlockPos().asLong()) {
                continue;
            }
            BlockPos matePos = mate.getBlockPos();
            double midX = (pos.getX() + matePos.getX() + 1.0D) * 0.5D;
            double midZ = (pos.getZ() + matePos.getZ() + 1.0D) * 0.5D;
            double midY = (pos.getY() + matePos.getY()) * 0.5D + 9.0D;
            double dx = midX - camera.x;
            double dy = midY - camera.y;
            double dz = midZ - camera.z;
            if (dx * dx + dy * dy + dz * dz > maxDistanceSqr) {
                continue;
            }
            poseStack.pushPose();
            poseStack.translate(-camera.x, -camera.y, -camera.z);
            drawSpan(poseStack, buffers, column, mate, usedTypes);
            poseStack.popPose();
        }
        for (RenderType type : usedTypes) {
            buffers.endBatch(type);
        }
    }

    /**
     * Draws one column at the current pose origin (block bottom centre).
     *
     * @param yaw   direction the brackets point at, in degrees
     * @param right right-hand column: render the reverse parts
     */
    static void render(PoseStack poseStack, MultiBufferSource buffers,
                       String model, float yaw, boolean right,
                       float upperHeight, float lowerHeight,
                       boolean doubleMessenger, float rotPitch,
                       float red, float green, float blue, float alpha,
                       int light, boolean translucent, Set<RenderType> usedTypes) {
        poseStack.pushPose();
        poseStack.mulPose(Axis.YP.rotationDegrees(yaw));

        draw(poseStack, buffers, model, BASE, red, green, blue, alpha, light, translucent, usedTypes);

        // The clamps are authored at a fixed height in the model; shift each
        // set so its centre lands exactly on the configured rope height.
        float upperShift = upperHeight - ObjModelRenderer.groupCenterY(model, "hsoild");
        poseStack.pushPose();
        poseStack.translate(0.0D, upperShift, 0.0D);
        draw(poseStack, buffers, model, right ? UPPER_RIGHT : UPPER_LEFT,
                red, green, blue, alpha, light, translucent, usedTypes);
        poseStack.popPose();

        float lowerShift = lowerHeight - ObjModelRenderer.groupCenterY(model, "lsoild");
        poseStack.pushPose();
        poseStack.translate(0.0D, lowerShift, 0.0D);
        draw(poseStack, buffers, model, right ? LOWER_RIGHT : LOWER_LEFT,
                red, green, blue, alpha, light, translucent, usedTypes);
        poseStack.popPose();

        // Both top rotators lean towards the lowest point of the transverse
        // messenger, i.e. the shortest dropper at mid span.
        ObjModelRenderer.Bounds rot = ObjModelRenderer.groupBounds(model, "rot_main");
        Set<String> rotVariant = doubleMessenger ? ROT_DOUBLE : ROT_SINGLE;
        if (rotPitch != 0.0F && rot != null) {
            float pivotY = (rot.minY() + rot.maxY()) * 0.5F;
            poseStack.pushPose();
            poseStack.translate(0.0D, pivotY, rot.maxZ());
            poseStack.mulPose(Axis.XP.rotationDegrees(rotPitch));
            poseStack.translate(0.0D, -pivotY, -rot.maxZ());
            draw(poseStack, buffers, model, ROT_COMMON,
                    red, green, blue, alpha, light, translucent, usedTypes);
            draw(poseStack, buffers, model, rotVariant,
                    red, green, blue, alpha, light, translucent, usedTypes);
            poseStack.popPose();
        } else {
            draw(poseStack, buffers, model, ROT_COMMON,
                    red, green, blue, alpha, light, translucent, usedTypes);
            draw(poseStack, buffers, model, rotVariant,
                    red, green, blue, alpha, light, translucent, usedTypes);
        }
        poseStack.popPose();
    }

    private static void draw(PoseStack poseStack, MultiBufferSource buffers, String model,
                             Set<String> groups,
                             float red, float green, float blue, float alpha,
                             int light, boolean translucent, Set<RenderType> usedTypes) {
        RenderType type = ObjModelRenderer.renderWorld(poseStack, buffers, model, groups,
                red, green, blue, alpha, light, translucent);
        if (type != null) {
            usedTypes.add(type);
        }
    }

    private static FramePoleBlockEntity mateOf(Level level, FramePoleBlockEntity column) {
        BlockPos matePos = column.mate();
        if (matePos == null || !level.isLoaded(matePos)) {
            return null;
        }
        return level.getBlockEntity(matePos) instanceof FramePoleBlockEntity mate
                && !mate.isRemoved() ? mate : null;
    }

    /** Rope attachment point of one column in world space. */
    private static Vec3 attachment(FramePoleBlockEntity column, boolean upper) {
        String group = upper
                ? (column.right() ? "hsoild_reverse" : "hsoild_normal")
                : (column.right() ? "lsoild_reverse" : "lsoild_normal");
        ObjModelRenderer.Bounds bounds = ObjModelRenderer.groupBounds(modelOf(column), group);
        if (bounds == null) {
            return null;
        }
        return tip(column, upper ? column.upperHeight() : column.lowerHeight(), bounds.minZ());
    }

    /**
     * Centre of the rotator's trailing {@code line} marker, unpitched. The
     * drawn messenger starts exactly here, so it never floats beside the
     * insulator fitting.
     */
    private static Vec3 rotTipRaw(FramePoleBlockEntity column) {
        return rotTipRaw(column, 0);
    }

    private static Vec3 rotTipRaw(FramePoleBlockEntity column, int cable) {
        ObjModelRenderer.Bounds line = rotLineBounds(column, cable);
        if (line == null) {
            return null;
        }
        return tip(column, (line.minY() + line.maxY()) * 0.5D,
                (line.minZ() + line.maxZ()) * 0.5D,
                (line.minX() + line.maxX()) * 0.5D);
    }

    /** Same point after the rotator has been pitched towards mid span. */
    private static Vec3 rotTip(FramePoleBlockEntity column, FramePoleBlockEntity mate) {
        return rotTip(column, mate, 0);
    }

    private static Vec3 rotTip(FramePoleBlockEntity column, FramePoleBlockEntity mate, int cable) {
        return rotTip(column, mate, rotLineBounds(column, cable));
    }

    private static Vec3 rotTip(FramePoleBlockEntity column, FramePoleBlockEntity mate,
                               ObjModelRenderer.Bounds line) {
        if (line == null) {
            return null;
        }
        ObjModelRenderer.Bounds main = ObjModelRenderer.groupBounds(modelOf(column), "rot_main");
        if (main == null) {
            return rawTip(column, line);
        }
        double lx = (line.minX() + line.maxX()) * 0.5D;
        double ly = (line.minY() + line.maxY()) * 0.5D;
        double lz = (line.minZ() + line.maxZ()) * 0.5D;
        double pivotY = (main.minY() + main.maxY()) * 0.5D;
        double pivotZ = main.maxZ();
        double pitch = Math.toRadians(mate == null ? 0.0D : rotPitch(column, mate));
        double dy = ly - pivotY;
        double dz = lz - pivotZ;
        double ry = pivotY + dy * Math.cos(pitch) - dz * Math.sin(pitch);
        double rz = pivotZ + dy * Math.sin(pitch) + dz * Math.cos(pitch);
        return tip(column, ry, rz, lx);
    }

    /**
     * Messenger centreline for hanging nodes. Always the single-cable marker,
     * so a node does not move when the span switches to the double messenger;
     * falls back to the average of the two lines when the model has no
     * sin marker.
     */
    private static Vec3 rotSinTip(FramePoleBlockEntity column, FramePoleBlockEntity mate) {
        ObjModelRenderer.Bounds sin =
                ObjModelRenderer.groupBounds(modelOf(column), "rot_main_sin_line");
        if (sin != null) {
            return rotTip(column, mate, sin);
        }
        Vec3 first = rotTip(column, mate, 0);
        Vec3 second = rotTip(column, mate, 1);
        if (first == null) {
            return second;
        }
        return second == null ? first : first.add(second).scale(0.5D);
    }

    private static Vec3 rawTip(FramePoleBlockEntity column, ObjModelRenderer.Bounds line) {
        return tip(column, (line.minY() + line.maxY()) * 0.5D,
                (line.minZ() + line.maxZ()) * 0.5D,
                (line.minX() + line.maxX()) * 0.5D);
    }

    /**
     * One of the two messenger attachment markers. The right column is turned
     * 180°, so its local X flips: cable 0 pairs the left line1 with the right
     * line2, otherwise the two cables would cross.
     */
    private static ObjModelRenderer.Bounds rotLineBounds(FramePoleBlockEntity column, int cable) {
        String group;
        if (column.doubleMessenger()) {
            boolean useSecond = (cable == 0) == column.right();
            group = useSecond ? "rot_main_dob_line2" : "rot_main_dob_line1";
        } else {
            group = "rot_main_sin_line";
        }
        return ObjModelRenderer.groupBounds(modelOf(column), group);
    }

    /** Column-side pivot of the top rotator. */
    private static Vec3 rotPivot(FramePoleBlockEntity column) {
        ObjModelRenderer.Bounds bounds = ObjModelRenderer.groupBounds(modelOf(column), "rot_main");
        return bounds == null ? null
                : tip(column, (bounds.minY() + bounds.maxY()) * 0.5D, bounds.maxZ(), 0.0D);
    }

    private static Vec3 tip(FramePoleBlockEntity column, double height, double localZ) {
        return tip(column, height, localZ, 0.0D);
    }

    private static Vec3 tip(FramePoleBlockEntity column, double height,
                            double localZ, double localX) {
        double yaw = Math.toRadians(column.yaw());
        BlockPos pos = column.getBlockPos();
        return new Vec3(pos.getX() + 0.5D + localX * Math.cos(yaw) + localZ * Math.sin(yaw),
                pos.getY() + height,
                pos.getZ() + 0.5D - localX * Math.sin(yaw) + localZ * Math.cos(yaw));
    }

    /**
     * Sag of the transverse messenger. The parabola's lowest point is exactly
     * the configured shortest dropper above the upper rope, so the mid-span
     * dropper always measures that value.
     */
    /**
     * Point on a sagging messenger cable at parameter {@code t}. Kept in one
     * place so the drawn cable and the node clamps use identical positions.
     */
    static Vec3 messengerPoint(Vec3 from, Vec3 to, double sag, double t) {
        double clamped = Math.max(0.0D, Math.min(1.0D, t));
        return from.add(to.subtract(from).scale(clamped))
                .subtract(0.0D, 4.0D * sag * clamped * (1.0D - clamped), 0.0D);
    }

    /**
     * Parameter of the cable point closest to {@code world} in the horizontal
     * plane. Nodes project their contact point onto the cable instead of
     * reusing the table offset, which is measured between the columns and not
     * between the rotator tips.
     */
    static double messengerParameter(Vec3 from, Vec3 to, Vec3 world) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double length = dx * dx + dz * dz;
        if (length < 1.0E-6D) {
            return 0.0D;
        }
        double t = ((world.x - from.x) * dx + (world.z - from.z) * dz) / length;
        return Math.max(0.0D, Math.min(1.0D, t));
    }

    private static double messengerSag(Vec3 a, Vec3 b, Vec3 upperA, Vec3 upperB,
                                       double shortestDropper) {
        double lowest = (a.y + b.y) * 0.5D - Math.max(upperA.y, upperB.y);
        return Math.max(0.0D, lowest - shortestDropper);
    }

    /** Downward lean of one top rotator towards the lowest messenger point. */
    private static float rotPitch(FramePoleBlockEntity column, FramePoleBlockEntity mate) {
        Vec3 pivot = rotPivot(column);
        Vec3 a = rotTipRaw(column);
        Vec3 b = rotTipRaw(mate);
        Vec3 upperA = attachment(column, true);
        Vec3 upperB = attachment(mate, true);
        if (pivot == null || a == null || b == null || upperA == null || upperB == null) {
            return 0.0F;
        }
        Vec3 mid = a.add(b).scale(0.5D)
                .subtract(0.0D, messengerSag(a, b, upperA, upperB, column.shortestDropper()), 0.0D);
        double horizontal = Math.sqrt((mid.x - pivot.x) * (mid.x - pivot.x)
                + (mid.z - pivot.z) * (mid.z - pivot.z));
        if (horizontal < 1.0E-4D) {
            return 0.0F;
        }
        return (float) Math.toDegrees(Math.atan2(mid.y - pivot.y, horizontal));
    }

    /**
     * Upper and lower retaining ropes are straight; only the transverse
     * messenger sags, with vertical droppers down to the upper rope.
     */
    private static void drawSpan(PoseStack poseStack, MultiBufferSource buffers,
                                 FramePoleBlockEntity left, FramePoleBlockEntity right,
                                 Set<RenderType> usedTypes) {
        Vec3 upperL = attachment(left, true);
        Vec3 upperR = attachment(right, true);
        Vec3 lowerL = attachment(left, false);
        Vec3 lowerR = attachment(right, false);
        if (upperL == null || upperR == null || lowerL == null || lowerR == null) {
            return;
        }
        VertexConsumer consumer = buffers.getBuffer(RenderType.debugQuads());
        CatenaryRenderer.drawTube(poseStack, consumer, upperL, upperR, ROPE_RADIUS,
                ROPE_COLOR[0], ROPE_COLOR[1], ROPE_COLOR[2], 1.0F);
        CatenaryRenderer.drawTube(poseStack, consumer, lowerL, lowerR, ROPE_RADIUS,
                ROPE_COLOR[0], ROPE_COLOR[1], ROPE_COLOR[2], 1.0F);

        double shortest = Math.max(0.1D, left.shortestDropper());
        // Nodes always hang from the single-cable centreline, even when the
        // span itself is drawn with the double messenger.
        Vec3 nodeL = rotSinTip(left, right);
        Vec3 nodeR = rotSinTip(right, left);
        double nodeSag = nodeL != null && nodeR != null
                ? messengerSag(nodeL, nodeR, upperL, upperR, shortest) : 0.0D;
        // ≥6 tracks author a double messenger: two parallel cables, each
        // attached to opposite line markers so they never cross.
        int cables = left.doubleMessenger() ? 2 : 1;
        for (int cable = 0; cable < cables; cable++) {
            Vec3 rotL = rotTip(left, right, cable);
            Vec3 rotR = rotTip(right, left, cable);
            if (rotL == null || rotR == null) {
                continue;
            }
            double sag = messengerSag(rotL, rotR, upperL, upperR, shortest);
            Vec3 previous = rotL;
            for (int i = 1; i <= MESSENGER_SEGMENTS; i++) {
                double t = (double) i / MESSENGER_SEGMENTS;
                Vec3 point = messengerPoint(rotL, rotR, sag, t);
                CatenaryRenderer.drawTube(poseStack, consumer, previous, point, MESSENGER_RADIUS,
                        MESSENGER_COLOR[0], MESSENGER_COLOR[1], MESSENGER_COLOR[2], 1.0F);
                previous = point;
            }
        }
        if (nodeL != null && nodeR != null) {
            FrameNodeRenderer.render(poseStack, buffers, left, right, upperL, upperR, lowerL,
                    lowerR, nodeL, nodeR, nodeSag, usedTypes);
        }
        usedTypes.add(RenderType.debugQuads());
    }

    /** A column is at most one block wide and never above 18 blocks. */
    private static AABB columnBounds(BlockPos pos) {
        return new AABB(pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1.0D, pos.getY() + 18.0D, pos.getZ() + 1.0D);
    }

    private static void rescan(Level level, Vec3 camera, long gameTime) {
        cachedLevel = level;
        nextRescan = gameTime + RESCAN_INTERVAL;
        lastRescanPos = camera;
        int centerX = (int) Math.floor(camera.x) >> 4;
        int centerZ = (int) Math.floor(camera.z) >> 4;
        int radius = (VIEW_DISTANCE + 15) >> 4;
        List<FramePoleBlockEntity> found = new ArrayList<>();
        for (int chunkX = centerX - radius; chunkX <= centerX + radius; chunkX++) {
            for (int chunkZ = centerZ - radius; chunkZ <= centerZ + radius; chunkZ++) {
                ChunkAccess chunk = level.getChunkSource()
                        .getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
                if (!(chunk instanceof LevelChunk levelChunk)) {
                    continue;
                }
                for (BlockEntity blockEntity : levelChunk.getBlockEntities().values()) {
                    if (blockEntity instanceof FramePoleBlockEntity column) {
                        found.add(column);
                    }
                }
            }
        }
        cachedColumns = found;
    }
}
