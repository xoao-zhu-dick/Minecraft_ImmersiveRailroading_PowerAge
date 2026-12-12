package com.xoao.electricage.client;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.xoao.electricage.track.TrackMarker;
import com.xoao.electricage.track.TrackMarkerSync;
import com.xoao.electricage.track.TrackType;

import net.minecraft.core.BlockPos;

/**
 * Client-side mirror of the authoritative track markers.
 *
 * <p>Filled exclusively from {@link TrackMarkerSync}: a full snapshot on login,
 * dimension change and respawn, plus one-entry updates whenever the server
 * changes a marker.</p>
 */
public final class ClientTrackMarkerCache {
    private static final Map<BlockPos, TrackMarker> MARKERS = new ConcurrentHashMap<>();

    private ClientTrackMarkerCache() {
    }

    public static void accept(TrackMarkerSync.Payload payload) {
        if (payload.replace()) {
            MARKERS.clear();
        }
        for (TrackMarkerSync.Entry entry : payload.entries()) {
            BlockPos pos = entry.pos().immutable();
            if (entry.trackType() == TrackType.ORIGINAL) {
                MARKERS.remove(pos);
            } else {
                MARKERS.put(pos, new TrackMarker(entry.trackType(), entry.catenaryId(), entry.height()));
            }
        }
    }

    public static Map<BlockPos, TrackMarker> snapshot() {
        return Map.copyOf(MARKERS);
    }

    /** Live marker of one track segment, used to resolve the wire style per pole. */
    public static TrackMarker get(BlockPos pos) {
        return pos == null ? null : MARKERS.get(pos);
    }

    /**
     * Closest marker within {@code radius} blocks of {@code center}. Fallback for
     * poles placed before they stored the marker key, so the wire style of a
     * nearby track segment is still picked up.
     */
    public static TrackMarker nearest(BlockPos center, int radius) {
        if (center == null) {
            return null;
        }
        TrackMarker best = null;
        long bestDistance = Long.MAX_VALUE;
        for (Map.Entry<BlockPos, TrackMarker> entry : MARKERS.entrySet()) {
            BlockPos pos = entry.getKey();
            int dx = pos.getX() - center.getX();
            int dy = pos.getY() - center.getY();
            int dz = pos.getZ() - center.getZ();
            if (Math.abs(dx) > radius || Math.abs(dy) > radius || Math.abs(dz) > radius) {
                continue;
            }
            long distance = (long) dx * dx + (long) dy * dy + (long) dz * dz;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = entry.getValue();
            }
        }
        return best;
    }

    public static void clear() {
        MARKERS.clear();
    }
}
