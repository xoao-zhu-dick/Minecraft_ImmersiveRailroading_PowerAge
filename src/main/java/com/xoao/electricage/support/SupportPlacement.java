package com.xoao.electricage.support;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.xoao.electricage.catenary.CatenaryRegistry;
import com.xoao.electricage.catenary.WireGeometry;
import com.xoao.electricage.registry.ModBlocks;
import com.xoao.electricage.track.TrackType;

import cam72cam.immersiverailroading.library.Gauge;
import cam72cam.immersiverailroading.tile.TileRail;
import cam72cam.immersiverailroading.tile.TileRailBase;
import cam72cam.immersiverailroading.track.BuilderBase;
import cam72cam.immersiverailroading.track.IIterableTrack;
import cam72cam.immersiverailroading.track.VecYPR;
import cam72cam.immersiverailroading.util.RailInfo;
import com.xoao.electricage.track.TrackMarker;
import com.xoao.electricage.track.TrackMarkerManager;
import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Server-authoritative placement of one support pole bound to one wire node.
 *
 * <p>Validation order follows the design: track neighbourhood, node range and
 * binding, then space collision.</p>
 */
public final class SupportPlacement {
    public enum Result {
        SUCCESS,
        NO_SELECTION,
        NO_TRACK,
        NO_NODE,
        NODE_TOO_FAR,
        NODE_BOUND,
        OCCUPIED
    }

    /** Only the track block itself is illegal. */
    private static final int TRACK_CLEAR_RING = 0;
    /** Legal pole spots start at the first block beside the track. */
    private static final int TRACK_NEXT_RING = 1;
    private static final int TRACK_SCAN_Y = 1;
    /** Rail search ring used when the pointer direction has to pick a side. */
    private static final int SIDE_SCAN_RING = 4;
    /** Wider ring used to look for the second track across the gap. */
    private static final int FAR_SCAN_RING = 7;
    /** Furthest block distance accepted for the second (far side) track. */
    private static final double FAR_MAX_DISTANCE = 8.0D;
    /** Above this dot product two tracks count as the same side of the column. */
    private static final double OPPOSITE_DOT = 0.25D;

    private SupportPlacement() {
    }

    public static Result place(ServerPlayer player, BlockPos anchor, Vec3 node, SupportType pole,
                               List<SupportType> rods, SupportType circuit, boolean doubleSide,
                               float height) {
        return place(player, anchor, node, pole, rods, circuit, doubleSide, height, "", false);
    }

    public static Result place(ServerPlayer player, BlockPos anchor, Vec3 node, SupportType pole,
                               List<SupportType> rods, SupportType circuit, boolean doubleSide,
                               float height, String anchorId, boolean anchorMirror) {
        return place(player, anchor, node, pole, rods, circuit, doubleSide, height,
                anchorId, anchorMirror, "");
    }

