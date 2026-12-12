package com.xoao.electricage.support;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.xoao.electricage.registry.ModBlocks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;

/**
 * Data stored on one manually placed support pole.
 *
 * <p>Besides the selected catalogue ids it keeps the bound contact-wire node
 * and its original position, so undoing the placement can restore the wire and
 * one node can never be bound twice.</p>
 *
 * <p>A pole may carry arms on one side only or on both sides. Side 0 is the
 * pointer side chosen on placement; side 1 is the track on the opposite side of
 * the column. The arm and circuit catalogue ids are shared, while the node,
 * track marker and gauge scale are stored per side.</p>
 */
public class SupportPoleBlockEntity extends BlockEntity {
    private static final String TAG_POLE = "pole";
    private static final String TAG_RODS = "rods";
    private static final String TAG_CIRCUIT = "circuit";
    private static final String TAG_DOUBLE_SIDE = "double_side";
    private static final String TAG_NODE = "node";
    private static final String TAG_ORIGINAL_NODE = "original_node";
    private static final String TAG_NODE_B = "node_b";
    private static final String TAG_ORIGINAL_NODE_B = "original_node_b";
    private static final String TAG_LINKS = "links";
    private static final String TAG_GAUGE_SCALE = "gauge_scale";
    private static final String TAG_GAUGE_SCALE_B = "gauge_scale_b";
    private static final String TAG_RAIL = "rail";
    private static final String TAG_RAIL_B = "rail_b";
    private static final String TAG_CATENARY = "catenary";
    private static final String TAG_CATENARY_B = "catenary_b";
    private static final String TAG_SPAN_SPECIALS = "span_specials";
    private static final String TAG_SPAN_SPECIAL_OFFSETS = "span_special_offsets";
    private static final String TAG_SPAN_STYLES = "span_styles";
    private static final String TAG_ANCHOR = "anchor";
    private static final String TAG_ANCHOR_MIRROR = "anchor_mirror";
    private static final String TAG_SWITCH = "switch";
    private static final String TAG_CONTROLS = "controls";
    private static final String TAG_REMOTE = "remote";
    private static final String TAG_GRIDS = "grids";

    /** One wire endpoint on another pole, with the port used on both sides. */
    /**
     * One wired endpoint. {@code track} is empty for another pole; for a soft
     * cross-span node it names the track row and the exposed {@code group}
     * ({@code pose}, {@code pose1}, ...) this pole connects to.
     */
    public record Link(BlockPos pos, WirePort local, WirePort remote, String track, String group,
                       String localGroup) {
        public Link {
            pos = pos.immutable();
            track = track == null ? "" : track;
            group = group == null ? "" : group;
            localGroup = localGroup == null ? "" : localGroup;
        }

        public Link(BlockPos pos, WirePort local, WirePort remote) {
            this(pos, local, remote, "", "", "");
        }

        public Link(BlockPos pos, WirePort local, WirePort remote, String track) {
            this(pos, local, remote, track, "", "");
        }

        public Link(BlockPos pos, WirePort local, WirePort remote, String track, String group) {
            this(pos, local, remote, track, group, "");
        }
    }

    /**
     * 一段跨距上的跳线网格：{@code t} 是沿接触线的位置，{@code inGroup} 是网格模型的
     * 接线端子，{@code switchPos/outGroup} 是它按编号匹配到的开关端子。
     */
    public record GridLink(WirePort local, WirePort remote, BlockPos other, String track, String group,
                           String localGroup, String modelId, float t, String inGroup,
                           BlockPos switchPos, String outGroup, boolean mirror) {
        public GridLink {
            other = other == null ? BlockPos.ZERO : other.immutable();
            track = track == null ? "" : track;
            group = group == null ? "" : group;
            localGroup = localGroup == null ? "" : localGroup;
            modelId = modelId == null ? "" : modelId;
            inGroup = inGroup == null ? "" : inGroup;
            switchPos = switchPos == null ? BlockPos.ZERO : switchPos.immutable();
            outGroup = outGroup == null ? "" : outGroup;
        }
    }

