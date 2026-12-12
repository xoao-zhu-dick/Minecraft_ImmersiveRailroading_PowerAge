package com.xoao.electricage.support;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.xoao.electricage.catenary.WireGeometry;
import com.xoao.electricage.catenary.WireGeometry.WirePath;
import com.xoao.electricage.track.TrackMarker;
import com.xoao.electricage.track.TrackMarkerSavedData;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Lookup of contact-wire nodes near a prospective pole position.
 *
 * <p>Nodes are taken from the lifted wire polylines produced by
 * {@link WireGeometry}, subdivided to {@link WireGeometry#NODE_SPACING} so a
 * pole can attach anywhere along the wire instead of only at its ends. Only
 * electrified track segments owned by this mod contribute nodes; the synthetic
 * fallback wire is ignored. The server uses the saved data and the client its
 * synced marker cache.</p>
 */
public final class WireNodeFinder {
    /** Maximum number of candidates offered in the placement screen. */
    public static final int LIMIT = 12;

    private static final int SEARCH_X = 4;
    private static final int SEARCH_Z = 10;
    private static final int SEARCH_Y_DOWN = 3;
    private static final int SEARCH_Y_UP = 9;
    private static final int MARKER_RADIUS = 16;
    /** Nodes closer than this are treated as equally distant. */
    private static final double TIE_EPSILON = 0.05D;

    private WireNodeFinder() {
    }

    public record Candidate(Vec3 position, BlockPos marker) {
    }

    public static List<Candidate> find(ServerLevel level, BlockPos anchor) {
        return find(level, anchor, TrackMarkerSavedData.get(level).snapshot());
    }

    public static List<Candidate> find(Level level, BlockPos anchor, Map<BlockPos, TrackMarker> markers) {
        if (markers.isEmpty()) {
            return List.of();
        }
        double centerX = anchor.getX() + 0.5D;
        double centerY = anchor.getY() + 0.5D;
        double centerZ = anchor.getZ() + 0.5D;
        Vec3 center = new Vec3(centerX, centerY, centerZ);

        Map<String, Candidate> unique = new LinkedHashMap<>();
        for (Map.Entry<BlockPos, TrackMarker> entry : markers.entrySet()) {
            BlockPos markerPos = entry.getKey();
            if (Math.abs(markerPos.getX() - anchor.getX()) > MARKER_RADIUS
                    || Math.abs(markerPos.getZ() - anchor.getZ()) > MARKER_RADIUS
                    || Math.abs(markerPos.getY() - anchor.getY()) > MARKER_RADIUS) {
                continue;
            }
            for (WirePath path : WireGeometry.buildPaths(level, markerPos, entry.getValue().height())) {
                if (path.synthetic()) {
                    continue;
                }
                for (Vec3 point : WireGeometry.nodeSamples(path)) {
                    if (!inSearchBox(point, anchor)) {
                        continue;
                    }
                    unique.putIfAbsent(SupportPoleSavedData.key(point), new Candidate(point, markerPos));
                }
            }
        }
        if (unique.isEmpty()) {
            return List.of();
        }
        List<Candidate> candidates = new ArrayList<>(unique.values());
        candidates.sort(Comparator.comparingDouble(candidate -> candidate.position().distanceToSqr(center)));
        return List.copyOf(candidates.subList(0, Math.min(LIMIT, candidates.size())));
    }

    /**
     * Picks the nearest node. Nodes within {@link #TIE_EPSILON} of the nearest
     * one count as equally close; among those the node best aligned with the
     * player's horizontal look direction wins. A near-vertical look keeps the
     * plain nearest node.
     */
    public static Candidate nearest(List<Candidate> candidates, BlockPos anchor, Vec3 look) {
        if (candidates.isEmpty()) {
            return null;
        }
        Vec3 center = new Vec3(anchor.getX() + 0.5D, anchor.getY() + 0.5D, anchor.getZ() + 0.5D);
        Candidate nearest = candidates.get(0);
        double nearestDistance = nearest.position().distanceTo(center);

        double lookX = look.x;
        double lookZ = look.z;
        double lookLength = Math.sqrt(lookX * lookX + lookZ * lookZ);
        if (lookLength < 1.0E-4D) {
            return nearest;
        }

        Candidate aligned = null;
        double bestDot = -Double.MAX_VALUE;
        for (Candidate candidate : candidates) {
            double distance = candidate.position().distanceTo(center);
            if (distance > nearestDistance + TIE_EPSILON) {
                continue;
            }
            double dx = candidate.position().x - center.x;
            double dz = candidate.position().z - center.z;
            double length = Math.sqrt(dx * dx + dz * dz);
            if (length < 1.0E-4D) {
                continue;
            }
            double dot = (dx * lookX + dz * lookZ) / (length * lookLength);
            if (dot > bestDot) {
                bestDot = dot;
                aligned = candidate;
            }
        }
        return aligned != null ? aligned : nearest;
    }

    public static Candidate nearest(Level level, BlockPos anchor, Map<BlockPos, TrackMarker> markers, Vec3 look) {
        return nearest(find(level, anchor, markers), anchor, look);
    }

    public static boolean inSearchBox(Vec3 point, BlockPos anchor) {
        double dx = Math.abs(point.x - (anchor.getX() + 0.5D));
        double dz = Math.abs(point.z - (anchor.getZ() + 0.5D));
        double dy = point.y - (anchor.getY() + 0.5D);
        return dx <= SEARCH_X
                && dz <= SEARCH_Z
                && dy >= -SEARCH_Y_DOWN
                && dy <= SEARCH_Y_UP;
    }
}
