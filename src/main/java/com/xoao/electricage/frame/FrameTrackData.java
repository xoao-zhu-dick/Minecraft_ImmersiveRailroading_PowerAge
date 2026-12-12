package com.xoao.electricage.frame;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;

/**
 * One column of the track table under a soft cross-span.
 *
 * <p>{@code name} is the auto-recognised track sequence (Roman numeral for a
 * track, Arabic numeral for a platform). {@code nodeType} is the node model id
 * chosen from the picker, {@code blocks} is the placeholder width in blocks and
 * {@code offset} is the distance along the span used to place the node.</p>
 */
public record FrameTrackData(String name, String nodeType, boolean reverse, int blocks,
                             int pull, float contactHeight, double offset,
                             boolean platform, boolean nonElectric,
                             double trackX, double trackZ) {
    public static final int DEFAULT_PULL = 250;
    public static final int DEFAULT_BLOCKS = 3;
    public static final float DEFAULT_CONTACT_HEIGHT = 6.5F;
    /** Older builds defaulted to 6.0; openings migrate this value to 6.5. */
    public static final float LEGACY_CONTACT_HEIGHT = 6.0F;
    /** Unknown span offset; the node is then not placed. */
    public static final double UNKNOWN_OFFSET = -1.0D;
    /** Unknown track-centre position. */
    public static final double UNKNOWN_CENTER = Double.NaN;

    private static final String TAG_NAME = "name";
    private static final String TAG_NODE = "node_type";
    private static final String TAG_REVERSE = "reverse";
    private static final String TAG_BLOCKS = "blocks";
    private static final String TAG_PULL = "pull";
    private static final String TAG_CONTACT = "contact_height";
    private static final String TAG_OFFSET = "offset";
    private static final String TAG_PLATFORM = "platform";
    private static final String TAG_NON_ELECTRIC = "non_electric";
    private static final String TAG_TRACK_X = "track_x";
    private static final String TAG_TRACK_Z = "track_z";

    public static FrameTrackData defaults(String name) {
        return new FrameTrackData(name, "", false, DEFAULT_BLOCKS, DEFAULT_PULL,
                DEFAULT_CONTACT_HEIGHT, UNKNOWN_OFFSET, false, false,
                UNKNOWN_CENTER, UNKNOWN_CENTER);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_NAME, this.name);
        tag.putString(TAG_NODE, this.nodeType);
        tag.putBoolean(TAG_REVERSE, this.reverse);
        tag.putInt(TAG_BLOCKS, this.blocks);
        tag.putInt(TAG_PULL, this.pull);
        tag.putFloat(TAG_CONTACT, this.contactHeight);
        tag.putDouble(TAG_OFFSET, this.offset);
        tag.putBoolean(TAG_PLATFORM, this.platform);
        tag.putBoolean(TAG_NON_ELECTRIC, this.nonElectric);
        tag.putDouble(TAG_TRACK_X, this.trackX);
        tag.putDouble(TAG_TRACK_Z, this.trackZ);
        return tag;
    }

    public static FrameTrackData load(CompoundTag tag) {
        return new FrameTrackData(tag.getString(TAG_NAME), tag.getString(TAG_NODE),
                tag.getBoolean(TAG_REVERSE),
                tag.contains(TAG_BLOCKS) ? tag.getInt(TAG_BLOCKS) : DEFAULT_BLOCKS,
                tag.contains(TAG_PULL) ? tag.getInt(TAG_PULL) : DEFAULT_PULL,
                tag.contains(TAG_CONTACT) ? tag.getFloat(TAG_CONTACT) : DEFAULT_CONTACT_HEIGHT,
                tag.contains(TAG_OFFSET) ? tag.getDouble(TAG_OFFSET) : UNKNOWN_OFFSET,
                tag.getBoolean(TAG_PLATFORM), tag.getBoolean(TAG_NON_ELECTRIC),
                tag.contains(TAG_TRACK_X) ? tag.getDouble(TAG_TRACK_X) : UNKNOWN_CENTER,
                tag.contains(TAG_TRACK_Z) ? tag.getDouble(TAG_TRACK_Z) : UNKNOWN_CENTER);
    }

    public void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeUtf(this.name == null ? "" : this.name, 32);
        buffer.writeUtf(this.nodeType == null ? "" : this.nodeType, 64);
        buffer.writeBoolean(this.reverse);
        buffer.writeVarInt(this.blocks);
        buffer.writeVarInt(this.pull);
        buffer.writeFloat(this.contactHeight);
        buffer.writeDouble(this.offset);
        buffer.writeBoolean(this.platform);
        buffer.writeBoolean(this.nonElectric);
        buffer.writeDouble(this.trackX);
        buffer.writeDouble(this.trackZ);
    }

    public static FrameTrackData read(RegistryFriendlyByteBuf buffer) {
        return new FrameTrackData(buffer.readUtf(32), buffer.readUtf(64), buffer.readBoolean(),
                buffer.readVarInt(), buffer.readVarInt(), buffer.readFloat(), buffer.readDouble(),
                buffer.readBoolean(), buffer.readBoolean(), buffer.readDouble(),
                buffer.readDouble());
    }
}