    private String poleId = "";
    private List<String> rodIds = List.of();
    private String circuitId = "";
    private boolean doubleSide;
    private Vec3 node = Vec3.ZERO;
    private Vec3 nodeB = Vec3.ZERO;
    private Vec3 originalNode = Vec3.ZERO;
    private Vec3 originalNodeB = Vec3.ZERO;
    /** Assembly scale from the gauge of the track each side serves (standard = 1). */
    private float gaugeScale = 1.0F;
    private float gaugeScaleB = 1.0F;
    /** Marker key of the track segment each side serves, used for its catenary style. */
    private BlockPos railPos;
    private BlockPos railPosB;
    /** Wire style last applied to this pole's segment (fallback when the marker is unknown). */
    private String catenaryId = "";
    private String catenaryIdB = "";
    /** Enabled add-on components of each span (keyed by the other end). */
    private final Map<String, List<String>> spanSpecials = new HashMap<>();
    /** Manual offset of each add-on component of each span. */
    private final Map<String, Map<String, Vec3>> spanSpecialOffsets = new HashMap<>();
    /** Other support-pole ports this one is manually wired to. */
    private final List<Link> links = new ArrayList<>();
    /** Jumper clamps installed on the spans that start at this pole. */
    private final List<GridLink> grids = new ArrayList<>();
    /** Wire style per span, keyed by the pole at the far end of that span. */
    private final Map<Long, String> spanStyles = new HashMap<>();
    /** Optional guy-anchor block rendered at the column base. Empty means none. */
    private String anchorId = "";
    /** Mirrors the anchor model across its local X axis. */
    private boolean anchorMirror;
    /** Optional high-voltage switch rendered on the column top. Empty means none. */
    private String switchId = "";
    /** IR control-group positions; zero is the authored/closed pose. */
    private final Map<String, Float> controlPositions = new HashMap<>();
    /** True when the column was placed away from the track as a line-end anchor. */
    private boolean remote;

