package com.xoao.electricage.track;

/**
 * Track electrification type written by the catenary wrench.
 *
 * <p>ORIGINAL removes any marker; the other values mirror Immersive
 * Railroading's track gauges and mark the segment as electrified.</p>
 */
public enum TrackType {
    ORIGINAL,
    BRUNEL,
    STANDARD,
    NARROW,
    MINECRAFT,
    MODEL;

    public TrackType next() {
        TrackType[] values = values();
        return values[(ordinal() + 1) % values.length];
    }

    public static TrackType byName(String name, TrackType fallback) {
        if (name != null) {
            for (TrackType type : values()) {
                if (type.name().equals(name)) {
                    return type;
                }
            }
            // Markers saved before the gauge list existed.
            if ("POWER".equals(name)) {
                return STANDARD;
            }
            if ("CAPACITY".equals(name)) {
                return NARROW;
            }
        }
        return fallback;
    }

    public static TrackType byOrdinal(int ordinal) {
        TrackType[] values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : ORIGINAL;
    }

    /** Mirrors the gauge of a rail piece; used instead of a manual picker. */
    public static TrackType fromGauge(cam72cam.immersiverailroading.library.Gauge gauge) {
        if (gauge == null) {
            return STANDARD;
        }
        if (gauge.isModel()) {
            return MODEL;
        }
        double value = gauge.value();
        TrackType best = STANDARD;
        double bestDiff = Double.MAX_VALUE;
        for (TrackType type : values()) {
            double width = type.gaugeWidth();
            if (width <= 0.0D) {
                continue;
            }
            double diff = Math.abs(width - value);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = type;
            }
        }
        return best;
    }

    /** Gauge width in metres, or 0 for {@link #ORIGINAL}. */
    public double gaugeWidth() {
        return switch (this) {
            case BRUNEL -> 2.14D;
            case STANDARD -> 1.435D;
            case NARROW -> 0.9144D;
            case MINECRAFT -> 0.632D;
            case MODEL -> 0.2D;
            case ORIGINAL -> 0.0D;
        };
    }
}
