package com.xoao.electricage.support;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.catenary.CatenaryRegistry;
import com.xoao.electricage.frame.FrameNodes;
import com.xoao.electricage.frame.FramePoleBlockEntity;
import com.xoao.electricage.frame.FrameTrackData;
import com.xoao.electricage.item.CatenaryWrenchItem;
import com.xoao.electricage.item.WrenchSettings;

/**
 * Manual node-to-node wiring.
 *
 * <p>Every placed pole exposes two wire nodes: the registration arm's
 * {@code pose} ({@link WirePort#ARM}) and the circuit's {@code pose}
 * ({@link WirePort#CIRCUIT}). Right clicking one node with the pole tool selects
 * it, right clicking a second one connects the two ports. Links are stored on
 * both block entities, so one node can carry any number of connections and
 * everything is synced to the client through the normal block-entity update
 * packet.</p>
 */
public final class WireLinks {
    private static final double PICK_RADIUS = 0.8D;
    /**
     * Block-entity scan box around a point a few blocks ahead of the eye. It
     * has to be generous in Y: the arm tip is within reach of the crosshair
     * while the pole's block entity sits a whole mast below it.
     */
    private static final int SCAN_RADIUS = 24;
    private static final double SCAN_AHEAD = 8.0D;
    /** Selected node per player and side; the client copy only drives the highlight. */
    private static final Map<PlayerKey, Node> SELECTED = new HashMap<>();
    /** Guards against a single right click being delivered more than once per side. */
    private static final Map<PlayerKey, RecentClick> LAST_CLICK = new HashMap<>();
    /** Duplicate deliveries of one click land in the same or next tick. */
    private static final long CLICK_COOLDOWN = 2L;

    /**
     * One wire node: a placed pole's port, or a soft cross-span node identified
     * by its column position plus the track row name.
     */
    public record Node(BlockPos pos, WirePort port, String track, String group) {
        public Node {
            track = track == null ? "" : track;
            group = group == null ? "" : group;
        }

        public Node(BlockPos pos, WirePort port) {
            this(pos, port, "", "");
        }

        public Node(BlockPos pos, WirePort port, String track) {
            this(pos, port, track, "");
        }

        public Node(SupportPoleBlockEntity pole, WirePort port) {
            this(pole.getBlockPos(), port, "", "");
        }

        /** True for a soft cross-span node rather than a support pole port. */
        public boolean isFrame() {
            return !this.track.isEmpty();
        }
    }

    /**
     * In single player the client and the integrated server share this JVM, so
     * the state must be split per logical side; otherwise the server click would
     * see the selection the client just made and toggle it right back off.
     */
    private record PlayerKey(UUID player, boolean client) {
    }

    private record RecentClick(long tick, BlockPos pos, WirePort port, String track, String group) {
    }

    private static PlayerKey key(Player player) {
        return new PlayerKey(player.getUUID(), player.level().isClientSide);
    }

    private static PlayerKey key(Player player, Level level) {
        return new PlayerKey(player.getUUID(), level.isClientSide);
    }

    private WireLinks() {
    }

    /** Node currently selected by this player, or {@code null}. */
    public static Node selected(Player player) {
        return player == null ? null : SELECTED.get(key(player));
    }