    public SupportPoleBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlocks.SUPPORT_POLE_ENTITY.get(), pos, state);
    }

    public void configure(String poleId, List<String> rodIds, String circuitId, boolean doubleSide,
                          Vec3 node, Vec3 nodeB, float gaugeScale, float gaugeScaleB,
                          BlockPos railPos, BlockPos railPosB) {
        configure(poleId, rodIds, circuitId, doubleSide, node, nodeB, gaugeScale, gaugeScaleB,
                railPos, railPosB, "", false);
    }

    public void configure(String poleId, List<String> rodIds, String circuitId, boolean doubleSide,
                          Vec3 node, Vec3 nodeB, float gaugeScale, float gaugeScaleB,
                          BlockPos railPos, BlockPos railPosB,
                          String anchorId, boolean anchorMirror) {
        configure(poleId, rodIds, circuitId, doubleSide, node, nodeB, gaugeScale, gaugeScaleB,
                railPos, railPosB, anchorId, anchorMirror, "");
    }

    public void configure(String poleId, List<String> rodIds, String circuitId, boolean doubleSide,
                          Vec3 node, Vec3 nodeB, float gaugeScale, float gaugeScaleB,
                          BlockPos railPos, BlockPos railPosB,
                          String anchorId, boolean anchorMirror, String switchId) {
        this.poleId = poleId == null ? "" : poleId;
        this.rodIds = List.copyOf(rodIds);
        this.circuitId = circuitId == null ? "" : circuitId;
        this.doubleSide = doubleSide;
        this.node = node == null ? Vec3.ZERO : node;
        this.originalNode = this.node;
        this.nodeB = nodeB == null ? Vec3.ZERO : nodeB;
        this.originalNodeB = this.nodeB;
        this.gaugeScale = gaugeScale > 0.0F ? gaugeScale : 1.0F;
        this.gaugeScaleB = gaugeScaleB > 0.0F ? gaugeScaleB : 1.0F;
        this.railPos = railPos == null ? null : railPos.immutable();
        this.railPosB = railPosB == null ? null : railPosB.immutable();
        this.anchorId = anchorId == null ? "" : anchorId;
        this.anchorMirror = anchorMirror;
        this.switchId = switchId == null ? "" : switchId;
        sync();
    }

    /**
     * Moves the bound node, used when the contact-wire height of its track
     * segment changes so the registration arm keeps following the wire.
     */
    public void moveNode(Vec3 node) {
        this.node = node;
        this.originalNode = node;
        sync();
    }

    public String poleId() {
        return this.poleId;
    }

    public List<String> rodIds() {
        return this.rodIds;
    }

    public String circuitId() {
        return this.circuitId;
    }

    /** Optional guy-anchor model id rendered at the column base, empty when none. */
    public String anchorId() {
        return this.anchorId;
    }

    /** Mirrors the anchor model across its local X axis. */
    public boolean anchorMirror() {
        return this.anchorMirror;
    }

    /** Optional high-voltage switch rendered on the column top, empty when none. */
    public String switchId() {
        return this.switchId;
    }

    /** Replaces the high-voltage switch mounted on the column top. */
    public void setSwitch(String id) {
        String next = id == null ? "" : id;
        if (this.switchId.equals(next)) {
            return;
        }
        this.switchId = next;
        sync();
    }

    /** Current IR control-group value in the inclusive 0..1 range. */
    public float controlPosition(String name) {
        if (name == null) {
            return 0.0F;
        }
        return this.controlPositions.getOrDefault(name.trim().toLowerCase(Locale.ROOT), 0.0F);
    }

    /** Applies a local drag immediately, or persists and broadcasts it on the server. */
    public void setControlPosition(String name, float value) {
        if (name == null || name.isBlank() || !Float.isFinite(value)) {
            return;
        }
        String key = name.trim().toLowerCase(Locale.ROOT);
        float next = Math.max(0.0F, Math.min(1.0F, value));
        if (controlPosition(key) == next) {
            return;
        }
        this.controlPositions.put(key, next);
        if (this.level == null || !this.level.isClientSide()) {
            sync();
        }
    }

    /** True when this column stands away from the track as a line-end anchor. */
    public boolean remote() {
        return this.remote;
    }

    /** Marks this column as a line-end anchor; only the anchor add-on may be fitted. */
    public void setRemote(boolean remote) {
        if (this.remote == remote) {
            return;
        }
        this.remote = remote;
        sync();
    }

    /** Replaces the registration arm of this column (empty list removes it). */
    public void setRods(List<String> ids) {
        List<String> next = ids == null ? List.of() : List.copyOf(ids);
        if (this.rodIds.equals(next)) {
            return;
        }
        this.rodIds = next;
        sync();
    }

    /** Replaces the circuit arm of this column ({@code ""} removes it). */
    public void setCircuit(String id) {
        String next = id == null ? "" : id;
        if (this.circuitId.equals(next)) {
            return;
        }
        this.circuitId = next;
        sync();
    }

    /** Replaces the guy-anchor model rendered at the column base. */
    public void setAnchor(String id) {
        String next = id == null ? "" : id;
        if (this.anchorId.equals(next)) {
            return;
        }
        this.anchorId = next;
        sync();
    }

    public void setAnchorMirror(boolean mirror) {
        if (this.anchorMirror == mirror) {
            return;
        }
        this.anchorMirror = mirror;
        sync();
    }

    /** True when both sides of the column carry an assembly. */
    public boolean doubleSide() {
        return this.doubleSide;
    }

    /** True when the second side points at a real track and can carry an arm. */
    public boolean hasSecondSide() {
        return this.doubleSide && this.nodeB.lengthSqr() > 1.0E-6D;
    }

    /** Number of rendered sides: 1 for a single pole, 2 when both tracks were found. */
    public int sideCount() {
        return hasSecondSide() ? 2 : 1;
    }

    public boolean hasSide(int side) {
        return side == 0 || (side == 1 && hasSecondSide());
    }

    public Vec3 node() {
        return this.node;
    }

    public Vec3 node(int side) {
        return side == 1 ? this.nodeB : this.node;
    }

    public Vec3 originalNode() {
        return this.originalNode;
    }

    public Vec3 originalNode(int side) {
        return side == 1 ? this.originalNodeB : this.originalNode;
    }

    /** Scale applied to the whole assembly so it matches the track gauge. */
    public float gaugeScale() {
        return this.gaugeScale;
    }

    public float gaugeScale(int side) {
        return side == 1 ? this.gaugeScaleB : this.gaugeScale;
    }

    /** Marker key of the track segment this pole serves, or null when unknown. */
    public BlockPos railPos() {
        return this.railPos;
    }

    public BlockPos railPos(int side) {
        return side == 1 ? this.railPosB : this.railPos;
    }

    /** Binds a segment discovered later (poles placed before the binding existed). */
    public void bindRail(BlockPos marker) {
        bindRail(0, marker);
    }

    public void bindRail(int side, BlockPos marker) {
        if (marker == null) {
            return;
        }
        if (side == 1) {
            if (marker.equals(this.railPosB)) {
                return;
            }
            this.railPosB = marker.immutable();
        } else {
            if (marker.equals(this.railPos)) {
                return;
            }
            this.railPos = marker.immutable();
        }
        sync();
    }

    /** Wire style last applied to this pole, empty when never set. */
    public String catenaryId() {
        return this.catenaryId;
    }

    public String catenaryId(int side) {
        return side == 1 ? this.catenaryIdB : this.catenaryId;
    }

    public void setCatenary(String catenaryId) {
        setCatenary(0, catenaryId);
    }

    public void setCatenary(int side, String catenaryId) {
        String next = catenaryId == null ? "" : catenaryId;
        if (side == 1) {
            if (next.equals(this.catenaryIdB)) {
                return;
            }
            this.catenaryIdB = next;
        } else {
            if (next.equals(this.catenaryId)) {
                return;
            }
            this.catenaryId = next;
        }
        sync();
    }

    /** Add-on structures enabled on the span towards {@code other}. */
    public List<String> spanSpecials(BlockPos other) {
        return spanSpecials(other, "", "");
    }

    /**
     * Add-on structures of one span. The key includes the frame track and
     * exposed group, so two rows wired to the same cross-span node stay apart.
     */
    public List<String> spanSpecials(BlockPos other, String track, String group) {
        if (other == null) {
            return List.of();
        }
        List<String> ids = this.spanSpecials.get(spanKey(other, track, group));
        return ids == null ? List.of() : ids;
    }

    public void setSpanSpecials(BlockPos other, List<String> ids) {
        setSpanSpecials(other, "", "", ids);
    }

    public void setSpanSpecials(BlockPos other, String track, String group, List<String> ids) {
        if (other == null) {
            return;
        }
        String key = spanKey(other, track, group);
        List<String> next = ids == null ? List.of() : List.copyOf(ids);
        List<String> current = this.spanSpecials.get(key);
        if (next.equals(current)) {
            return;
        }
        if (next.isEmpty()) {
            this.spanSpecials.remove(key);
        } else {
            this.spanSpecials.put(key, next);
        }
        sync();
    }

    /** Manual offset of one add-on structure on the span towards {@code other}. */
    public Vec3 specialOffset(BlockPos other, String id) {
        return specialOffset(other, "", "", id);
    }

    public Vec3 specialOffset(BlockPos other, String track, String group, String id) {
        if (other == null || id == null) {
            return Vec3.ZERO;
        }
        Map<String, Vec3> offsets = this.spanSpecialOffsets.get(spanKey(other, track, group));
        Vec3 offset = offsets == null ? null : offsets.get(id);
        return offset == null ? Vec3.ZERO : offset;
    }

    public void setSpecialOffset(BlockPos other, String id, Vec3 offset) {
        setSpecialOffset(other, "", "", id, offset);
    }

    public void setSpecialOffset(BlockPos other, String track, String group, String id, Vec3 offset) {
        if (other == null || id == null || id.isEmpty()) {
            return;
        }
        String key = spanKey(other, track, group);
        Vec3 next = offset == null ? Vec3.ZERO : offset;
        Map<String, Vec3> offsets = this.spanSpecialOffsets.computeIfAbsent(key, k -> new HashMap<>());
        if (next.lengthSqr() < 1.0E-6D) {
            if (offsets.remove(id) == null) {
                return;
            }
            if (offsets.isEmpty()) {
                this.spanSpecialOffsets.remove(key);
            }
        } else {
            Vec3 current = offsets.get(id);
            if (current != null && current.distanceToSqr(next) < 1.0E-8D) {
                return;
            }
            offsets.put(id, next);
        }
        sync();
    }

    private static String spanKey(BlockPos pos, String track, String group) {
        return pos.asLong() + "|" + (track == null ? "" : track) + "|" + (group == null ? "" : group);
    }

    /** Wire style of the span towards {@code other}, empty when never set. */
    public String spanStyle(BlockPos other) {
        return other == null ? "" : this.spanStyles.getOrDefault(other.asLong(), "");
    }

    /** Writes the wire style of one span; an empty id clears it. */
    public void setSpanStyle(BlockPos other, String catenaryId) {
        if (other == null) {
            return;
        }
        long key = other.asLong();
        String next = catenaryId == null ? "" : catenaryId;
        String current = this.spanStyles.get(key);
        if (next.isEmpty()) {
            if (current == null) {
                return;
            }
            this.spanStyles.remove(key);
        } else {
            if (next.equals(current)) {
                return;
            }
            this.spanStyles.put(key, next);
        }
        sync();
    }

    /** Ports of other poles wired to this one. */
    public List<Link> links() {
        return List.copyOf(this.links);
    }

    public boolean isLinked(Link link) {
        return link != null && this.links.contains(link);
    }

    public void addLink(BlockPos other, WirePort local, WirePort remote) {
        addLink(other, local, remote, "", "");
    }

    public void addLink(BlockPos other, WirePort local, WirePort remote, String track) {
        addLink(other, local, remote, track, "");
    }

    /** Wires one port to a soft cross-span node port on {@code track}. */
    public void addLink(BlockPos other, WirePort local, WirePort remote, String track, String group) {
        addLink(other, local, remote, track, group, "");
    }

    /** Wires one port to another endpoint, keeping the local model group too. */
    public void addLink(BlockPos other, WirePort local, WirePort remote, String track, String group,
                        String localGroup) {
        if (other == null || local == null || remote == null) {
            return;
        }
        if (other.equals(this.worldPosition) && local == remote && group.equals(localGroup)) {
            return;
        }
        Link link = new Link(other, local, remote, track, group, localGroup);
        if (this.links.contains(link)) {
            return;
        }
        this.links.add(link);
        sync();
    }

    public void removeLink(BlockPos other, WirePort local, WirePort remote) {
        removeLink(other, local, remote, "", "");
    }

    public void removeLink(BlockPos other, WirePort local, WirePort remote, String track) {
        removeLink(other, local, remote, track, "");
    }

    public void removeLink(BlockPos other, WirePort local, WirePort remote, String track,
                           String group) {
        removeLink(other, local, remote, track, group, "");
    }

    public void removeLink(BlockPos other, WirePort local, WirePort remote, String track,
                           String group, String localGroup) {
        if (other == null || local == null || remote == null) {
            return;
        }
        if (this.links.remove(new Link(other, local, remote, track, group, localGroup))) {
            this.spanStyles.remove(other.asLong());
            sync();
        }
    }

    /** Drops every wire to one soft cross-span column on the given tracks. */
    public void removeLinksTo(BlockPos other, java.util.Collection<String> tracks) {
        if (other == null || tracks == null || tracks.isEmpty()) {
            return;
        }
        if (this.links.removeIf(link -> link.pos().equals(other) && tracks.contains(link.track()))) {
            sync();
        }
    }

    /** Jumper grids installed on this pole's spans. */
    public List<GridLink> grids() {
        return List.copyOf(this.grids);
    }

    /**
     * Installs one grid, replacing an older grid of the same span/side/model
     * and input terminal so re-clicking a wire moves the clamp instead of
     * stacking a second copy.
     */
    public void putGrid(GridLink grid) {
        if (grid == null) {
            return;
        }
        this.grids.removeIf(existing -> existing.other().equals(grid.other())
                && existing.track().equals(grid.track())
                && existing.group().equals(grid.group())
                && existing.local() == grid.local()
                && existing.localGroup().equals(grid.localGroup())
                && existing.modelId().equals(grid.modelId())
                && existing.inGroup().equals(grid.inGroup()));
        this.grids.add(grid);
        sync();
    }

    /** Removes every grid on one span (used when its wire is removed). */
    /** Removes one exact grid, used when the player wrenches the jumper away. */
    public boolean removeGrid(GridLink grid) {
        if (grid != null && this.grids.remove(grid)) {
            sync();
            return true;
        }
        return false;
    }

    /** Removes every terminal of one clamp at the same span position. */
    public int removeGridsAt(BlockPos other, String track, String group, WirePort local,
                             String localGroup, String modelId, float t, boolean mirror) {
        if (other == null) {
            return 0;
        }
        String keyTrack = track == null ? "" : track;
        String keyGroup = group == null ? "" : group;
        String keyLocalGroup = localGroup == null ? "" : localGroup;
        String keyModel = modelId == null ? "" : modelId;
        List<GridLink> remove = new ArrayList<>();
        for (GridLink grid : this.grids) {
            if (grid.other().equals(other) && grid.track().equals(keyTrack)
                    && grid.group().equals(keyGroup) && grid.local() == local
                    && grid.localGroup().equals(keyLocalGroup) && grid.modelId().equals(keyModel)
                    && grid.mirror() == mirror && Math.abs(grid.t() - t) <= 0.01F) {
                remove.add(grid);
            }
        }
        if (!remove.isEmpty()) {
            this.grids.removeAll(remove);
            sync();
        }
        return remove.size();
    }

    public void removeGrids(BlockPos other, String track, String group) {
        if (other == null) {
            return;
        }
        String keyTrack = track == null ? "" : track;
        String keyGroup = group == null ? "" : group;
        if (this.grids.removeIf(grid -> grid.other().equals(other)
                && grid.track().equals(keyTrack) && grid.group().equals(keyGroup))) {
            sync();
        }
    }

    /**
     * Detaches every wire link when this pole is removed, so the neighbouring
     * pole does not keep a dangling wire to a block that no longer exists.
     */
    public void detachLinks() {
        if (this.level == null || this.level.isClientSide()) {
            return;
        }
        removeGridsReferencing(this.worldPosition);
        for (Link link : List.copyOf(this.links)) {
            if (this.level.isLoaded(link.pos())
                    && this.level.getBlockEntity(link.pos()) instanceof SupportPoleBlockEntity other) {
                other.removeLink(this.worldPosition, link.remote(), link.local());
            }
        }
        this.links.clear();
        setChanged();
    }

    /**
     * Removes jumper clamps on nearby poles whose span end or switch target is
     * the pole being broken, so no dangling jumper stays behind.
     */
    private void removeGridsReferencing(BlockPos pos) {
        if (this.level == null || this.level.isClientSide()) {
            return;
        }
        int chunkRadius = 4;
        int centerX = pos.getX() >> 4;
        int centerZ = pos.getZ() >> 4;
        for (int chunkX = centerX - chunkRadius; chunkX <= centerX + chunkRadius; chunkX++) {
            for (int chunkZ = centerZ - chunkRadius; chunkZ <= centerZ + chunkRadius; chunkZ++) {
                ChunkAccess chunk = this.level.getChunkSource()
                        .getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
                if (!(chunk instanceof LevelChunk levelChunk)) {
                    continue;
                }
                for (BlockEntity blockEntity : levelChunk.getBlockEntities().values()) {
                    if (!(blockEntity instanceof SupportPoleBlockEntity other) || other == this) {
                        continue;
                    }
                    if (other.grids.removeIf(grid -> grid.other().equals(pos)
                            || grid.switchPos().equals(pos))) {
                        other.sync();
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

    /** Client needs the ids immediately after placement to draw the assembly. */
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
        tag.putString(TAG_POLE, this.poleId);
        tag.putString(TAG_CIRCUIT, this.circuitId);
        tag.putBoolean(TAG_DOUBLE_SIDE, this.doubleSide);
        ListTag rods = new ListTag();
        for (String rodId : this.rodIds) {
            CompoundTag entry = new CompoundTag();
            entry.putString("id", rodId);
            rods.add(entry);
        }
        tag.put(TAG_RODS, rods);
        tag.put(TAG_NODE, writeVec(this.node));
        tag.put(TAG_ORIGINAL_NODE, writeVec(this.originalNode));
        tag.put(TAG_NODE_B, writeVec(this.nodeB));
        tag.put(TAG_ORIGINAL_NODE_B, writeVec(this.originalNodeB));
        tag.putFloat(TAG_GAUGE_SCALE, this.gaugeScale);
        tag.putFloat(TAG_GAUGE_SCALE_B, this.gaugeScaleB);
        if (this.railPos != null) {
            tag.putLong(TAG_RAIL, this.railPos.asLong());
        }
        if (this.railPosB != null) {
            tag.putLong(TAG_RAIL_B, this.railPosB.asLong());
        }
        tag.putString(TAG_CATENARY, this.catenaryId);
        tag.putString(TAG_CATENARY_B, this.catenaryIdB);
        ListTag spanSpecialsTag = new ListTag();
        for (Map.Entry<String, List<String>> entry : this.spanSpecials.entrySet()) {
            CompoundTag item = new CompoundTag();
            item.putString("key", entry.getKey());
            ListTag ids = new ListTag();
            for (String id : entry.getValue()) {
                ids.add(net.minecraft.nbt.StringTag.valueOf(id));
            }
            item.put("ids", ids);
            spanSpecialsTag.add(item);
        }
        tag.put(TAG_SPAN_SPECIALS, spanSpecialsTag);
        ListTag spanOffsetsTag = new ListTag();
        for (Map.Entry<String, Map<String, Vec3>> span : this.spanSpecialOffsets.entrySet()) {
            for (Map.Entry<String, Vec3> entry : span.getValue().entrySet()) {
                CompoundTag item = new CompoundTag();
                item.putString("key", span.getKey());
                item.putString("id", entry.getKey());
                item.putDouble("x", entry.getValue().x);
                item.putDouble("y", entry.getValue().y);
                item.putDouble("z", entry.getValue().z);
                spanOffsetsTag.add(item);
            }
        }
        tag.put(TAG_SPAN_SPECIAL_OFFSETS, spanOffsetsTag);
        ListTag linksTag = new ListTag();
        for (Link link : this.links) {
            CompoundTag entry = new CompoundTag();
            entry.putLong("pos", link.pos().asLong());
            entry.putString("local", link.local().name());
            entry.putString("remote", link.remote().name());
            if (!link.track().isEmpty()) {
                entry.putString("track", link.track());
            }
            if (!link.group().isEmpty()) {
                entry.putString("group", link.group());
            }
            if (!link.localGroup().isEmpty()) {
                entry.putString("local_group", link.localGroup());
            }
            linksTag.add(entry);
        }
        tag.put(TAG_LINKS, linksTag);
        ListTag spanTag = new ListTag();
        for (Map.Entry<Long, String> entry : this.spanStyles.entrySet()) {
            CompoundTag item = new CompoundTag();
            item.putLong("pos", entry.getKey());
            item.putString("style", entry.getValue());
            spanTag.add(item);
        }
        tag.put(TAG_SPAN_STYLES, spanTag);
        tag.putString(TAG_ANCHOR, this.anchorId);
        tag.putBoolean(TAG_ANCHOR_MIRROR, this.anchorMirror);
        tag.putString(TAG_SWITCH, this.switchId);
        CompoundTag controls = new CompoundTag();
        for (Map.Entry<String, Float> entry : this.controlPositions.entrySet()) {
            controls.putFloat(entry.getKey(), entry.getValue());
        }
        tag.put(TAG_CONTROLS, controls);
        tag.putBoolean(TAG_REMOTE, this.remote);
        ListTag gridsTag = new ListTag();
        for (GridLink grid : this.grids) {
            CompoundTag entry = new CompoundTag();
            entry.putString("local", grid.local().name());
            entry.putString("remote", grid.remote().name());
            entry.putLong("pos", grid.other().asLong());
            entry.putString("track", grid.track());
            entry.putString("group", grid.group());
            entry.putString("local_group", grid.localGroup());
            entry.putString("model", grid.modelId());
            entry.putFloat("t", grid.t());
            entry.putString("in", grid.inGroup());
            entry.putLong("switch", grid.switchPos().asLong());
            entry.putString("out", grid.outGroup());
            entry.putBoolean("mirror", grid.mirror());
            gridsTag.add(entry);
        }
        tag.put(TAG_GRIDS, gridsTag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.poleId = tag.getString(TAG_POLE);
        this.circuitId = tag.getString(TAG_CIRCUIT);
        this.doubleSide = tag.getBoolean(TAG_DOUBLE_SIDE);
        List<String> rods = new ArrayList<>();
        ListTag list = tag.getList(TAG_RODS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            rods.add(list.getCompound(i).getString("id"));
        }
        this.rodIds = List.copyOf(rods);
        this.node = readVec(tag.getCompound(TAG_NODE));
        this.originalNode = readVec(tag.getCompound(TAG_ORIGINAL_NODE));
        this.nodeB = readVec(tag.getCompound(TAG_NODE_B));
        this.originalNodeB = readVec(tag.getCompound(TAG_ORIGINAL_NODE_B));
        this.gaugeScale = tag.contains(TAG_GAUGE_SCALE) ? tag.getFloat(TAG_GAUGE_SCALE) : 1.0F;
        if (this.gaugeScale <= 0.0F) {
            this.gaugeScale = 1.0F;
        }
        this.gaugeScaleB = tag.contains(TAG_GAUGE_SCALE_B) ? tag.getFloat(TAG_GAUGE_SCALE_B) : 1.0F;
        if (this.gaugeScaleB <= 0.0F) {
            this.gaugeScaleB = 1.0F;
        }
        this.railPos = tag.contains(TAG_RAIL) ? BlockPos.of(tag.getLong(TAG_RAIL)) : null;
        this.railPosB = tag.contains(TAG_RAIL_B) ? BlockPos.of(tag.getLong(TAG_RAIL_B)) : null;
        this.catenaryId = tag.getString(TAG_CATENARY);
        this.catenaryIdB = tag.getString(TAG_CATENARY_B);
        this.spanSpecials.clear();
        ListTag spanSpecialsTag = tag.getList(TAG_SPAN_SPECIALS, Tag.TAG_COMPOUND);
        for (int i = 0; i < spanSpecialsTag.size(); i++) {
            CompoundTag item = spanSpecialsTag.getCompound(i);
            List<String> ids = new ArrayList<>();
            ListTag idList = item.getList("ids", Tag.TAG_STRING);
            for (int j = 0; j < idList.size(); j++) {
                ids.add(idList.getString(j));
            }
            this.spanSpecials.put(item.getString("key"), List.copyOf(ids));
        }
        this.spanSpecialOffsets.clear();
        ListTag spanOffsetsTag = tag.getList(TAG_SPAN_SPECIAL_OFFSETS, Tag.TAG_COMPOUND);
        for (int i = 0; i < spanOffsetsTag.size(); i++) {
            CompoundTag item = spanOffsetsTag.getCompound(i);
            this.spanSpecialOffsets
                    .computeIfAbsent(item.getString("key"), key -> new HashMap<>())
                    .put(item.getString("id"),
                            new Vec3(item.getDouble("x"), item.getDouble("y"), item.getDouble("z")));
        }
        this.links.clear();
        ListTag linksTag = tag.getList(TAG_LINKS, Tag.TAG_COMPOUND);
        for (int i = 0; i < linksTag.size(); i++) {
            CompoundTag entry = linksTag.getCompound(i);
            this.links.add(new Link(BlockPos.of(entry.getLong("pos")),
                    port(entry.getString("local")), port(entry.getString("remote")),
                    entry.getString("track"), entry.getString("group"),
                    entry.getString("local_group")));
        }
        if (this.links.isEmpty()) {
            // Older saves stored the far pole only; both endpoints were arms.
            ListTag legacy = tag.getList(TAG_LINKS, Tag.TAG_LONG);
            for (int i = 0; i < legacy.size(); i++) {
                if (legacy.get(i) instanceof LongTag link) {
                    this.links.add(new Link(BlockPos.of(link.getAsLong()), WirePort.ARM, WirePort.ARM));
                }
            }
        }
        this.spanStyles.clear();
        ListTag spanTag = tag.getList(TAG_SPAN_STYLES, Tag.TAG_COMPOUND);
        for (int i = 0; i < spanTag.size(); i++) {
            CompoundTag entry = spanTag.getCompound(i);
            this.spanStyles.put(entry.getLong("pos"), entry.getString("style"));
        }
        this.anchorId = tag.contains(TAG_ANCHOR) ? tag.getString(TAG_ANCHOR) : "";
        this.anchorMirror = tag.contains(TAG_ANCHOR_MIRROR) && tag.getBoolean(TAG_ANCHOR_MIRROR);
        this.switchId = tag.contains(TAG_SWITCH) ? tag.getString(TAG_SWITCH) : "";
        this.controlPositions.clear();
        CompoundTag controls = tag.getCompound(TAG_CONTROLS);
        for (String key : controls.getAllKeys()) {
            this.controlPositions.put(key.toLowerCase(Locale.ROOT),
                    Math.max(0.0F, Math.min(1.0F, controls.getFloat(key))));
        }
        this.remote = tag.contains(TAG_REMOTE) && tag.getBoolean(TAG_REMOTE);
        this.grids.clear();
        ListTag gridsTag = tag.getList(TAG_GRIDS, Tag.TAG_COMPOUND);
        for (int i = 0; i < gridsTag.size(); i++) {
            CompoundTag entry = gridsTag.getCompound(i);
            this.grids.add(new GridLink(port(entry.getString("local")),
                    port(entry.getString("remote")), BlockPos.of(entry.getLong("pos")),
                    entry.getString("track"), entry.getString("group"),
                    entry.getString("local_group"), entry.getString("model"),
                    entry.getFloat("t"), entry.getString("in"),
                    BlockPos.of(entry.getLong("switch")), entry.getString("out"),
                    entry.getBoolean("mirror")));
        }
    }

    private static WirePort port(String name) {
        for (WirePort port : WirePort.values()) {
            if (port.name().equals(name)) {
                return port;
            }
        }
        return WirePort.ARM;
    }

    private static CompoundTag writeVec(Vec3 vec) {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("x", vec.x);
        tag.putDouble("y", vec.y);
        tag.putDouble("z", vec.z);
        return tag;
    }

    private static Vec3 readVec(CompoundTag tag) {
        return new Vec3(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z"));
    }
}
