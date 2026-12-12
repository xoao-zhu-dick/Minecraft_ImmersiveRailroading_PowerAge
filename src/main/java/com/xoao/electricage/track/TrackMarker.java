package com.xoao.electricage.track;

import com.xoao.electricage.catenary.CatenaryRegistry;

/**
 * Immutable marker stored for one IR track segment.
 *
 * @param trackType   electrification type, never {@link TrackType#ORIGINAL}
 * @param catenaryId  id of the catenary json definition (without extension)
 * @param height      contact wire height above the rail, in blocks
 */
public record TrackMarker(TrackType trackType, String catenaryId, float height) {
    public static final float DEFAULT_HEIGHT = 6.5F;

    public TrackMarker {
        if (trackType == null || trackType == TrackType.ORIGINAL) {
            throw new IllegalArgumentException("TrackMarker requires a non-original track type");
        }
        catenaryId = catenaryId == null ? "" : catenaryId;
    }

    public static TrackMarker defaultMarker(TrackType type) {
        return new TrackMarker(type, CatenaryRegistry.defaultId(), DEFAULT_HEIGHT);
    }
}