    /**
     * Nearest wire node under the player's crosshair.
     *
     * @param maxAlong how far along the look ray a node may be
     */
    public static Node pick(Level level, Player player, double maxAlong) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        BlockPos center = BlockPos.containing(eye.add(look.scale(SCAN_AHEAD)));
        Node best = null;
        double bestAlong = maxAlong;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -SCAN_RADIUS; dx <= SCAN_RADIUS; dx++) {
            for (int dy = -SCAN_RADIUS; dy <= SCAN_RADIUS; dy++) {
                for (int dz = -SCAN_RADIUS; dz <= SCAN_RADIUS; dz++) {
                    cursor.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    BlockEntity blockEntity = level.getBlockEntity(cursor);
                    if (blockEntity instanceof SupportPoleBlockEntity pole) {
                        Node hit = pick(pole, eye, look, maxAlong, bestAlong);
                        if (hit != null) {
                            bestAlong = along(point(pole, hit.port(), hit.group()), eye, look);
                            best = hit;
                        }
                    } else if (blockEntity instanceof FramePoleBlockEntity frame) {
                        Node hit = pickFrame(level, frame, eye, look, maxAlong, bestAlong);
                        if (hit != null) {
                            Vec3 at = FrameNodes.point(level, hit.pos(), hit.track(), hit.group());
                            if (at != null) {
                                bestAlong = along(at, eye, look);
                                best = hit;
                            }
                        }
                    }
                }
            }
        }
        return best;
    }

    /**
     * Same test as {@link #pick(Level, Player, double)} but against an already
     * collected pole list; used every frame for the hover highlight.
     */
    public static Node pick(Iterable<SupportPoleBlockEntity> poles, Vec3 eye, Vec3 look, double maxAlong) {
        Node best = null;
        double bestAlong = maxAlong;
        for (SupportPoleBlockEntity pole : poles) {
            Node hit = pick(pole, eye, look, maxAlong, bestAlong);
            if (hit != null) {
                bestAlong = along(point(pole, hit.port(), hit.group()), eye, look);
                best = hit;
            }
        }
        return best;
    }

    /**
     * Both exposed nodes of one pole, nearest first.
     *
     * @return the nearer node when one is under the ray, otherwise {@code null}
     */
    private static Node pick(SupportPoleBlockEntity pole, Vec3 eye, Vec3 look,
                             double maxAlong, double bestAlong) {
        Node hit = null;
        double hitAlong = Double.MAX_VALUE;
        SupportNodes.Mount anchor = SupportNodes.anchorMount(pole);
        if (anchor != null) {
            double along = along(anchor.pose(), eye, look);
            if (along >= 0.0D && along <= maxAlong && along < bestAlong && along < hitAlong) {
                hit = new Node(pole, WirePort.ANCHOR);
                hitAlong = along;
            }
        }
        for (int side = 0; side < pole.sideCount(); side++) {
            SupportNodes.Mount arm = SupportNodes.mount(pole, side);
            if (arm != null) {
                // A rod with pose1..N (switch pole) exposes every contact point;
                // a regular rod has one plain pose.
                for (String group : SupportNodes.contactGroups(pole, side)) {
                    Vec3 point = group.isEmpty() ? arm.pose()
                            : SupportNodes.rodPoint(pole, side, group);
                    if (point == null) {
                        continue;
                    }
                    double along = along(point, eye, look);
                    if (along >= 0.0D && along <= maxAlong && along < bestAlong && along < hitAlong) {
                        hit = new Node(pole.getBlockPos(), WirePort.arm(side), "", group);
                        hitAlong = along;
                    }
                }
            }
            SupportNodes.Mount circuit = SupportNodes.circuitMount(pole, side);
            if (circuit != null) {
                double along = along(circuit.pose(), eye, look);
                if (along >= 0.0D && along <= maxAlong && along < bestAlong && along < hitAlong) {
                    hit = new Node(pole, WirePort.circuit(side));
                    hitAlong = along;
                }
            }
        }
        return hit;
    }

    /** Distance along the look ray of a node under it, or a negative value. */
    private static double along(Vec3 point, Vec3 eye, Vec3 look) {
        Vec3 to = point.subtract(eye);
        double along = to.dot(look);
        if (along < 0.3D) {
            return -1.0D;
        }
        if (to.subtract(look.scale(along)).length() > PICK_RADIUS) {
            return -1.0D;
        }
        return along;
    }

    /**
     * Nearest exposed frame node of the given columns, for the wiring overlay
     * and the click path. Only the left column of a span owns its nodes.
     */
    public static Node pickFrame(Level level, Iterable<FramePoleBlockEntity> columns,
                                 Vec3 eye, Vec3 look, double maxAlong) {
        Node best = null;
        double limit = maxAlong;
        for (FramePoleBlockEntity column : columns) {
            if (column == null || column.isRemoved()) {
                continue;
            }
            Node hit = pickFrame(level, column, eye, look, maxAlong, limit);
            if (hit != null) {
                Vec3 at = FrameNodes.point(level, hit.pos(), hit.track(), hit.group());
                if (at != null) {
                    limit = along(at, eye, look);
                    best = hit;
                }
            }
        }
        return best;
    }

    /**
     * Node of one span under the crosshair. Only the left column of a span owns
     * its nodes, so each node is exposed once.
     */
    private static Node pickFrame(Level level, FramePoleBlockEntity frame, Vec3 eye, Vec3 look,
                                  double maxAlong, double bestAlong) {
        if (frame.right()) {
            return null;
        }
        Node best = null;
        double limit = bestAlong;
        BlockPos pos = frame.getBlockPos();
        for (FrameTrackData track : frame.tracks()) {
            for (FrameNodes.Port port : FrameNodes.ports(level, pos, track.name())) {
                double along = along(port.point(), eye, look);
                if (along >= 0.0D && along <= maxAlong && along < limit) {
                    limit = along;
                    best = new Node(pos, WirePort.ARM, track.name(), port.group());
                }
            }
        }
        return best;
    }

    /** World position of one exposed port (plain pose of that port). */
    public static Vec3 point(SupportPoleBlockEntity pole, WirePort port) {
        return point(pole, port, "");
    }

    /** World position of one exposed port group; {@code ""} uses the plain pose. */
    public static Vec3 point(SupportPoleBlockEntity pole, WirePort port, String group) {
        SupportNodes.Mount mount = SupportNodes.mount(pole, port);
        if (mount == null) {
            return null;
        }
        if (group == null || group.isEmpty()) {
            return mount.pose();
        }
        Vec3 point = SupportNodes.rodPoint(pole, port.side(), group);
        return point == null ? mount.pose() : point;
    }

    /**
     * Node of the pole occupying {@code pos} (or the block just above/below it),
     * so right clicking the column itself selects its free port even when the
     * crosshair is not close enough to the thin arm tip.
     */
    public static Node pickPoleBlock(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return null;
        }
        for (BlockPos probe : new BlockPos[]{pos, pos.above(), pos.below()}) {
            if (level.getBlockEntity(probe) instanceof SupportPoleBlockEntity pole) {
                for (int side = 0; side < pole.sideCount(); side++) {
                    java.util.List<String> groups = SupportNodes.contactGroups(pole, side);
                    if (!groups.isEmpty()) {
                        return new Node(pole.getBlockPos(), WirePort.arm(side), "", groups.get(0));
                    }
                }
                for (int side = 0; side < pole.sideCount(); side++) {
                    if (SupportNodes.circuitMount(pole, side) != null) {
                        return new Node(pole, WirePort.circuit(side));
                    }
                }
                if (SupportNodes.anchorMount(pole) != null) {
                    return new Node(pole, WirePort.ANCHOR);
                }
            }
        }
        return null;
    }

    /**
     * Applies the two-click gesture. The first click selects a node, the second
     * one wires the two ports together (or removes an existing connection).
     *
     * @return always {@code true}; the caller should consume the interaction
     */
    public static boolean click(Level level, Player player, Node node) {
        if (node == null) {
            return true;
        }
        BlockPos pos = node.pos();
        WirePort port = node.port();
        PlayerKey owner = key(player, level);
        long now = level.getGameTime();
        RecentClick last = LAST_CLICK.get(owner);
        if (last != null && last.pos().equals(pos) && last.port() == port
                && last.track().equals(node.track()) && last.group().equals(node.group())
                && now - last.tick() <= CLICK_COOLDOWN) {
            // One right click can reach us twice (use + useOn) and sometimes in
            // consecutive ticks; a short window on the same node dedupes it
            // without blocking a deliberate second click on another node.
            return true;
        }
        LAST_CLICK.put(owner, new RecentClick(now, pos, port, node.track(), node.group()));
        Node first = SELECTED.get(owner);
        if (first == null) {
            SELECTED.put(owner, node);
            message(player, level, "已选择节点，右键另一个节点连线");
            return true;
        }
        if (first.equals(node)) {
            SELECTED.remove(owner);
            message(player, level, "已取消选择");
            return true;
        }
        SELECTED.remove(owner);
        if (level.isClientSide) {
            return true;
        }
        if (first.isFrame() || node.isFrame()) {
            if (first.isFrame() && node.isFrame()) {
                if (!(level.getBlockEntity(first.pos()) instanceof FramePoleBlockEntity a)
                        || !(level.getBlockEntity(node.pos()) instanceof FramePoleBlockEntity b)) {
                    message(player, level, "节点所在跨已不存在");
                    return true;
                }
                FramePoleBlockEntity.FrameLink link = new FramePoleBlockEntity.FrameLink(
                        node.pos(), node.track(), node.group(), first.track(), first.group(),
                        first.port(), node.port());
                if (a.isWireLinked(link)) {
                    a.removeWireLink(node.pos(), node.track(), node.group(), first.track(),
                            first.group(), first.port(), node.port());
                    b.removeWireLink(first.pos(), first.track(), first.group(), node.track(),
                            node.group(), node.port(), first.port());
                    message(player, level, "已移除连线");
                } else {
                    a.addWireLink(node.pos(), node.track(), node.group(), first.track(),
                            first.group(), first.port(), node.port());
                    b.addWireLink(first.pos(), first.track(), first.group(), node.track(),
                            node.group(), node.port(), first.port());
                    message(player, level, "已连线，可继续连接其它节点");
                }
                return true;
            }
            Node poleSide = first.isFrame() ? node : first;
            Node frameSide = first.isFrame() ? first : node;
            if (!(level.getBlockEntity(poleSide.pos()) instanceof SupportPoleBlockEntity pole)) {
                message(player, level, "架线杆已不存在");
                return true;
            }
            SupportPoleBlockEntity.Link link = new SupportPoleBlockEntity.Link(
                    frameSide.pos(), poleSide.port(), frameSide.port(), frameSide.track(),
                    frameSide.group(), poleSide.group());
            if (pole.isLinked(link)) {
                pole.removeLink(frameSide.pos(), poleSide.port(), frameSide.port(), frameSide.track(),
                        frameSide.group(), poleSide.group());
                message(player, level, "已移除连线");
            } else {
                pole.addLink(frameSide.pos(), poleSide.port(), frameSide.port(), frameSide.track(),
                        frameSide.group(), poleSide.group());
                applySpanStyle(player, pole, frameSide.pos(), frameSide.track(), frameSide.group());
                message(player, level, "已连线，可继续连接其它节点");
            }
            return true;
        }
        if (!(level.getBlockEntity(first.pos()) instanceof SupportPoleBlockEntity from)) {
            message(player, level, "第一个节点已不存在");
            return true;
        }
        if (!(level.getBlockEntity(pos) instanceof SupportPoleBlockEntity to)) {
            message(player, level, "第二个节点已不存在");
            return true;
        }
        if (from.isLinked(new SupportPoleBlockEntity.Link(pos, first.port(), port, "",
                node.group(), first.group()))) {
            from.removeLink(pos, first.port(), port, "", node.group(), first.group());
            to.removeLink(first.pos(), port, first.port(), "", first.group(), node.group());
            message(player, level, "已移除连线");
        } else {
            from.addLink(pos, first.port(), port, "", node.group(), first.group());
            to.addLink(first.pos(), port, first.port(), "", first.group(), node.group());
            applySpanStyle(player, from, to.getBlockPos(), "", node.group());
            applySpanStyle(player, to, from.getBlockPos(), "", first.group());
            message(player, level, "已连线，可继续连接其它节点");
        }
        return true;
    }

    /**
     * Copies the wrench's current wire style onto the span that was just
     * wired. Each span keeps its own style, so wiring one span no longer
     * repaints every span of the same laid track segment.
     */
    private static void applySpanStyle(Player player, SupportPoleBlockEntity pole,
                                       BlockPos other, String track, String group) {
        if (player.level().isClientSide) {
            return;
        }
        WrenchSettings settings = wrenchSettings(player);
        if (settings == null) {
            IRElectricAge.LOGGER.info("[wrench] span style skipped: no wrench in hand");
            return;
        }
        String style = settings.catenaryId();
        if (style.isEmpty()) {
            style = CatenaryRegistry.defaultId();
        }
        IRElectricAge.LOGGER.info("[wrench] span style {} at {}", style, other);
        pole.setSpanStyle(other, style);
        // The enabled add-on structures travel with the wrench settings but are
        // stored per span (track + exposed group included), so other spans of
        // the same pole stay untouched.
        pole.setSpanSpecials(other, track, group, settings.specials());
    }

    private static WrenchSettings wrenchSettings(Player player) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.getItem() instanceof CatenaryWrenchItem) {
                return WrenchSettings.read(stack);
            }
        }
        return null;
    }

    private static void message(Player player, Level level, String text) {
        if (!level.isClientSide) {
            player.displayClientMessage(Component.literal(text), true);
        }
    }
}