    public static Result place(ServerPlayer player, BlockPos anchor, Vec3 node, SupportType pole,
                               List<SupportType> rods, SupportType circuit, boolean doubleSide,
                               float height, String anchorId, boolean anchorMirror, String switchId) {
        if (pole == null) {
            return Result.NO_SELECTION;
        }
        ServerLevel level = player.serverLevel();
        if (!isBesideTrack(level, anchor)) {
            return Result.NO_TRACK;
        }
        // A wire node is no longer required: the arm simply faces the nearest
        // track until the player wires the node by hand. A single arm follows
        // the pointer, so a column between two tracks binds the aimed one.
        Vec3 facing = player.getLookAngle();
        Aim aim = node == null ? aim(level, anchor, height, facing) : new Aim(node, null);
        if (aim == null) {
            return Result.NO_NODE;
        }
        node = aim.point();
        // Gauge and height are taken from the track itself, never typed in.
        float gaugeScale = 1.0F;
        if (aim.railPos() != null) {
            gaugeScale = gaugeScaleAt(level, aim.railPos());
            syncMarker(level, aim.railPos(), height);
        }
        // A double-sided pole gets a second arm on the far side of the column.
        Aim opposite = doubleSide ? secondSide(level, anchor, height, aim) : null;
        float gaugeScaleB = 1.0F;
        if (opposite != null && opposite.railPos() != null) {
            gaugeScaleB = gaugeScaleAt(level, opposite.railPos());
            syncMarker(level, opposite.railPos(), height);
        }
        BlockState current = level.getBlockState(anchor);
        if (!current.canBeReplaced() || level.getBlockEntity(anchor) != null) {
            return Result.OCCUPIED;
        }

        if (!level.setBlockAndUpdate(anchor, ModBlocks.SUPPORT_POLE.get().defaultBlockState())) {
            return Result.OCCUPIED;
        }
        BlockEntity blockEntity = level.getBlockEntity(anchor);
        if (!(blockEntity instanceof SupportPoleBlockEntity poleEntity)) {
            level.removeBlock(anchor, false);
            return Result.OCCUPIED;
        }
        List<String> rodIds = rods.stream().map(SupportType::id).toList();
        String circuitId = circuit == null ? "" : circuit.id();
        poleEntity.configure(pole.id(), rodIds, circuitId, doubleSide, node,
                opposite == null ? Vec3.ZERO : opposite.point(),
                gaugeScale, gaugeScaleB, aim.railPos(),
                opposite == null ? null : opposite.railPos(),
                anchorId, anchorMirror, switchId);
        SupportPoleSavedData saved = SupportPoleSavedData.get(level);
        saved.bind(node, anchor);
        // A mirrored second side has no rail of its own; binding it would create
        // a phantom wire node, so only real tracks are registered.
        if (opposite != null && opposite.railPos() != null) {
            saved.bind(opposite.point(), anchor);
        }
        return Result.SUCCESS;
    }

    /**
     * Places a line-end column away from the track. The player first right
     * clicks a rail to pick the facing direction, then right clicks any free
     * block within 50 blocks; the column's wire node sits above that rail so
     * its anchor can be strung back toward the track.
     */
    public static Result placeRemote(ServerPlayer player, BlockPos anchor, BlockPos railPos,
                                     SupportType pole, float height) {
        if (pole == null) {
            return Result.NO_SELECTION;
        }
        if (railPos == null) {
            return Result.NO_NODE;
        }
        ServerLevel level = player.serverLevel();
        if (anchor.distSqr(railPos) > 50.0D * 50.0D) {
            return Result.NODE_TOO_FAR;
        }
        BlockState current = level.getBlockState(anchor);
        if (!current.canBeReplaced() || level.getBlockEntity(anchor) != null) {
            return Result.OCCUPIED;
        }
        float gaugeScale = gaugeScaleAt(level, railPos);
        Vec3 node = new Vec3(railPos.getX() + 0.5D, railPos.getY() + height, railPos.getZ() + 0.5D);
        if (!level.setBlockAndUpdate(anchor, ModBlocks.SUPPORT_POLE.get().defaultBlockState())) {
            return Result.OCCUPIED;
        }
        BlockEntity blockEntity = level.getBlockEntity(anchor);
        if (!(blockEntity instanceof SupportPoleBlockEntity poleEntity)) {
            level.removeBlock(anchor, false);
            return Result.OCCUPIED;
        }
        poleEntity.configure(pole.id(), List.of(), "", false, node, Vec3.ZERO,
                gaugeScale, 1.0F, railPos, null, defaultAnchorId(), false, "");
        poleEntity.setRemote(true);
        SupportPoleSavedData.get(level).bind(node, anchor);
        return Result.SUCCESS;
    }

    /** Default anchor (pulley) used by a line-end column instead of a rod. */
    public static String defaultAnchorId() {
        List<SupportType> anchors = SupportRegistry.all(SupportCategory.ANCHOR);
        for (SupportType anchor : anchors) {
            if (anchor.defaultSelected()) {
                return anchor.id();
            }
        }
        return anchors.isEmpty() ? "" : anchors.get(0).id();
    }

