package com.xoao.electricage.frame;

import java.util.ArrayList;
import java.util.List;

import com.xoao.electricage.registry.ModBlocks;
import com.xoao.electricage.support.SupportPoleBlockEntity;
import com.xoao.electricage.support.WirePort;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Data of one soft cross-span column.
 *
 * <p>The two retaining-rope clamps are authored at a fixed height inside the
 * model, so the heights where the upper and lower rope must run are stored here
 * and the renderer shifts the clamps to them. {@code right} selects the
 * {@code *_reverse} parts of the model; the first column of a span is always
 * the left one ({@code *_normal}).</p>
 */
public class FramePoleBlockEntity extends BlockEntity {
    private static final String TAG_YAW = "yaw";
    private static final String TAG_RIGHT = "right";
    private static final String TAG_UPPER = "upper";
    private static final String TAG_LOWER = "lower";
    private static final String TAG_MATE = "mate";
    private static final String TAG_SHORTEST = "shortest";
    private static final String TAG_MORE = "more";
    private static final String TAG_TYPE_P = "type_p";
    private static final String TAG_TRACKS = "tracks";
    private static final String TAG_LEFT_TYPE = "left_type";
    private static final String TAG_RIGHT_TYPE = "right_type";
    private static final String TAG_WIRE_LINKS = "wire_links";

    /** Lower fixed rope = contact height + 0.5, upper = lower + 1. */
    public static final float DEFAULT_UPPER = 8.0F;
    public static final float DEFAULT_LOWER = 7.0F;
    /** Shortest dropper at mid span, in blocks. */
    public static final float DEFAULT_SHORTEST = 0.5F;
    /** Electrified-track count above which the double messenger is used. */
    public static final int DEFAULT_MORE = 6;

    /** Horizontal direction the brackets point at, in degrees. */
    private float yaw;
    private boolean right;
    private float upperHeight = DEFAULT_UPPER;
    private float lowerHeight = DEFAULT_LOWER;
    /** Column at the other end of the span, or {@code null} while unpaired. */
    private BlockPos mate;
    private float shortestDropper = DEFAULT_SHORTEST;
    private int moreTracks = DEFAULT_MORE;
    /** Reserved until the track table exists; 0 keeps the single messenger. */
    private int typePCount;
    /** Editable track columns of the span table, shared by both columns. */
    private List<FrameTrackData> tracks = new ArrayList<>();
    /** Selected column model ids of the left and right poles. */
    private String leftType = "";
    private String rightType = "";
    /** Wires from a node of this span to another soft cross-span node. */
    private List<FrameLink> wireLinks = new ArrayList<>();

    /**
     * One node-to-node wire. {@code pos}/{@code track}/{@code group} identify
     * the port at the other end, {@code localTrack}/{@code localGroup} the port
     * of this column.
     */
    public record FrameLink(BlockPos pos, String track, String group,
                            String localTrack, String localGroup,
                            WirePort local, WirePort remote) {
        public FrameLink {
            pos = pos.immutable();
            track = track == null ? "" : track;
            group = group == null ? "" : group;
            localTrack = localTrack == null ? "" : localTrack;
            localGroup = localGroup == null ? "" : localGroup;
        }
    }

