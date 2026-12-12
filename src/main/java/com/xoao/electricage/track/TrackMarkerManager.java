package com.xoao.electricage.track;

import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.support.SupportPoleBlockEntity;

import cam72cam.immersiverailroading.entity.EntityMoveableRollingStock;
import cam72cam.immersiverailroading.entity.EntityRollingStock;
import cam72cam.immersiverailroading.physics.TickPos;
import cam72cam.immersiverailroading.tile.TileRailBase;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import cam72cam.mod.math.Vec3d;
import cam72cam.mod.math.Vec3i;
import cam72cam.mod.world.World;

/**
 * Server-authoritative manager for electrified IR track segments.
 *
 * <p>An IR track segment is identified by the parent rail tile position, so a
 * single marker covers the whole placed track piece. Markers never cross
 * dimensions because each {@link ServerLevel} owns its own saved data.</p>
 */
public final class TrackMarkerManager {
    private static final int TRACK_SCAN_DEPTH = 4;

    private TrackMarkerManager() {
    }

    public static boolean isElectrified(ServerLevel level, BlockPos marker) {
        return TrackMarkerSavedData.get(level).isElectrified(marker);
    }

    public static TrackMarker getMarker(ServerLevel level, BlockPos marker) {
        return TrackMarkerSavedData.get(level).get(marker);
    }

    public static boolean setElectrified(ServerLevel level, BlockPos marker, boolean value) {
        TrackMarkerSavedData data = TrackMarkerSavedData.get(level);
        if (data.isElectrified(marker) == value) {
            return false;
        }
        data.setElectrified(marker, value);
        TrackMarkerSync.broadcast(level, marker, value ? data.get(marker) : null);
        return true;
    }

    /** Immutable view of every marker in one dimension, used for client sync. */
    public static java.util.Map<BlockPos, TrackMarker> snapshot(ServerLevel level) {
        return TrackMarkerSavedData.get(level).snapshot();
    }

    /**
     * Writes the wrench settings to a whole track segment. {@link TrackType#ORIGINAL}
     * clears the marker; every gauge type overwrites it.
     */
    public static boolean applyMarker(ServerLevel level, BlockPos marker, TrackType type, String catenaryId, float height) {
        TrackMarkerSavedData data = TrackMarkerSavedData.get(level);
        TrackMarker previous = data.get(marker);
        if (type == TrackType.ORIGINAL) {
            if (previous == null) {
                return false;
            }
            data.clear(marker);
            TrackMarkerSync.broadcast(level, marker, null);
            return true;
        }
        TrackMarker next = new TrackMarker(type, catenaryId, height);
        if (next.equals(previous)) {
            return false;
        }
        data.set(marker, next);
        TrackMarkerSync.broadcast(level, marker, next);
        stampSpans(level, marker, catenaryId);
        return true;
    }

    /**
     * Copies a segment style onto every span whose poles serve that segment.
     * Wire styles are stored per span, so the segment marker alone no longer
     * repaints the wires.
     */
    private static void stampSpans(ServerLevel level, BlockPos marker, String catenaryId) {
        int radius = 32;
        for (BlockPos pos : BlockPos.betweenClosed(
                marker.offset(-radius, -12, -radius), marker.offset(radius, 12, radius))) {
            if (level.getBlockEntity(pos) instanceof SupportPoleBlockEntity pole
                    && marker.equals(pole.railPos())) {
                for (SupportPoleBlockEntity.Link link : pole.links()) {
                    pole.setSpanStyle(link.pos(), catenaryId);
                }
            }
        }
    }

    /**
     * Resolves the clicked block to an IR track segment marker (parent rail tile).
     * Returns {@code null} when the position is not part of an IR track.
     */
    public static BlockPos findRailMarker(Level level, BlockPos clicked) {
        World world = World.get(level);
        if (world == null) {
            return null;
        }
        for (int offset = 0; offset <= 2; offset++) {
            BlockPos probe = clicked.below(offset);
            TileRailBase tile = world.getBlockEntity(new Vec3i(probe), TileRailBase.class);
            if (tile != null) {
                Vec3i parent = tile.getParent();
                return parent != null ? parent.internal() : probe;
            }
        }
        return null;
    }

    public static boolean isOnElectrifiedTrack(ServerLevel level, EntityRollingStock stock) {
        if (stock instanceof EntityMoveableRollingStock moveable) {
            boolean checkedAny = false;
            for (TickPos pos : moveable.positions) {
                if (pos.isOffTrack) {
                    continue;
                }
                checkedAny = true;
                BlockPos marker = findTrackMarker(level, pos.position);
                if (marker != null && isElectrified(level, marker)) {
                    return true;
                }
            }
            if (checkedAny) {
                return false;
            }
        }

        BlockPos marker = findTrackMarker(level, stock.getPosition());
        return marker != null && isElectrified(level, marker);
    }

    public static BlockPos findTrackMarker(ServerLevel level, Vec3d position) {
        int x = (int) Math.floor(position.x);
        int y = (int) Math.floor(position.y);
        int z = (int) Math.floor(position.z);
        for (int offset = 0; offset <= TRACK_SCAN_DEPTH; offset++) {
            BlockPos marker = findTrackMarkerAt(level, x, y - offset, z);
            if (marker != null) {
                return marker;
            }
        }
        return null;
    }

    public static BlockPos findTrackMarkerNear(ServerLevel level, BlockPos origin) {
        for (int offset = 1; offset >= -TRACK_SCAN_DEPTH; offset--) {
            BlockPos marker = findTrackMarkerAt(level, origin.getX(), origin.getY() + offset, origin.getZ());
            if (marker != null) {
                return marker;
            }
        }
        return null;
    }

    /**
     * Finds the track segment closest to a point, scanning a small horizontal
     * area around it. Used to bind support poles that were placed before they
     * stored their segment, so their wire style can still be resolved.
     */
    public static BlockPos findMarkerAround(Level level, BlockPos origin, int radius) {
        for (int dy = 1; dy >= -3; dy--) {
            BlockPos best = null;
            double bestDistance = Double.MAX_VALUE;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos marker = findRailMarker(level, origin.offset(dx, dy, dz));
                    if (marker == null) {
                        continue;
                    }
                    double distance = marker.distSqr(origin);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = marker;
                    }
                }
            }
            if (best != null) {
                return best;
            }
        }
        return null;
    }

    public static void onWorldLoad(Level level) {
        if (level instanceof ServerLevel serverLevel) {
            // Loads (or creates) the per-dimension marker data eagerly.
            TrackMarkerSavedData.get(serverLevel);
            IRElectricAge.LOGGER.debug("Loaded electric track markers for {}", serverLevel.dimension().location());
        }
    }

    public static void onWorldSave(ServerLevel level) {
        TrackMarkerSavedData.get(level).setDirty();
    }

    private static BlockPos findTrackMarkerAt(ServerLevel level, int x, int y, int z) {
        World world = World.get(level);
        Vec3i probe = new Vec3i(x, y, z);
        TileRailBase tile = world.getBlockEntity(probe, TileRailBase.class);
        if (tile == null) {
            return null;
        }
        Vec3i parent = tile.getParent();
        return parent != null ? parent.internal() : probe.internal();
    }
}