    /**
     * Fallback aim point above the nearest rail, so a pole can be placed before
     * any wire exists. Every branch is measured against IR's own track centre
     * line, so a pole beside the straight track never turns toward the
     * diverging siding even where the two run within a block of each other.
     * The pose is merely an aiming target; the contact wire itself is drawn by
     * hand between poles.
     */
    public static Vec3 autoAim(Level level, BlockPos anchor, float height) {
        Aim aim = aim(level, anchor, height);
        return aim == null ? null : aim.point();
    }

    /** Aim point plus the rail piece it was derived from (null for the block fallback). */
    public record Aim(Vec3 point, BlockPos railPos) {
    }

    /** One candidate rail tile together with the track curve it belongs to. */
    private record Branch(TileRail rail, RailInfo info, IIterableTrack iterable, double distance) {
    }

    public static Aim aim(Level level, BlockPos anchor, float height) {
        return aim(level, anchor, height, null);
    }

    /**
     * Nearest track on the pointer side. With {@code facing} the arm follows
     * the horizontal direction the player is looking, so a pole standing
     * between two tracks binds the one being pointed at; without it the nearest
     * track wins.
     */
    public static Aim aim(Level level, BlockPos anchor, float height, Vec3 facing) {
        return pickAim(level, anchor, height, horizontal(facing));
    }

