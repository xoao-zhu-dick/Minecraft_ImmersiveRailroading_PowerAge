package com.xoao.electricage.track;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Per-dimension persistent storage of IR track segment markers.
 *
 * <p>A segment is identified by the parent rail tile position. Markers never
 * cross dimensions because every {@link ServerLevel} owns its own saved data.</p>
 */
public final class TrackMarkerSavedData extends SavedData {
    private static final String DATA_NAME = "irelectricage_track_markers";
    private static final String TAG_TRACKS = "tracks";
    private static final String TAG_POS = "pos";
    private static final String TAG_TYPE = "track_type";
    private static final String TAG_CATENARY = "catenary";
    private static final String TAG_HEIGHT = "height";

    private static final SavedData.Factory<TrackMarkerSavedData> FACTORY =
            new SavedData.Factory<>(TrackMarkerSavedData::new, TrackMarkerSavedData::load);

    private final Map<Long, TrackMarker> markers = new HashMap<>();

    public static TrackMarkerSavedData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public TrackMarker get(BlockPos marker) {
        return this.markers.get(marker.asLong());
    }

    /** Immutable view of every electrified segment, used by node lookup. */
    public Map<BlockPos, TrackMarker> snapshot() {
        Map<BlockPos, TrackMarker> copy = new HashMap<>();
        for (Map.Entry<Long, TrackMarker> entry : this.markers.entrySet()) {
            copy.put(BlockPos.of(entry.getKey()), entry.getValue());
        }
        return Map.copyOf(copy);
    }

    public boolean isElectrified(BlockPos marker) {
        TrackMarker data = get(marker);
        return data != null && data.trackType() != TrackType.ORIGINAL;
    }

    public void set(BlockPos marker, TrackMarker data) {
        long key = marker.asLong();
        if (data == null || data.trackType() == TrackType.ORIGINAL) {
            clear(marker);
            return;
        }
        this.markers.put(key, data);
        this.setDirty();
    }

    public void clear(BlockPos marker) {
        if (this.markers.remove(marker.asLong()) != null) {
            this.setDirty();
        }
    }

    public void setElectrified(BlockPos marker, boolean value) {
        if (value) {
            set(marker, TrackMarker.defaultMarker(TrackType.STANDARD));
        } else {
            clear(marker);
        }
    }

    public static TrackMarkerSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        TrackMarkerSavedData data = new TrackMarkerSavedData();

        // Legacy format (previous version): a plain long array of electrified segments.
        if (tag.contains(TAG_TRACKS, Tag.TAG_LONG_ARRAY)) {
            for (long marker : tag.getLongArray(TAG_TRACKS)) {
                data.markers.put(marker, TrackMarker.defaultMarker(TrackType.STANDARD));
            }
            return data;
        }

        ListTag list = tag.getList(TAG_TRACKS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            long pos = entry.getLong(TAG_POS);
            TrackType type = TrackType.byName(entry.getString(TAG_TYPE), TrackType.ORIGINAL);
            if (type == TrackType.ORIGINAL) {
                continue;
            }
            float height = entry.contains(TAG_HEIGHT) ? entry.getFloat(TAG_HEIGHT) : TrackMarker.DEFAULT_HEIGHT;
            data.markers.put(pos, new TrackMarker(type, entry.getString(TAG_CATENARY), height));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Map.Entry<Long, TrackMarker> entry : this.markers.entrySet()) {
            TrackMarker marker = entry.getValue();
            CompoundTag data = new CompoundTag();
            data.putLong(TAG_POS, entry.getKey());
            data.putString(TAG_TYPE, marker.trackType().name());
            data.putString(TAG_CATENARY, marker.catenaryId());
            data.putFloat(TAG_HEIGHT, marker.height());
            list.add(data);
        }
        tag.put(TAG_TRACKS, list);
        return tag;
    }
}