    public FramePoleBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.FRAME_POLE_ENTITY.get(), pos, state);
    }

    public void configure(float yaw, boolean right, BlockPos mate) {
        this.yaw = yaw;
        this.right = right;
        this.mate = mate == null ? null : mate.immutable();
        sync();
    }

    /** Direction the brackets point at, in degrees. */
    public float yaw() {
        return this.yaw;
    }

    /** True when this column is the right-hand one and renders the reverse parts. */
    public boolean right() {
        return this.right;
    }

    public float upperHeight() {
        return this.upperHeight;
    }

    public float lowerHeight() {
        return this.lowerHeight;
    }

    /** Column at the other end of the same span, or {@code null}. */
    public BlockPos mate() {
        return this.mate;
    }

    public float shortestDropper() {
        return this.shortestDropper;
    }

    public int moreTracks() {
        return this.moreTracks;
    }

    public int typePCount() {
        return this.typePCount;
    }

    /** Track columns of the span table, in left-to-right order. */
    public List<FrameTrackData> tracks() {
        return List.copyOf(this.tracks);
    }

    public String leftColumnType() {
        return this.leftType;
    }

    public String rightColumnType() {
        return this.rightType;
    }

    /** Double transverse messenger when more typeP nodes than the threshold exist. */
    public boolean doubleMessenger() {
        return this.typePCount > this.moreTracks;
    }

    /** Node-to-node wires owned by this span's left column. */
    public List<FrameLink> wireLinks() {
        return List.copyOf(this.wireLinks);
    }

    public boolean isWireLinked(FrameLink link) {
        return link != null && this.wireLinks.contains(link);
    }

    public void addWireLink(BlockPos other, String otherTrack, String otherGroup,
                            String localTrack, String localGroup,
                            WirePort local, WirePort remote) {
        FrameLink link = new FrameLink(other, otherTrack, otherGroup, localTrack, localGroup,
                local, remote);
        if (this.wireLinks.contains(link)) {
            return;
        }
        this.wireLinks.add(link);
        sync();
    }

    public void removeWireLink(BlockPos other, String otherTrack, String otherGroup,
                               String localTrack, String localGroup,
                               WirePort local, WirePort remote) {
        if (this.wireLinks.remove(new FrameLink(other, otherTrack, otherGroup, localTrack,
                localGroup, local, remote))) {
            sync();
        }
    }

    /** Updates the span parameters shown in the table (both columns share them). */
    public void configureSpan(float upperHeight, float lowerHeight, float shortestDropper,
                              int moreTracks, int typePCount, List<FrameTrackData> tracks,
                              String leftType, String rightType) {
        List<FrameTrackData> before = this.tracks;
        this.upperHeight = upperHeight > 0.0F ? upperHeight : DEFAULT_UPPER;
        this.lowerHeight = lowerHeight > 0.0F ? lowerHeight : DEFAULT_LOWER;
        this.shortestDropper = shortestDropper > 0.0F ? shortestDropper : DEFAULT_SHORTEST;
        this.moreTracks = Math.max(1, moreTracks);
        this.typePCount = Math.max(0, typePCount);
        this.tracks = tracks == null ? new ArrayList<>() : new ArrayList<>(tracks);
        this.leftType = leftType == null ? "" : leftType;
        this.rightType = rightType == null ? "" : rightType;
        clearRemovedNodeLinks(before);
        sync();
    }

    /**
     * Picking "无" removes a node, so every wire that touched that track has to
     * go as well: the span's own frame links and the pole links stored on any
     * support pole around this column.
     */
    private void clearRemovedNodeLinks(List<FrameTrackData> before) {
        if (before == null || before.isEmpty()) {
            return;
        }
        List<String> cleared = new ArrayList<>();
        for (FrameTrackData old : before) {
            if (old.nodeType() == null || old.nodeType().isEmpty()) {
                continue;
            }
            boolean stillThere = false;
            for (FrameTrackData now : this.tracks) {
                if (now.name().equals(old.name())
                        && now.nodeType() != null && !now.nodeType().isEmpty()) {
                    stillThere = true;
                    break;
                }
            }
            if (!stillThere) {
                cleared.add(old.name());
            }
        }
        if (cleared.isEmpty()) {
            return;
        }
        this.wireLinks.removeIf(link ->
                cleared.contains(link.track()) || cleared.contains(link.localTrack()));
        if (this.level == null || this.level.isClientSide) {
            return;
        }
        // Poles are not indexed on the server, so sweep the loaded chunks that
        // can hold a span this long and drop their links to the removed tracks.
        int radius = 96;
        int minChunkX = (this.worldPosition.getX() - radius) >> 4;
        int maxChunkX = (this.worldPosition.getX() + radius) >> 4;
        int minChunkZ = (this.worldPosition.getZ() - radius) >> 4;
        int maxChunkZ = (this.worldPosition.getZ() + radius) >> 4;
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                ChunkAccess access = this.level.getChunkSource()
                        .getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
                if (!(access instanceof LevelChunk chunk)) {
                    continue;
                }
                for (BlockEntity entity : chunk.getBlockEntities().values()) {
                    if (entity instanceof SupportPoleBlockEntity pole) {
                        pole.removeLinksTo(this.worldPosition, cleared);
                    }
                }
            }
        }
    }

    private void sync() {
        setChanged();
        if (this.level != null) {
            this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putFloat(TAG_YAW, this.yaw);
        tag.putBoolean(TAG_RIGHT, this.right);
        tag.putFloat(TAG_UPPER, this.upperHeight);
        tag.putFloat(TAG_LOWER, this.lowerHeight);
        if (this.mate != null) {
            tag.putLong(TAG_MATE, this.mate.asLong());
        }
        tag.putFloat(TAG_SHORTEST, this.shortestDropper);
        tag.putInt(TAG_MORE, this.moreTracks);
        tag.putInt(TAG_TYPE_P, this.typePCount);
        ListTag list = new ListTag();
        for (FrameTrackData track : this.tracks) {
            list.add(track.save());
        }
        tag.put(TAG_TRACKS, list);
        tag.putString(TAG_LEFT_TYPE, this.leftType);
        tag.putString(TAG_RIGHT_TYPE, this.rightType);
        ListTag wireList = new ListTag();
        for (FrameLink link : this.wireLinks) {
            CompoundTag entry = new CompoundTag();
            entry.putLong("pos", link.pos().asLong());
            entry.putString("track", link.track());
            entry.putString("group", link.group());
            entry.putString("local_track", link.localTrack());
            entry.putString("local_group", link.localGroup());
            entry.putString("local", link.local().name());
            entry.putString("remote", link.remote().name());
            wireList.add(entry);
        }
        tag.put(TAG_WIRE_LINKS, wireList);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.yaw = tag.getFloat(TAG_YAW);
        this.right = tag.getBoolean(TAG_RIGHT);
        this.upperHeight = tag.contains(TAG_UPPER) ? tag.getFloat(TAG_UPPER) : DEFAULT_UPPER;
        this.lowerHeight = tag.contains(TAG_LOWER) ? tag.getFloat(TAG_LOWER) : DEFAULT_LOWER;
        this.mate = tag.contains(TAG_MATE) ? BlockPos.of(tag.getLong(TAG_MATE)) : null;
        this.shortestDropper = tag.contains(TAG_SHORTEST)
                ? tag.getFloat(TAG_SHORTEST) : DEFAULT_SHORTEST;
        this.moreTracks = tag.contains(TAG_MORE) ? tag.getInt(TAG_MORE) : DEFAULT_MORE;
        this.typePCount = tag.getInt(TAG_TYPE_P);
        this.tracks = new ArrayList<>();
        ListTag list = tag.getList(TAG_TRACKS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            this.tracks.add(FrameTrackData.load(list.getCompound(i)));
        }
        this.leftType = tag.getString(TAG_LEFT_TYPE);
        this.rightType = tag.getString(TAG_RIGHT_TYPE);
        this.wireLinks = new ArrayList<>();
        ListTag wireList = tag.getList(TAG_WIRE_LINKS, Tag.TAG_COMPOUND);
        for (int i = 0; i < wireList.size(); i++) {
            CompoundTag entry = wireList.getCompound(i);
            this.wireLinks.add(new FrameLink(BlockPos.of(entry.getLong("pos")),
                    entry.getString("track"), entry.getString("group"),
                    entry.getString("local_track"), entry.getString("local_group"),
                    port(entry.getString("local")), port(entry.getString("remote"))));
        }
    }

    private static WirePort port(String name) {
        try {
            return WirePort.valueOf(name);
        } catch (IllegalArgumentException exception) {
            return WirePort.ARM;
        }
    }
}