    /**
     * The nearest different track on the far side of the first arm, used by the
     * second arm of a double-sided pole. The pointer is deliberately ignored:
     * a column between two parallel tracks may be placed while looking along
     * them, and the two arms must still reach both tracks. Returns {@code null}
     * when the only track is the one already served.
     */
    public static Aim aimOpposite(Level level, BlockPos anchor, float height, Aim front) {
        if (front == null) {
            return null;
        }
        World world = World.get(level);
        if (world == null) {
            return null;
        }
        Vec3 anchorCenter = Vec3.atCenterOf(anchor);
        Vec3 frontOffset = horizontal(front.point().subtract(anchorCenter));
        // One candidate per track segment: the closest tile. Without this the
        // same long track would be compared dozens of times every frame.
        Map<BlockPos, Branch> nearestByMarker = new HashMap<>();
        Map<BlockPos, Double> blockByMarker = new HashMap<>();
        for (int dx = -FAR_SCAN_RING; dx <= FAR_SCAN_RING; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -FAR_SCAN_RING; dz <= FAR_SCAN_RING; dz++) {
                    int x = anchor.getX() + dx;
                    int y = anchor.getY() + dy;
                    int z = anchor.getZ() + dz;
                    double bx = x + 0.5D - anchorCenter.x;
                    double bz = z + 0.5D - anchorCenter.z;
                    double blockDistance = bx * bx + bz * bz;
                    if (blockDistance > FAR_MAX_DISTANCE * FAR_MAX_DISTANCE) {
                        continue;
                    }
                    TileRailBase tile = world.getBlockEntity(new Vec3i(x, y, z), TileRailBase.class);
                    // Resolve gags to their segment head, same as pickAim: the
                    // far track's head can sit outside this ring too, and
                    // without resolution the second arm would fall back to a
                    // mirror instead of binding the real opposite rail.
                    TileRail rail = resolveHead(world, tile);
                    if (rail == null) {
                        continue;
                    }
                    BuilderBase builder = rail.info.getBuilder(world);
                    if (!(builder instanceof IIterableTrack iterable)) {
                        continue;
                    }
                    BlockPos marker = markerOf(rail);
                    if (front.railPos() != null && front.railPos().equals(marker)) {
                        continue;
                    }
                    Double previous = blockByMarker.get(marker);
                    if (previous != null && previous <= blockDistance) {
                        continue;
                    }
                    double distance;
                    try {
                        distance = iterable.offsetFromTrack(rail.info, rail.getPos(),
                                new Vec3d(anchorCenter.x, anchorCenter.y, anchorCenter.z));
                    } catch (RuntimeException ignored) {
                        // An unusual curve must not abort the whole placement.
                        continue;
                    }
                    blockByMarker.put(marker, blockDistance);
                    nearestByMarker.put(marker, new Branch(rail, rail.info, iterable, distance));
                }
            }
        }
        Branch best = null;
        double bestDot = Double.MAX_VALUE;
        double bestBlock = Double.MAX_VALUE;
        for (Map.Entry<BlockPos, Branch> entry : nearestByMarker.entrySet()) {
            Branch candidate = entry.getValue();
            // Use the candidate's real aim direction, not its block centre: a
            // head tile offset along the rail made the side filter and the
            // nearest-track pick agree on the wrong rail and left the two arms
            // at an angle instead of 180 degrees apart.
            Vec3 offset = horizontal(toAim(candidate, anchorCenter, height).point()
                    .subtract(anchorCenter));
            if (frontOffset != null && offset != null) {
                double dot = frontOffset.dot(offset);
                // Reject tracks on the same side: both arms would point the
                // same way instead of bracing opposite sides of the column.
                if (dot > OPPOSITE_DOT) {
                    continue;
                }
                double block = blockByMarker.get(entry.getKey());
                // Prefer the track that points most directly opposite the front
                // arm (smallest dot, ideally -1); distance only breaks ties
                // between candidates that are equally opposite.
                if (best == null || dot < bestDot - 0.05D
                        || (Math.abs(dot - bestDot) <= 0.05D && block < bestBlock)) {
                    best = candidate;
                    bestDot = dot;
                    bestBlock = block;
                }
            }
        }
        return best == null ? null : toAim(best, anchorCenter, height);
    }

    /**
     * Second side of a double-sided pole. The nearest different track on the far
     * side is used when it exists; otherwise the pointer-side node is mirrored
     * across the column, so both sides always carry an arm. A column may stand
     * between an electrified and a plain track, where only one rail can be bound.
     */
    public static Aim secondSide(Level level, BlockPos anchor, float height, Aim front) {
        if (front == null) {
            return null;
        }
        Aim opposite = aimOpposite(level, anchor, height, front);
        if (opposite != null) {
            return opposite;
        }
        Vec3 center = Vec3.atCenterOf(anchor);
        Vec3 point = front.point();
        return new Aim(new Vec3(2.0D * center.x - point.x, point.y,
                2.0D * center.z - point.z), null);
    }

    /** Look direction projected on the ground plane, or null when looking straight up/down. */
    public static Vec3 horizontal(Vec3 facing) {
        if (facing == null) {
            return null;
        }
        double length = Math.sqrt(facing.x * facing.x + facing.z * facing.z);
        if (length < 1.0E-4D) {
            return null;
        }
        return new Vec3(facing.x / length, 0.0D, facing.z / length);
    }

    private static Aim pickAim(Level level, BlockPos anchor, float height, Vec3 face) {
        World world = World.get(level);
        if (world == null) {
            return null;
        }
        Vec3 anchorCenter = Vec3.atCenterOf(anchor);
        Vec3d anchorVec = new Vec3d(anchorCenter.x, anchorCenter.y, anchorCenter.z);
        // Pick the branch with IR's own point-to-curve distance instead of block
        // centres. Near a switch throat the siding is less than half a block
        // from the straight rail, so block-centre distance quantises onto the
        // straight track; offsetFromTrack measures the real centre line and
        // keeps the arm on the siding. BuilderSwitch reports the straight
        // curve, each turn tile reports its own curve, so comparing every tile
        // separates the branches exactly the way SwitchUtil does.
        Branch best = null;
        Branch bestFront = null;
        // Only a track reasonably aligned with the pointer (cos > 0.2, about
        // 11 degrees) overrides the nearest one.
        double bestFrontDot = 0.2D;
        // Best rail-ish block even when it is a gag (TileRailGag has no info).
        // Gags sit right beside switches; without this fallback the preview was
        // green there but placement returned NO_NODE and reopened the menu.
        TileRailBase fallbackTile = null;
        BlockPos fallbackBlock = null;
        double fallbackDistance = Double.MAX_VALUE;
        // One candidate per segment head: many gags in the ring resolve to the
        // same head, so dedupe on the marker to avoid comparing one track
        // dozens of times.
        Set<BlockPos> seenMarkers = new HashSet<>();
        int scan = face == null ? 2 : SIDE_SCAN_RING;
        for (int dx = -scan; dx <= scan; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -scan; dz <= scan; dz++) {
                    int x = anchor.getX() + dx;
                    int y = anchor.getY() + dy;
                    int z = anchor.getZ() + dz;
                    TileRailBase tile = world.getBlockEntity(new Vec3i(x, y, z), TileRailBase.class);
                    if (tile == null) {
                        continue;
                    }
                    double blockDistance = (x + 0.5D - anchorCenter.x) * (x + 0.5D - anchorCenter.x)
                            + (z + 0.5D - anchorCenter.z) * (z + 0.5D - anchorCenter.z)
                            + 0.25D * dy * dy;
                    if (blockDistance < fallbackDistance) {
                        fallbackDistance = blockDistance;
                        fallbackTile = tile;
                        fallbackBlock = new BlockPos(x, y, z);
                    }
                    TileRail rail = resolveHead(world, tile);
                    if (rail == null) {
                        continue;
                    }
                    BlockPos marker = markerOf(rail);
                    if (!seenMarkers.add(marker)) {
                        continue;
                    }
                    BuilderBase builder = rail.info.getBuilder(world);
                    if (!(builder instanceof IIterableTrack iterable)) {
                        continue;
                    }
                    double distance = iterable.offsetFromTrack(rail.info, rail.getPos(), anchorVec);
                    Branch candidate = new Branch(rail, rail.info, iterable, distance);
                    if (face == null) {
                        if (best == null || distance < best.distance()) {
                            best = candidate;
                        }
                        continue;
                    }
                    if (best == null || distance < best.distance()) {
                        best = candidate;
                    }
                    // Follow the pointed direction using the true closest point on
                    // the candidate track, not its segment-head block. The head
                    // tile can sit several blocks further along the rail, so a
                    // head-based dot mixed in the along-track offset and, where
                    // the head was far enough down the line, never cleared the
                    // alignment threshold -- locking a pole between two parallel
                    // tracks onto one side no matter where the player pointed.
                    // The closest-track point offsets straight sideways from the
                    // column, so the side is picked cleanly from the pointer and
                    // the dot is simply the cosine of the angle to it. This is
                    // the same metric aimOpposite uses, so both arms agree.
                    Aim candAim = toAim(candidate, anchorCenter, height);
                    Vec3 aimDir = horizontal(candAim.point().subtract(anchorCenter));
                    double dot = aimDir != null ? face.dot(aimDir) : 0.0D;
                    if (dot > bestFrontDot) {
                        bestFront = candidate;
                        bestFrontDot = dot;
                    }
                }
            }
        }
        if (bestFront != null) {
            best = bestFront;
        }
        if (best == null) {
            if (fallbackTile == null) {
                return null;
            }
            Vec3 center = new Vec3(fallbackBlock.getX() + 0.5D, fallbackBlock.getY(),
                    fallbackBlock.getZ() + 0.5D);
            Vec3i parent = fallbackTile.getParent();
            Vec3i fallbackPos = new Vec3i(fallbackBlock.getX(), fallbackBlock.getY(),
                    fallbackBlock.getZ());
            BlockPos railPos = (parent != null ? parent : fallbackPos).internal();
            return new Aim(center.add(0.0D, height, 0.0D), railPos);
        }
        return toAim(best, anchorCenter, height);
    }

    /**
     * Resolves any rail tile -- the segment head or a filler gag -- back to the
     * segment head that carries the placement info and track curve.
     *
     * <p>Long straight tracks spread their head tile far from where a pole is
     * placed, so the scan ring around the anchor mostly contains gags
     * ({@code TileRailGag}), which have no {@code info}. Filtering them out left
     * {@code pickAim} with zero candidates; placement then fell back to the
     * nearest block and the arm ignored the pointer, locking a pole between two
     * parallel tracks onto one side. Resolving gags to their head makes every
     * nearby rail block contribute the real track curve, so the side can be
     * picked from the pointer. Returns {@code null} when the head cannot be
     * reached (chunk not loaded or a non-IR tile masquerading as a rail base).
     */
    private static TileRail resolveHead(World world, TileRailBase tile) {
        if (tile == null) {
            return null;
        }
        if (tile instanceof TileRail rail && rail.info != null && rail.info.placementInfo != null) {
            return rail;
        }
        Vec3i parent = tile.getParent();
        if (parent == null) {
            return null;
        }
        TileRailBase head = world.getBlockEntity(parent, TileRailBase.class);
        if (head instanceof TileRail rail && rail.info != null && rail.info.placementInfo != null) {
            return rail;
        }
        return null;
    }

    /** Turns one resolved branch into a wire target at the requested height. */
    private static Aim toAim(Branch branch, Vec3 anchorCenter, float height) {
        Vec3i pos = branch.rail().getPos();
        Vec3 center = new Vec3(pos.x + 0.5D, pos.y, pos.z + 0.5D);
        Vec3 target = slideAlongTrack(branch, anchorCenter, center);
        return new Aim(target.add(0.0D, height, 0.0D), markerOf(branch.rail()));
    }

    /** Segment key of a rail tile: its parent when present, the tile itself otherwise. */
    private static BlockPos markerOf(TileRail rail) {
        Vec3i pos = rail.getPos();
        Vec3i parent = rail.getParent();
        return (parent != null ? parent : pos).internal();
    }

    /**
     * Slides the aim point along the chosen track, so a pole beside a dead-end
     * siding aims at the rail instead of past its end. Only the curve's
     * direction is used, which is independent of the tile's local frame.
     */
    private static Vec3 slideAlongTrack(Branch branch, Vec3 anchorCenter, Vec3 center) {
        List<VecYPR> path = pathOf(branch);
        if (path == null || path.size() < 2) {
            return center;
        }
        try {
            Vec3i pos = branch.rail().getPos();
            Vec3d placement = branch.info().placementInfo.placementPosition;
            double localX = anchorCenter.x - placement.x - pos.x;
            double localZ = anchorCenter.z - placement.z - pos.z;
            int bestIndex = 0;
            double bestDistance = Double.MAX_VALUE;
            for (int i = 0; i < path.size(); i++) {
                VecYPR sample = path.get(i);
                double ddx = sample.x - localX;
                double ddz = sample.z - localZ;
                double distance = ddx * ddx + ddz * ddz;
                if (distance < bestDistance) {
                    bestDistance = distance;
                    bestIndex = i;
                }
            }
            // Aim at the true closest point on the track centre line. The aim
            // used to be anchored to the segment-head block centre and then
            // clamped to half a block of slide, but the head tile of a long
            // straight track can sit several blocks away from the pole along
            // the rail. Both arms of a double-sided pole then got pulled the
            // same way along the track and formed a ~90-110 degree V instead of
            // pointing straight apart (180 degrees). The closest path sample is
            // bounded by the track ends, so a pole beside a dead-end still aims
            // at the rail rather than past it. World frame matches
            // WireGeometry.toWorld: tile pos + placement origin + local node.
            VecYPR target = path.get(bestIndex);
            return new Vec3(pos.x + placement.x + target.x,
                    pos.y + placement.y + target.y,
                    pos.z + placement.z + target.z);
        } catch (RuntimeException ignored) {
            // A malformed curve should never block placement; fall back to the
            // plain rail block centre.
            return center;
        }
    }

    private static List<VecYPR> pathOf(Branch branch) {
        try {
            double spacing = Math.max(0.02D, branch.info().settings.gauge.scale() / 8.0D);
            return branch.iterable().getPath(spacing);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** Assembly scale of the rail piece, relative to standard gauge. */
    public static float gaugeScaleAt(Level level, BlockPos railPos) {
        Gauge gauge = gaugeAt(level, railPos);
        return gauge == null ? 1.0F : (float) gauge.scale();
    }

    /** Gauge type of the rail piece, used for the electrified track marker. */
    public static TrackType trackTypeAt(Level level, BlockPos railPos) {
        return TrackType.fromGauge(gaugeAt(level, railPos));
    }

    private static Gauge gaugeAt(Level level, BlockPos railPos) {
        if (railPos == null) {
            return null;
        }
        World world = World.get(level);
        if (world == null) {
            return null;
        }
        TileRail rail = WireGeometry.resolveRail(world, railPos);
        if (rail == null || rail.info == null || rail.info.settings == null) {
            return null;
        }
        return rail.info.settings.gauge;
    }

    /**
     * Writes the detected gauge and the pole height into the electrified
     * segment it stands next to. The catenary style already on the segment is
     * kept; untouched track falls back to the default soft catenary.
     */
    private static void syncMarker(ServerLevel level, BlockPos railPos, float height) {
        TrackMarker existing = TrackMarkerManager.getMarker(level, railPos);
        String catenaryId = existing != null ? existing.catenaryId() : "";
        if (catenaryId.isEmpty()) {
            catenaryId = CatenaryRegistry.defaultId();
        }
        TrackType trackType = trackTypeAt(level, railPos);
        if (!new TrackMarker(trackType, catenaryId, height).equals(existing)) {
            TrackMarkerManager.applyMarker(level, railPos, trackType, catenaryId, height);
        }
    }

    /**
     * True when the anchor is exactly one block away from a rail block.
     *
     * <p>The rail block itself is illegal, while the block directly beside it is
     * a legal pole spot. Distance is measured in the horizontal plane (square
     * ring); a vertical step of one block is tolerated so the pole can also
     * stand on an adjacent platform level.</p>
     */
    public static boolean isBesideTrack(Level level, BlockPos anchor) {
        World world = World.get(level);
        if (world == null) {
            return false;
        }
        boolean adjacent = false;
        for (int dx = -TRACK_NEXT_RING; dx <= TRACK_NEXT_RING; dx++) {
            for (int dy = -TRACK_SCAN_Y; dy <= TRACK_SCAN_Y; dy++) {
                for (int dz = -TRACK_NEXT_RING; dz <= TRACK_NEXT_RING; dz++) {
                    int ring = Math.max(Math.abs(dx), Math.abs(dz));
                    if (ring > TRACK_NEXT_RING) {
                        continue;
                    }
                    Vec3i probe = new Vec3i(anchor.getX() + dx, anchor.getY() + dy, anchor.getZ() + dz);
                    if (world.getBlockEntity(probe, TileRailBase.class) == null) {
                        continue;
                    }
                    if (ring <= TRACK_CLEAR_RING) {
                        return false;
                    }
                    adjacent = true;
                }
            }
        }
        return adjacent;
    }

    /**
     * Space check usable on both sides for the live preview: track adjacency,
     * replaceable target block and no block entity in the way.
     */
    public static boolean spaceFree(Level level, BlockPos anchor) {
        return isBesideTrack(level, anchor)
                && level.getBlockState(anchor).canBeReplaced()
                && level.getBlockEntity(anchor) == null;
    }

    /**
     * Complete placement preconditions, shared by the live preview and the
     * click handler. The preview may only turn green when {@link #place} will
     * actually succeed; otherwise a green spot fell through to the
     * configuration screen instead of placing.
     */
    public static boolean canPlace(Level level, BlockPos anchor, float height) {
        return spaceFree(level, anchor) && aim(level, anchor, height) != null;
    }
}
