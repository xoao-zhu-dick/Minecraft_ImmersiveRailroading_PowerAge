package com.xoao.electricage.catenary;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import cam72cam.immersiverailroading.tile.TileRail;
import cam72cam.immersiverailroading.tile.TileRailBase;
import cam72cam.immersiverailroading.track.BuilderBase;
import cam72cam.immersiverailroading.track.BuilderSwitch;
import cam72cam.immersiverailroading.track.BuilderTurn;
import cam72cam.immersiverailroading.track.VecYPR;
import cam72cam.immersiverailroading.util.RailInfo;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Shared catenary wire geometry.
 *
 * <p>This class is side-agnostic on purpose: the client renderer and the
 * server-side node lookup must produce exactly the same wire polyline, so both
 * call {@link #buildPaths(Level, BlockPos, float)}. Only the drawing code lives
 * on the client.</p>
 */
public final class WireGeometry {
    public static final double MAST_SPACING = 5.0D;
    /** Placement nodes are at most this far apart along the wire. */
    public static final double NODE_SPACING = 1.0D;
    public static final double CURVE_END_EXTENSION = 1.0D;
    public static final double EPSILON = 1.0E-6D;
    public static final Vec3 FORWARD = new Vec3(0.0D, 0.0D, 1.0D);
    public static final Vec3 WORLD_UP = new Vec3(0.0D, 1.0D, 0.0D);

    private static final double CURVE_SAMPLE_STEP = 5.0D;
    private static final double CURVE_DEVIATION = 0.1D;
    private static final double MIN_SEGMENT_LENGTH = 3.0D;
    private static final double SWITCH_SIDE_TRIM = 5.0D;

    private WireGeometry() {
    }

    /**
     * One catenary wire polyline.
     *
     * @param points    lifted wire vertices in world space (the catenary nodes)
     * @param straight  true when the wire is a single chord
     * @param length    wire length in blocks
     * @param rawStart  unlifted first track node
     * @param rawEnd    unlifted last track node
     * @param markerPos IR track segment marker the wire belongs to
     * @param synthetic true for the fallback wire used when IR geometry is unavailable
     */
    public record WirePath(List<Vec3> points, boolean straight, double length,
                           Vec3 rawStart, Vec3 rawEnd, BlockPos markerPos, boolean synthetic) {
    }

    /**
     * Subdivides one wire polyline so placement nodes are at most
     * {@link #NODE_SPACING} blocks apart.
     *
     * <p>Whole-segment vertices are far too coarse: a straight segment offers
     * only its two ends, and a curve is sampled every five blocks. Because the
     * extra samples stay on the drawn polyline, an arm attached to such a node
     * still touches the visible wire exactly.</p>
     */
    public static List<Vec3> nodeSamples(WirePath path) {
        List<Vec3> points = path.points();
        if (points.size() < 2) {
            return points;
        }
        List<Vec3> samples = new ArrayList<>(points.size() * 2);
        samples.add(points.get(0));
        for (int i = 1; i < points.size(); i++) {
            Vec3 from = points.get(i - 1);
            Vec3 to = points.get(i);
            double length = from.distanceTo(to);
            int steps = (int) Math.ceil(length / NODE_SPACING);
            if (steps <= 0) {
                continue;
            }
            Vec3 delta = to.subtract(from);
            for (int step = 1; step <= steps; step++) {
                samples.add(step == steps ? to : from.add(delta.scale(step / (double) steps)));
            }
        }
        return samples;
    }

    /** Builds every wire path for one marked IR track segment. */
    public static List<WirePath> buildPaths(Level level, BlockPos markerPos, float height) {
        List<WirePath> paths = new ArrayList<>();
        World world = World.get(level);
        TileRail rail = world != null ? resolveRail(world, markerPos) : null;
        RailInfo info = rail != null ? rail.info : null;
        if (world == null || info == null || info.placementInfo == null) {
            paths.add(fallbackPath(markerPos, info, height));
            return paths;
        }
        if (info.settings != null && info.settings.type != null && info.settings.type.isTable()) {
            return paths;
        }

        BuilderBase builder = info.getBuilder(world);
        Vec3i parent = rail.getParent();
        BlockPos parentBlock = parent != null
                ? new BlockPos(parent.internal().getX(), parent.internal().getY(), parent.internal().getZ())
                : markerPos;
        if (builder == null) {
            paths.add(fallbackPath(markerPos, info, height));
            return paths;
        }

        cam72cam.mod.math.Vec3d origin = info.placementInfo.placementPosition;

        if (builder instanceof BuilderSwitch switchBuilder) {
            List<VecYPR> throughData = switchBranchData(switchBuilder, "realStraightBuilder");
            List<Vec3> through = toWorldPath(markerPos, origin, throughData);
            if (through != null) {
                addPath(paths, buildPath(through, height, markerPos));
            }
            return paths;
        }

        boolean hadGeometry = false;
        List<Vec3> single = toWorldPath(markerPos, origin, builder.getRenderData());
        if (single != null) {
            hadGeometry = true;
            if (builder instanceof BuilderTurn && !parentBlock.equals(markerPos)) {
                single = trimEndNear(single, parentBlock, SWITCH_SIDE_TRIM);
            }
            addPath(paths, buildPath(single, height, markerPos));
        }
        if (!hadGeometry) {
            paths.add(fallbackPath(markerPos, info, height));
        }
        return paths;
    }

    private static void addPath(List<WirePath> paths, WirePath path) {
        if (path != null && path.length() + EPSILON >= MIN_SEGMENT_LENGTH) {
            paths.add(path);
        }
    }

    private static List<Vec3> trimEndNear(List<Vec3> track, BlockPos anchor, double meters) {
        if (track == null || track.size() < 3) {
            return track;
        }
        Vec3 center = new Vec3(anchor.getX() + 0.5D, anchor.getY(), anchor.getZ() + 0.5D);
        boolean trimStart = track.get(0).distanceToSqr(center)
                <= track.get(track.size() - 1).distanceToSqr(center);
        List<Vec3> result = new ArrayList<>(track);
        double removed = 0.0D;
        while (result.size() > 2) {
            int from = trimStart ? 0 : result.size() - 1;
            int to = trimStart ? 1 : result.size() - 2;
            double seg = result.get(from).distanceTo(result.get(to));
            if (removed + seg > meters + EPSILON) {
                break;
            }
            removed += seg;
            if (trimStart) {
                result.remove(0);
            } else {
                result.remove(result.size() - 1);
            }
        }
        return result;
    }

    private static WirePath buildPath(List<Vec3> track, float height, BlockPos markerPos) {
        if (track == null || track.size() < 2) {
            return null;
        }
        if (track.size() == 2 || isStraight(track)) {
            return buildChord(track, height, markerPos);
        }

        List<Vec3> samples = resample(track, CURVE_SAMPLE_STEP);
        if (samples.size() < 2) {
            return null;
        }
        List<Vec3> lifted = new ArrayList<>(samples.size());
        for (int i = 0; i < samples.size(); i++) {
            Vec3 tangent = sampleTangent(samples, i);
            lifted.add(samples.get(i).add(upNormal(tangent).scale(height)));
        }
        double length = polylineLength(lifted);
        if (length < 0.01D) {
            return null;
        }
        return new WirePath(List.copyOf(lifted), false, length,
                track.get(0), track.get(track.size() - 1), markerPos, false);
    }

    private static WirePath buildChord(List<Vec3> track, float height, BlockPos markerPos) {
        if (track == null || track.size() < 2) {
            return null;
        }
        Vec3 start = track.get(0);
        Vec3 end = track.get(track.size() - 1);
        if (start.distanceToSqr(end) < 0.01D) {
            return null;
        }
        Vec3 startTangent = normalizeOr(track.get(1).subtract(start), FORWARD);
        Vec3 endTangent = normalizeOr(end.subtract(track.get(track.size() - 2)), startTangent);
        Vec3 liftedStart = start.add(upNormal(startTangent).scale(height));
        Vec3 liftedEnd = end.add(upNormal(endTangent).scale(height));
        return new WirePath(List.of(liftedStart, liftedEnd), true,
                liftedStart.distanceTo(liftedEnd), start, end, markerPos, false);
    }

    private static double polylineLength(List<Vec3> points) {
        double length = 0.0D;
        for (int i = 1; i < points.size(); i++) {
            length += points.get(i).distanceTo(points.get(i - 1));
        }
        return length;
    }

    private static boolean isStraight(List<Vec3> track) {
        Vec3 start = track.get(0);
        Vec3 end = track.get(track.size() - 1);
        Vec3 delta = end.subtract(start);
        double length = delta.length();
        if (length < EPSILON) {
            return true;
        }
        Vec3 direction = delta.scale(1.0D / length);
        for (int i = 1; i < track.size() - 1; i++) {
            Vec3 point = track.get(i);
            double along = point.subtract(start).dot(direction);
            Vec3 projected = start.add(direction.scale(along));
            if (point.distanceToSqr(projected) > CURVE_DEVIATION * CURVE_DEVIATION) {
                return false;
            }
        }
        return true;
    }

    private static List<Vec3> resample(List<Vec3> track, double step) {
        List<Vec3> result = new ArrayList<>();
        result.add(track.get(0));
        double travelled = 0.0D;
        double nextAt = step;
        for (int i = 1; i < track.size(); i++) {
            Vec3 from = track.get(i - 1);
            Vec3 to = track.get(i);
            double segmentLength = from.distanceTo(to);
            if (segmentLength < EPSILON) {
                continue;
            }
            while (travelled + segmentLength >= nextAt) {
                double t = (nextAt - travelled) / segmentLength;
                result.add(from.add(to.subtract(from).scale(t)));
                nextAt += step;
            }
            travelled += segmentLength;
        }
        Vec3 last = track.get(track.size() - 1);
        if (result.get(result.size() - 1).distanceToSqr(last) > 1.0E-4D) {
            result.add(last);
        }
        return result;
    }

    private static Vec3 sampleTangent(List<Vec3> samples, int index) {
        if (index <= 0) {
            return normalizeOr(samples.get(1).subtract(samples.get(0)), FORWARD);
        }
        if (index >= samples.size() - 1) {
            return normalizeOr(samples.get(index).subtract(samples.get(index - 1)), FORWARD);
        }
        return normalizeOr(samples.get(index + 1).subtract(samples.get(index - 1)), FORWARD);
    }

    private static List<Vec3> toWorldPath(BlockPos tilePos, cam72cam.mod.math.Vec3d origin,
                                          List<VecYPR> data) {
        if (data == null || data.size() < 2) {
            return null;
        }
        List<Vec3> track = new ArrayList<>(data.size());
        for (VecYPR node : data) {
            track.add(toWorld(tilePos, origin, node));
        }
        return track;
    }

    private static List<VecYPR> switchBranchData(BuilderSwitch builder, String fieldName) {
        try {
            Field field = BuilderSwitch.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            Object value = field.get(builder);
            if (value instanceof BuilderBase base) {
                return base.getRenderData();
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Fall back to the concatenated render data.
        }
        return null;
    }

    /** Up normal: world up with the tangent component removed, so slopes lift correctly. */
    public static Vec3 upNormal(Vec3 tangent) {
        Vec3 projected = WORLD_UP.subtract(tangent.scale(WORLD_UP.dot(tangent)));
        if (projected.lengthSqr() < EPSILON) {
            return WORLD_UP;
        }
        return projected.normalize();
    }

    public static Vec3 normalizeOr(Vec3 value, Vec3 fallback) {
        if (value.lengthSqr() < EPSILON) {
            return fallback;
        }
        return value.normalize();
    }

    private static Vec3 toWorld(BlockPos tilePos, cam72cam.mod.math.Vec3d origin, VecYPR node) {
        return new Vec3(
                tilePos.getX() + origin.x + node.x,
                tilePos.getY() + origin.y + node.y,
                tilePos.getZ() + origin.z + node.z);
    }

    /** Parent rail position of a marked switch part, or the position itself. */
    public static BlockPos canonicalPos(World world, BlockPos pos) {
        if (world == null) {
            return pos;
        }
        Vec3i probe = new Vec3i(pos);
        TileRailBase tile = world.getBlockEntity(probe, TileRailBase.class);
        if (tile == null) {
            return pos;
        }
        Vec3i parent = tile.getParent();
        return parent != null ? parent.internal() : probe.internal();
    }

    public static TileRail resolveRail(World world, BlockPos pos) {
        TileRailBase base = world.getBlockEntity(new Vec3i(pos), TileRailBase.class);
        if (base == null) {
            return null;
        }
        if (base instanceof TileRail rail) {
            return rail;
        }
        return base.getParentTile();
    }

    private static WirePath fallbackPath(BlockPos markerPos, RailInfo info, float height) {
        double localX = info != null && info.placementInfo != null ? info.placementInfo.placementPosition.x : 0.5D;
        double localY = info != null && info.placementInfo != null ? info.placementInfo.placementPosition.y : 0.0D;
        double localZ = info != null && info.placementInfo != null ? info.placementInfo.placementPosition.z : 0.5D;
        double yaw = info != null && info.placementInfo != null ? Math.toRadians(info.placementInfo.yaw) : 0.0D;

        Vec3 center = new Vec3(markerPos.getX() + localX, markerPos.getY() + localY, markerPos.getZ() + localZ);
        Vec3 direction = new Vec3(Math.sin(yaw), 0.0D, Math.cos(yaw));
        Vec3 start = center.subtract(direction.scale(2.0D));
        Vec3 end = center.add(direction.scale(2.0D));
        Vec3 liftedStart = start.add(upNormal(direction).scale(height));
        Vec3 liftedEnd = end.add(upNormal(direction).scale(height));
        return new WirePath(List.of(liftedStart, liftedEnd), true,
                liftedStart.distanceTo(liftedEnd), start, end, markerPos, true);
    }
}
