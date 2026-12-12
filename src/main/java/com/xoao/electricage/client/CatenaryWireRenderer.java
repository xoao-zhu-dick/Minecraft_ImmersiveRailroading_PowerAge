package com.xoao.electricage.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.catenary.CatenaryRegistry;
import com.xoao.electricage.catenary.CatenaryType;
import com.xoao.electricage.frame.FrameNodes;
import com.xoao.electricage.frame.FramePoleBlockEntity;
import com.xoao.electricage.frame.FrameTrackData;
import com.xoao.electricage.item.CatenaryWrenchItem;
import com.xoao.electricage.item.GripItem;
import com.xoao.electricage.item.SpecialMovePayload;
import com.xoao.electricage.support.AddonSelection;
import com.xoao.electricage.support.JumperGrid;
import com.xoao.electricage.support.JumperTarget;
import com.xoao.electricage.support.SupportCategory;
import com.xoao.electricage.support.SupportNodes;
import com.xoao.electricage.support.SupportPack;
import com.xoao.electricage.support.SupportPoleBlockEntity;
import com.xoao.electricage.support.SupportRegistry;
import com.xoao.electricage.support.SupportType;
import com.xoao.electricage.support.WireLinks;
import com.xoao.electricage.support.WirePort;
import com.xoao.electricage.track.TrackMarker;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * Draws the manually wired catenary between support poles.
 *
 * <p>Each pole shows a small 0.25 block node frame at its registration arm's
 * {@code pose} and, when it carries a circuit, at the circuit's {@code pose}.
 * A link draws the rigid contact wire at {@code pose} and the messenger wire
 * above it, which sags like a real catenary. A row of droppers hangs
 * perpendicular between the two wires. A link whose track uses a sagging
 * catenary style ("软垂线") is drawn as one clearly drooping soft wire instead.
 * A link that touches a circuit port is drawn as one plain cable.</p>
 */
@EventBusSubscriber(modid = IRElectricAge.MODID, value = Dist.CLIENT)
public final class CatenaryWireRenderer {
    private static final double VIEW_DISTANCE_SQ = 160.0D * 160.0D;
    /** Node frame size / edge thickness, in blocks. */
    private static final double NODE_SIZE = 0.25D;
    private static final double NODE_EDGE_RADIUS = 0.012D;
    private static final double WIRE_RADIUS = 0.022D;
    /** Jumper cable between the clamp terminal and the switch is thinner. */
    private static final double JUMPER_RADIUS = 0.0035D;
    private static final double DROPPER_RADIUS = 0.012D;
    /** Distance between two droppers, in blocks. */
    private static final double DROPPER_SPACING = 2.5D;
    /** Messenger sag of the standard catenary, as a fraction of the span. */
    private static final double SAG_RATIO = 0.0075D;
    private static final double SAG_MIN = 0.05D;
    private static final double SAG_MAX = 0.8D;
    private static final int SAG_SEGMENTS = 12;
    /** A soft wire ("软垂线") droops much further than a standard catenary. */
    private static final double SOFT_SAG_RATIO = 0.05D;
    private static final double SOFT_SAG_MIN = 0.4D;
    /** Long spans keep the 5% ratio instead of flattening out at a low cap. */
    private static final double SOFT_SAG_MAX = 5.0D;
    private static final int SOFT_SAG_SEGMENTS = 18;
    /** Crosshair distance used for the node hover highlight. */
    private static final double HOVER_DISTANCE = 8.0D;

    private static final float[] NODE_COLOR = {1.0F, 0.82F, 0.25F};
    private static final float[] NODE_HOVER = {0.52F, 0.40F, 0.12F};
    private static final float[] NODE_SELECTED = {0.35F, 1.0F, 0.5F};
    private static final float[] CONTACT_COLOR = {0.15F, 0.15F, 0.15F};
    private static final float[] MESSENGER_COLOR = {0.33F, 0.33F, 0.36F};
    private static final float[] SPECIAL_BOX = {0.35F, 0.85F, 1.0F};
    private static final float[] SPECIAL_HOVER = {0.35F, 1.0F, 0.5F};
    /** Switch out terminals exposed while the jumper tool is held. */
    private static final float[] OUT_COLOR = {0.35F, 0.85F, 1.0F};
    private static final float[] OUT_MATCH = {1.0F, 0.8F, 0.25F};
    private static final float[] OUT_LINKED = {0.35F, 1.0F, 0.5F};
    private static final float[] OUT_HOVER = {1.0F, 1.0F, 0.85F};
    private static final float[] OUT_SELECTED = {1.0F, 0.45F, 1.0F};

    /** Manual drag of one add-on structure; checked every frame while the wrench is held. */
    private static BlockPos dragPos;
    private static BlockPos dragSpan;
    private static String dragTrack = "";
    private static String dragGroup = "";
    private static String dragId = "";
    private static Vec3 dragOffset = Vec3.ZERO;
    private static Vec3 dragAxis = Vec3.ZERO;
    private static double dragMouseX;
    private static double dragMouseY;
    private static double dragDistance = 4.0D;
    private static boolean leftDown;
    private static long lastOffsetSent;
    /** Structure under the crosshair, kept for the next frame's drag start. */
    private static BlockPos hoverPos;
    private static BlockPos hoverSpan;
    private static String hoverTrack = "";
    private static String hoverGroup = "";
    private static String hoverId = "";
    private static Vec3 hoverOffset = Vec3.ZERO;
    private static Vec3 hoverAxis = Vec3.ZERO;
    private static double hoverAlong = 4.0D;
    private static double hoverDistance = Double.MAX_VALUE;

    private CatenaryWireRenderer() {
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Level level = minecraft.level;
        if (level == null) {
            return;
        }
        List<SupportPoleBlockEntity> poles = SupportPoleRenderer.poles();
        List<FramePoleBlockEntity> columns = FrameColumnRenderer.columns();
        if (poles.isEmpty() && columns.isEmpty()) {
            return;
        }
        Vec3 camera = event.getCamera().getPosition();
        Map<BlockPos, SupportPoleBlockEntity> byPos = new HashMap<>();
        for (SupportPoleBlockEntity pole : poles) {
            byPos.put(pole.getBlockPos(), pole);
        }
        WireLinks.Node selected = WireLinks.selected(minecraft.player);
        // Node frames are a wiring aid: only visible while the wiring tool is held.
        boolean holdingTool = minecraft.player != null
                && (minecraft.player.getMainHandItem().getItem() instanceof CatenaryWrenchItem
                || minecraft.player.getOffhandItem().getItem() instanceof CatenaryWrenchItem);
        Vec3 aimEye = holdingTool ? minecraft.player.getEyePosition() : null;
        Vec3 aimLook = holdingTool ? minecraft.player.getLookAngle() : null;
        // 跳线工具在手时把开关的 out 端子暴露出来，已接线的显示绿色。
        boolean holdingGrip = minecraft.player != null
                && (minecraft.player.getMainHandItem().getItem() instanceof GripItem
                || minecraft.player.getOffhandItem().getItem() instanceof GripItem);
        Vec3 gripEye = holdingGrip ? minecraft.player.getEyePosition() : null;
        Vec3 gripLook = holdingGrip ? minecraft.player.getLookAngle() : null;
        // Start/continue a drag with last frame's hover before clearing it.
        handleSpecialDrag(minecraft, holdingTool);
        hoverPos = null;
        hoverId = "";
        hoverDistance = Double.MAX_VALUE;
        WireLinks.Node hovered = null;
        if (holdingTool) {
            Vec3 eye = minecraft.player.getEyePosition();
            Vec3 look = minecraft.player.getLookAngle();
            hovered = WireLinks.pick(poles, eye, look, HOVER_DISTANCE);
            WireLinks.Node frameHovered = WireLinks.pickFrame(level, columns, eye, look, HOVER_DISTANCE);
            if (frameHovered != null) {
                hovered = frameHovered;
            }
        }

        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();

        for (SupportPoleBlockEntity pole : poles) {
            int sides = pole.sideCount();
            SupportNodes.Mount[] mounts = new SupportNodes.Mount[sides];
            SupportNodes.Mount[] circuits = new SupportNodes.Mount[sides];
            SupportNodes.Mount anchor = SupportNodes.anchorMount(pole);
            Vec3 anchorPose = anchor == null ? null : anchor.pose();
            boolean near = false;
            for (int side = 0; side < sides; side++) {
                mounts[side] = SupportNodes.mount(pole, side);
                circuits[side] = SupportNodes.circuitMount(pole, side);
                Vec3 pose = mounts[side] == null ? null : mounts[side].pose();
                Vec3 circuitPose = circuits[side] == null ? null : circuits[side].pose();
                if ((pose != null && pose.distanceToSqr(camera) <= VIEW_DISTANCE_SQ)
                        || (circuitPose != null && circuitPose.distanceToSqr(camera) <= VIEW_DISTANCE_SQ)
                        || (anchorPose != null && anchorPose.distanceToSqr(camera) <= VIEW_DISTANCE_SQ)) {
                    near = true;
                }
            }
            if (!near) {
                continue;
            }
            if (holdingTool) {
                VertexConsumer consumer = quads(buffers);
                for (int side = 0; side < sides; side++) {
                    if (mounts[side] != null) {
                        for (String group : SupportNodes.contactGroups(pole, side)) {
                            Vec3 point = group.isEmpty() ? mounts[side].pose()
                                    : SupportNodes.rodPoint(pole, side, group);
                            if (point != null) {
                                drawNode(poseStack, consumer, point,
                                        color(pole, WirePort.arm(side), group, selected, hovered));
                            }
                        }
                    }
                    if (circuits[side] != null) {
                        drawNode(poseStack, consumer, circuits[side].pose(),
                                color(pole, WirePort.circuit(side), "", selected, hovered));
                    }
                }
                if (anchor != null) {
                    drawNode(poseStack, consumer, anchor.pose(),
                            color(pole, WirePort.ANCHOR, "", selected, hovered));
                }
            }
            for (SupportPoleBlockEntity.Link link : pole.links()) {
                boolean frameEnd = !link.track().isEmpty();
                // Links between two poles are stored on both pairs; a frame
                // node only keeps its copy on the pole that was wired to it.
                if (!frameEnd && !first(pole, link)) {
                    continue;
                }
                SupportPoleBlockEntity other = frameEnd ? null : byPos.get(link.pos());
                if (!frameEnd && other == null) {
                    continue;
                }
                // A node whose only port is hpose is a messenger node: both ends
                // of the link must then use their messenger points as well.
                boolean messengerLink = frameEnd && isMessenger(link.group());
                Vec3 from;
                Vec3 to;
                if (messengerLink) {
                    SupportNodes.Mount mount = SupportNodes.mount(pole, link.local());
                    from = mount == null ? null
                            : SupportNodes.hpose(pole, link.local(), link.localGroup());
                    to = FrameNodes.messengerOf(level, link.pos(), link.track(), link.group());
                } else {
                    from = WireLinks.point(pole, link.local(), link.localGroup());
                    to = frameEnd
                            ? FrameNodes.point(level, link.pos(), link.track(), link.group())
                            : WireLinks.point(other, link.remote(), link.group());
                }
                if (from == null || to == null) {
                    continue;
                }
                if (messengerLink) {
                    drawTube(poseStack, quads(buffers), from, to, WIRE_RADIUS,
                            CONTACT_COLOR[0], CONTACT_COLOR[1], CONTACT_COLOR[2]);
                    continue;
                }
                boolean contactLink = link.local().isContact() && link.remote().isContact();
                // Styles are stored per span when the span was wired, so only
                // that span follows the wrench choice.
                CatenaryType localStyle = catenaryOf(pole, link.pos());
                CatenaryType otherStyle = frameEnd ? null : catenaryOf(other, pole.getBlockPos());
                CatenaryType spanStyle = localStyle != null ? localStyle : otherStyle;
                // Only a style that names a component gets the extra detail;
                // the plain styles keep the built in catenary untouched.
                com.xoao.electricage.catenary.CatenaryComponents.Component component =
                        spanStyle == null ? null
                                : com.xoao.electricage.catenary.CatenaryComponents.get(spanStyle.component());
                boolean sagging = isSagging(localStyle) || isSagging(otherStyle);
                boolean straight = isStraight(localStyle) || isStraight(otherStyle);
                // A tight messenger runs perfectly straight: no gravity sag at
                // all, unlike the soft style above.
                if (contactLink && straight) {
                    String tightModel = softWireModel();
                    if (tightModel != null) {
                        drawWireChain(poseStack, buffers, tightModel, from, to);
                    } else {
                        drawTube(poseStack, quads(buffers), from, to, WIRE_RADIUS,
                                CONTACT_COLOR[0], CONTACT_COLOR[1], CONTACT_COLOR[2]);
                    }
                    continue;
                }
                // Only the "刚性接触网" style is built from the pack's rigid wire
                // models. The standard soft catenary keeps its messenger and
                // droppers, and the soft style keeps the procedural slack wire.
                if (contactLink && !sagging) {
                    boolean rigid = (localStyle != null && localStyle.rigid())
                            || (otherStyle != null && otherStyle.rigid());
                    String wireModel = rigid ? contactWireModel() : null;
                    if (wireModel != null) {
                        drawRigidSpan(poseStack, buffers, wireModel, from, to);
                        continue;
                    }
                    if (rigid) {
                        warnMissingWireModel();
                    }
                }
                // Soft wires and the return conductor are slack. A pack model
                // flagged "soft": true may replace the built in tube, but it is
                // optional: without one the procedural wire is drawn.
                if (!contactLink || sagging) {
                    String softModel = softWireModel();
                    if (softModel != null) {
                        drawSaggingChain(poseStack, buffers, softModel, from, to,
                                SOFT_SAG_RATIO, SOFT_SAG_MIN, SOFT_SAG_MAX);
                        continue;
                    }
                    drawSaggingWire(poseStack, quads(buffers), from, to);
                    continue;
                }
                VertexConsumer consumer = quads(buffers);
                // 组件可以替换接触线（wire）；没有组件时保持原来的管状接触线。
                com.xoao.electricage.catenary.CatenaryComponents.Component wireComponent =
                        component != null && "wire".equals(component.replace()) ? component : null;
                if (wireComponent != null) {
                    drawWireChain(poseStack, buffers, wireComponent.model(), from, to);
                } else {
                    drawTube(poseStack, consumer, from, to, WIRE_RADIUS,
                            CONTACT_COLOR[0], CONTACT_COLOR[1], CONTACT_COLOR[2]);
                }
                SupportNodes.Mount mount = SupportNodes.mount(pole, link.local());
                // The contact port is what the wrench exposes; the messenger
                // still follows the matching hpose group of each side. A link
                // that ends on the anchor keeps the anchor's own hpose instead
                // of borrowing the pole's registration-arm point.
                Vec3 otherHpose = frameEnd
                        ? FrameNodes.messengerPoint(level, link.pos(), link.track(), link.group())
                        : SupportNodes.hpose(other, link.remote(), link.group());
                if (mount != null && otherHpose != null) {
                    Vec3 fromHpose = SupportNodes.hpose(pole, link.local(), link.localGroup());
                    String messengerModel = messengerWireModel();
                    if (messengerModel != null) {
                        drawSaggingChain(poseStack, buffers, messengerModel,
                                fromHpose, otherHpose,
                                SAG_RATIO, SAG_MIN, SAG_MAX);
                    } else {
                        drawMessenger(poseStack, buffers, component, fromHpose, otherHpose, from, to);
                    }
                }
                // 打勾的可添加结构：每个跨度单独一份，可用扳手右键拖动微调。
                for (String specialId : pole.spanSpecials(link.pos(), link.track(), link.group())) {
                    com.xoao.electricage.catenary.CatenaryComponents.Component special =
                            com.xoao.electricage.catenary.CatenaryComponents.get(specialId);
                    if (special == null || !"wire".equals(special.special())) {
                        continue;
                    }
                    double t = specialT(special.distance(), from.distanceTo(to));
                    boolean dragging = pole.getBlockPos().equals(dragPos)
                            && link.pos().equals(dragSpan)
                            && link.track().equals(dragTrack)
                            && link.group().equals(dragGroup)
                            && specialId.equals(dragId);
                    Vec3 offset = dragging ? dragOffset
                            : pole.specialOffset(link.pos(), link.track(), link.group(), specialId);
                    Vec3 point = lerp(from, to, t).add(offset);
                    boolean hot = false;
                    if (aimEye != null) {
                        double along = point.subtract(aimEye).dot(aimLook);
                        if (along > 0.0D && along < 8.0D) {
                            Vec3 closest = aimEye.add(aimLook.scale(along));
                            double distance = closest.distanceTo(point);
                            if (distance < 0.45D && distance < hoverDistance) {
                                hoverDistance = distance;
                                hoverPos = pole.getBlockPos();
                                hoverSpan = link.pos();
                                hoverTrack = link.track();
                                hoverGroup = link.group();
                                hoverId = specialId;
                                hoverOffset = offset;
                                hoverAxis = to.subtract(from).normalize();
                                hoverAlong = along;
                                hot = true;
                            }
                        }
                    }
                    drawSpecial(poseStack, buffers, special, point, from, to);
                    if (holdingTool) {
                        // 扳手在手时把这个结构框起来，左键拖动改变位置。
                        drawSpecialBox(poseStack, buffers, special, point, from, to,
                                hot ? SPECIAL_HOVER : SPECIAL_BOX);
                    }
                }
            }
            drawGrids(poseStack, buffers, level, pole, byPos);
        }
        for (FramePoleBlockEntity column : columns) {
            if (column.right() || column.isRemoved()) {
                continue;
            }
            for (FramePoleBlockEntity.FrameLink link : column.wireLinks()) {
                if (!frameFirst(column, link)) {
                    continue;
                }
                boolean messengerLink = isMessenger(link.localGroup()) || isMessenger(link.group());
                Vec3 from;
                Vec3 to;
                if (messengerLink) {
                    from = FrameNodes.messengerOf(level, column.getBlockPos(),
                            link.localTrack(), link.localGroup());
                    to = FrameNodes.messengerOf(level, link.pos(), link.track(), link.group());
                } else {
                    from = FrameNodes.point(level, column.getBlockPos(), link.localTrack(),
                            link.localGroup());
                    to = FrameNodes.point(level, link.pos(), link.track(), link.group());
                }
                if (from == null || to == null) {
                    continue;
                }
                VertexConsumer consumer = quads(buffers);
                drawTube(poseStack, consumer, from, to, WIRE_RADIUS,
                        CONTACT_COLOR[0], CONTACT_COLOR[1], CONTACT_COLOR[2]);
                if (messengerLink) {
                    continue;
                }
                Vec3 fromH = FrameNodes.messengerPoint(level, column.getBlockPos(),
                        link.localTrack(), link.localGroup());
                Vec3 toH = FrameNodes.messengerPoint(level, link.pos(), link.track(), link.group());
                if (fromH != null && toH != null) {
                    drawMessenger(poseStack, buffers, null, fromH, toH, from, to);
                }
            }
        }
        if (holdingTool) {
            VertexConsumer consumer = quads(buffers);
            for (FramePoleBlockEntity column : columns) {
                if (column.right() || column.isRemoved()) {
                    continue;
                }
                BlockPos pos = column.getBlockPos();
                for (FrameTrackData track : column.tracks()) {
                    for (FrameNodes.Port port : FrameNodes.ports(level, pos, track.name())) {
                        if (port.point().distanceToSqr(camera) > VIEW_DISTANCE_SQ) {
                            continue;
                        }
                        drawNode(poseStack, consumer, port.point(),
                                frameColor(selected, hovered, pos, track.name(), port.group()));
                    }
                }
            }
        }
        if (holdingGrip) {
            drawSwitchOutMarkers(poseStack, buffers, poles, camera, gripEye, gripLook,
                    heldGridInputs(minecraft.player), heldJumperTarget(minecraft.player));
        }
        buffers.endBatch(RenderType.debugQuads());
        poseStack.popPose();
    }

    /** Draws every switch {@code outN} terminal while the jumper tool is held. */
    private static void drawSwitchOutMarkers(PoseStack poseStack, MultiBufferSource buffers,
                                             List<SupportPoleBlockEntity> poles, Vec3 camera,
                                             Vec3 eye, Vec3 look,
                                             java.util.Set<String> wanted,
                                             JumperTarget selected) {
        java.util.Set<String> linked = new java.util.HashSet<>();
        for (SupportPoleBlockEntity pole : poles) {
            for (SupportPoleBlockEntity.GridLink grid : pole.grids()) {
                if (!grid.outGroup().isEmpty() && !grid.switchPos().equals(BlockPos.ZERO)) {
                    linked.add(grid.switchPos().asLong() + ":" + grid.outGroup());
                }
            }
        }
        VertexConsumer consumer = quads(buffers);
        for (SupportPoleBlockEntity pole : poles) {
            if (pole.switchId().isEmpty()) {
                continue;
            }
            for (Map.Entry<String, Vec3> entry : SupportNodes.switchOuts(pole).entrySet()) {
                Vec3 point = entry.getValue();
                if (point.distanceToSqr(camera) > VIEW_DISTANCE_SQ) {
                    continue;
                }
                float[] color;
                if (linked.contains(pole.getBlockPos().asLong() + ":" + entry.getKey())) {
                    color = OUT_LINKED;
                } else {
                    String digits = JumperGrid.digits(entry.getKey(), "out");
                    color = digits != null && wanted.contains(digits) ? OUT_MATCH : OUT_COLOR;
                }
                boolean pinned = selected != null
                        && selected.switchPos().equals(pole.getBlockPos())
                        && selected.outGroup().equals(entry.getKey());
                if (pinned) {
                    color = OUT_SELECTED;
                }
                if (aimedAt(eye, look, point)) {
                    color = OUT_HOVER;
                }
                drawBox(poseStack, consumer, point, pinned ? 0.05D : 0.035D,
                        NODE_EDGE_RADIUS * 0.7D, color);
            }
        }
    }

    /** Terminal pinned on the held jumper tool, or {@code null}. */
    private static JumperTarget heldJumperTarget(Player player) {
        if (player == null) {
            return null;
        }
        ItemStack stack = player.getMainHandItem().getItem() instanceof GripItem
                ? player.getMainHandItem() : player.getOffhandItem();
        return stack.getItem() instanceof GripItem ? JumperTarget.read(stack) : null;
    }

    /** Input numbers of the grid model currently saved on the held jumper tool. */
    private static java.util.Set<String> heldGridInputs(Player player) {
        if (player == null) {
            return java.util.Set.of();
        }
        ItemStack stack = player.getMainHandItem().getItem() instanceof GripItem
                ? player.getMainHandItem() : player.getOffhandItem();
        AddonSelection selection = AddonSelection.read(stack);
        if (selection == null || selection.id().isEmpty()) {
            return java.util.Set.of();
        }
        SupportType type = SupportRegistry.get(selection.id());
        if (type == null || type.category() != SupportCategory.GRID) {
            return java.util.Set.of();
        }
        java.util.Set<String> digits = new java.util.HashSet<>();
        for (String in : JumperGrid.inGroups(type.model())) {
            String value = JumperGrid.digits(in, "in");
            if (value != null) {
                digits.add(value);
            }
        }
        return digits;
    }

    /** True when the crosshair passes close to one terminal. */
    private static boolean aimedAt(Vec3 eye, Vec3 look, Vec3 point) {
        if (eye == null || look == null) {
            return false;
        }
        Vec3 offset = point.subtract(eye);
        double along = offset.dot(look);
        if (along < 0.0D || along > 16.0D) {
            return false;
        }
        return offset.subtract(look.scale(along)).lengthSqr() <= 0.45D * 0.45D;
    }

    /**
     * Fresh quads consumer for one wire. UniversalModCore flushes the shared
     * buffer batch while it draws, which invalidates a consumer fetched earlier
     * in the same stage, so never reuse one across model rendering.
     */
    private static VertexConsumer quads(MultiBufferSource buffers) {
        return buffers.getBuffer(RenderType.debugQuads());
    }

    /** Highlight colour of one port. */
    private static float[] color(SupportPoleBlockEntity pole, WirePort port, String group,
                                 WireLinks.Node selected, WireLinks.Node hovered) {
        if (selected != null && selected.port() == port && selected.pos().equals(pole.getBlockPos())
                && selected.group().equals(group)) {
            return NODE_SELECTED;
        }
        if (hovered != null && hovered.port() == port && hovered.pos().equals(pole.getBlockPos())
                && hovered.group().equals(group)) {
            return NODE_HOVER;
        }
        return NODE_COLOR;
    }

    /** Highlight colour of one soft cross-span node port. */
    private static float[] frameColor(WireLinks.Node selected, WireLinks.Node hovered,
                                      BlockPos pos, String track, String group) {
        if (selected != null && selected.pos().equals(pos) && selected.track().equals(track)
                && selected.group().equals(group)) {
            return NODE_SELECTED;
        }
        if (hovered != null && hovered.pos().equals(pos) && hovered.track().equals(track)
                && hovered.group().equals(group)) {
            return NODE_HOVER;
        }
        return NODE_COLOR;
    }

    /** Canonical half of a link, so both stored sides draw it only once. */
    private static boolean first(SupportPoleBlockEntity pole, SupportPoleBlockEntity.Link link) {
        long here = pole.getBlockPos().asLong();
        long there = link.pos().asLong();
        if (here != there) {
            return here < there;
        }
        return link.local().ordinal() < link.remote().ordinal();
    }

    /** Same canonical rule for a node-to-node wire between two spans. */
    private static boolean frameFirst(FramePoleBlockEntity column,
                                      FramePoleBlockEntity.FrameLink link) {
        long here = column.getBlockPos().asLong();
        long there = link.pos().asLong();
        if (here != there) {
            return here < there;
        }
        return link.localTrack().compareTo(link.track()) < 0;
    }

    /** Small frame cube: twelve edges, no collision. */
    private static void drawNode(PoseStack poseStack, VertexConsumer consumer, Vec3 center, float[] color) {
        drawBox(poseStack, consumer, center, NODE_SIZE * 0.5D, NODE_EDGE_RADIUS, color);
    }

    /** Wireframe cube of one size, used for wire nodes and switch terminals. */
    private static void drawBox(PoseStack poseStack, VertexConsumer consumer, Vec3 center,
                                double half, double radius, float[] color) {
        Vec3[] corners = new Vec3[8];
        for (int i = 0; i < 8; i++) {
            corners[i] = center.add((i & 1) == 0 ? -half : half,
                    (i & 2) == 0 ? -half : half,
                    (i & 4) == 0 ? -half : half);
        }
        int[][] edges = {
                {0, 1}, {2, 3}, {4, 5}, {6, 7},
                {0, 2}, {1, 3}, {4, 6}, {5, 7},
                {0, 4}, {1, 5}, {2, 6}, {3, 7}
        };
        for (int[] edge : edges) {
            drawTube(poseStack, consumer, corners[edge[0]], corners[edge[1]], radius,
                    color[0], color[1], color[2]);
        }
    }

    /** True when the pole's track uses a catenary style that visibly droops. */
    private static boolean isSagging(SupportPoleBlockEntity pole) {
        return isSagging(catenaryOf(pole));
    }

    private static boolean isSagging(CatenaryType type) {
        return type != null && type.sagging();
    }

    private static boolean isStraight(CatenaryType type) {
        return type != null && type.straight();
    }

    /** True for a port group that is the messenger itself ({@code hpose*}). */
    private static boolean isMessenger(String group) {
        return group != null && group.toLowerCase(java.util.Locale.ROOT).startsWith("hpose");
    }

    /**
     * Style of one span. Wiring a span stores its own style on both poles, so
     * a choice only affects that span and not the whole track segment.
     */
    private static CatenaryType catenaryOf(SupportPoleBlockEntity pole, SupportPoleBlockEntity other) {
        return catenaryOf(pole, other.getBlockPos());
    }

    private static CatenaryType catenaryOf(SupportPoleBlockEntity pole, BlockPos other) {
        String span = pole.spanStyle(other);
        if (!span.isEmpty()) {
            CatenaryType type = CatenaryRegistry.get(span);
            if (type != null) {
                return type;
            }
        }
        // A span without its own style uses the default; the segment marker is
        // deliberately ignored so one stamp cannot repaint a whole laid track.
        return CatenaryRegistry.get(CatenaryRegistry.defaultId());
    }

    /**
     * Resolves the catenary style of a pole from the live track marker it
     * serves, so changing the style with the wrench updates the wire at once.
     */
    /** First rigid contact wire model; the entry flagged "default" wins. */
    static String contactWireModel() {
        List<SupportType> wires = SupportRegistry.all(SupportCategory.WIRE);
        String fallback = null;
        for (SupportType type : wires) {
            if (type.soft() || type.messenger()) {
                continue;
            }
            if (type.defaultSelected()) {
                return type.model();
            }
            if (fallback == null) {
                fallback = type.model();
            }
        }
        return fallback;
    }

    /** Wire model flagged {@code "soft": true}, or null when the pack has none. */
    private static String softWireModel() {
        for (SupportType type : SupportRegistry.all(SupportCategory.WIRE)) {
            if (type.soft() && !type.messenger()) {
                return type.model();
            }
        }
        return null;
    }

    /** Wire model flagged {@code "messenger": true}, or null when the pack has none. */
    private static String messengerWireModel() {
        for (SupportType type : SupportRegistry.all(SupportCategory.WIRE)) {
            if (type.messenger()) {
                return type.model();
            }
        }
        return null;
    }

    private static boolean wireWarned;

    /**
     * Lays the pack's rigid wire models. A thin core tube is drawn as well so
     * the span stays visible when the model cannot be loaded.
     */
    private static void drawRigidSpan(PoseStack poseStack, MultiBufferSource buffers,
                                      String model, Vec3 from, Vec3 to) {
        drawWireChain(poseStack, buffers, model, from, to);
        drawTube(poseStack, quads(buffers), from, to, WIRE_RADIUS, 0.62F, 0.62F, 0.62F);
    }

    private static void warnMissingWireModel() {
        if (wireWarned) {
            return;
        }
        wireWarned = true;
        IRElectricAge.LOGGER.warn("[wrench] rigid catenary selected but the pack has no wire model");
    }

    /** Lays rigid one block wire models end to end between two wire nodes. */
    private static void drawWireChain(PoseStack poseStack, MultiBufferSource buffers,
                                      String model, Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal < 1.0E-3D) {
            return;
        }
        int segments = Math.max(1, (int) Math.ceil(horizontal));
        for (int i = 0; i < segments; i++) {
            drawWireSegment(poseStack, buffers, model,
                    lerp(from, to, (double) i / segments),
                    lerp(from, to, (double) (i + 1) / segments));
        }
    }

    /** Lays rigid wire models along the sagging curve, so the span droops. */
    private static void drawSaggingChain(PoseStack poseStack, MultiBufferSource buffers,
                                         String model, Vec3 from, Vec3 to,
                                         double sagRatio, double sagMin, double sagMax) {
        double span = from.distanceTo(to);
        double sag = Math.max(sagMin, Math.min(sagMax, span * sagRatio));
        int segments = Math.max(1, (int) Math.ceil(span));
        Vec3 previous = softPoint(from, to, sag, 0.0D);
        for (int i = 1; i <= segments; i++) {
            Vec3 next = softPoint(from, to, sag, (double) i / segments);
            drawWireSegment(poseStack, buffers, model, previous, next);
            previous = next;
        }
    }

    private static Vec3 lerp(Vec3 from, Vec3 to, double t) {
        return new Vec3(from.x + (to.x - from.x) * t,
                from.y + (to.y - from.y) * t,
                from.z + (to.z - from.z) * t);
    }

    /** Point on the soft wire curve; {@code t} runs from 0 at {@code from} to 1 at {@code to}. */
    private static Vec3 softPoint(Vec3 from, Vec3 to, double sag, double t) {
        return new Vec3(from.x + (to.x - from.x) * t,
                from.y + (to.y - from.y) * t - 4.0D * sag * t * (1.0D - t),
                from.z + (to.z - from.z) * t);
    }

    /** Renders one rigid wire model stretched between two points. */
    private static void drawWireSegment(PoseStack poseStack, MultiBufferSource buffers,
                                        String model, Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        double length = Math.sqrt(horizontal * horizontal + dy * dy);
        if (length < 1.0E-3D) {
            return;
        }
        Level level = Minecraft.getInstance().level;
        int light = level == null ? 0 : LevelRenderer.getLightColor(level, BlockPos.containing(from));
        float yaw = (float) Math.toDegrees(Math.atan2(dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
        poseStack.pushPose();
        poseStack.translate((from.x + to.x) * 0.5D, (from.y + to.y) * 0.5D,
                (from.z + to.z) * 0.5D);
        poseStack.mulPose(Axis.YP.rotationDegrees(yaw));
        poseStack.mulPose(Axis.XP.rotationDegrees(pitch));
        poseStack.scale(1.0F, 1.0F, (float) length);
        ObjModelRenderer.renderWorld(poseStack, buffers, model, 1.0F, 1.0F, 1.0F, 1.0F,
                light, false);
        poseStack.popPose();
    }

    private static CatenaryType catenaryOf(SupportPoleBlockEntity pole) {
        TrackMarker marker = ClientTrackMarkerCache.get(pole.railPos());
        if (marker == null) {
            // Older poles did not store their track marker key yet. The marker
            // key is the parent rail tile, which can sit several blocks away
            // from the pole, so keep the search radius generous.
            marker = ClientTrackMarkerCache.nearest(pole.getBlockPos(), 16);
        }
        if (marker != null) {
            CatenaryType type = CatenaryRegistry.get(marker.catenaryId());
            if (type != null) {
                return type;
            }
        }
        // Last resort: the style stamped on this pole when it was wired.
        String stored = pole.catenaryId();
        if (stored != null && !stored.isEmpty()) {
            CatenaryType type = CatenaryRegistry.get(stored);
            if (type != null) {
                return type;
            }
        }
        return CatenaryRegistry.get(CatenaryRegistry.defaultId());
    }

    /** One soft wire drooping between the two arm poses. */
    private static void drawSaggingWire(PoseStack poseStack, VertexConsumer consumer, Vec3 from, Vec3 to) {
        double span = from.distanceTo(to);
        double sag = Math.max(SOFT_SAG_MIN, Math.min(SOFT_SAG_MAX, span * SOFT_SAG_RATIO));
        Vec3 previous = from;
        for (int i = 1; i <= SOFT_SAG_SEGMENTS; i++) {
            double t = (double) i / SOFT_SAG_SEGMENTS;
            double drop = 4.0D * sag * t * (1.0D - t);
            Vec3 point = from.add(to.subtract(from).scale(t)).subtract(0.0D, drop, 0.0D);
            drawTube(poseStack, consumer, previous, point, WIRE_RADIUS,
                    CONTACT_COLOR[0], CONTACT_COLOR[1], CONTACT_COLOR[2]);
            previous = point;
        }
    }

    /**
     * Messenger wire between the two {@code hpose} anchors of the arms, plus the
     * row of droppers hanging perpendicular down to the contact wire.
     *
     * <p>A component can replace the messenger ({@code cable}) or the droppers
     * ({@code hang}); the rest of the span still comes from the built in
     * catenary, which is what {@code "continue":"catenary"} means.</p>
     */
    private static void drawMessenger(PoseStack poseStack, MultiBufferSource buffers,
                                      com.xoao.electricage.catenary.CatenaryComponents.Component component,
                                      Vec3 from, Vec3 to, Vec3 contactA, Vec3 contactB) {
        double span = from.distanceTo(to);
        double sag = Math.max(SAG_MIN, Math.min(SAG_MAX, span * SAG_RATIO));
        // Never let the messenger dip onto the contact wire it hangs over.
        double gap = Math.min(from.y, to.y) - Math.max(contactA.y, contactB.y);
        if (gap > 0.0D) {
            sag = Math.min(sag, gap * 0.7D);
        }
        com.xoao.electricage.catenary.CatenaryComponents.Component cable =
                component != null && "cable".equals(component.replace()) ? component : null;
        if (cable != null) {
            // 承力索用组件模型，沿下垂曲线铺设。
            drawSaggingChain(poseStack, buffers, cable.model(), from, to,
                    SAG_RATIO, SAG_MIN, SAG_MAX);
        } else {
            VertexConsumer consumer = quads(buffers);
            Vec3 previous = from;
            for (int i = 1; i <= SAG_SEGMENTS; i++) {
                double t = (double) i / SAG_SEGMENTS;
                double drop = 4.0D * sag * t * (1.0D - t);
                Vec3 point = from.add(to.subtract(from).scale(t)).subtract(0.0D, drop, 0.0D);
                drawTube(poseStack, consumer, previous, point, WIRE_RADIUS,
                        MESSENGER_COLOR[0], MESSENGER_COLOR[1], MESSENGER_COLOR[2]);
                previous = point;
            }
        }
        com.xoao.electricage.catenary.CatenaryComponents.Component hang =
                component != null && "hang".equals(component.replace()) ? component : null;
        int droppers = Math.max(1, (int) Math.floor(span / DROPPER_SPACING));
        for (int i = 1; i <= droppers; i++) {
            double t = (double) i / (droppers + 1);
            Vec3 contact = contactA.add(contactB.subtract(contactA).scale(t));
            double drop = 4.0D * sag * t * (1.0D - t);
            Vec3 top = from.add(to.subtract(from).scale(t)).subtract(0.0D, drop, 0.0D);
            if (hang != null) {
                drawHang(poseStack, buffers, hang, contact, top);
            } else {
                drawTube(poseStack, quads(buffers), contact, top, DROPPER_RADIUS,
                        MESSENGER_COLOR[0], MESSENGER_COLOR[1], MESSENGER_COLOR[2]);
            }
        }
    }

    /**
     * One dropper component: {@code pose}/{@code base} sits on the contact wire,
     * {@code hpose}/{@code hbase} on the messenger, and {@code line} is stretched
     * vertically between them, exactly like the frame/hang models.
     */
    private static void drawHang(PoseStack poseStack, MultiBufferSource buffers,
                                 com.xoao.electricage.catenary.CatenaryComponents.Component component,
                                 Vec3 contact, Vec3 top) {
        ObjModelRenderer.Point pose = ObjModelRenderer.point(component.model(), "pose");
        ObjModelRenderer.Point hpose = ObjModelRenderer.point(component.model(), "hpose");
        double authored = pose == null || hpose == null ? 0.0D : hpose.y() - pose.y();
        double gap = top.y - contact.y;
        if (authored <= 1.0E-4D || gap <= 1.0E-4D) {
            drawTube(poseStack, quads(buffers), contact, top, DROPPER_RADIUS,
                    MESSENGER_COLOR[0], MESSENGER_COLOR[1], MESSENGER_COLOR[2]);
            return;
        }
        float horizontal = component.scale();
        float vertical = (float) (component.scale() * gap / authored);
        Level level = Minecraft.getInstance().level;
        int light = level == null ? 0
                : LevelRenderer.getLightColor(level, BlockPos.containing(contact));
        poseStack.pushPose();
        poseStack.translate(contact.x - pose.x() * horizontal,
                contact.y - pose.y() * vertical,
                contact.z - pose.z() * horizontal);
        poseStack.scale(horizontal, vertical, horizontal);
        ObjModelRenderer.renderWorld(poseStack, buffers, component.model(),
                1.0F, 1.0F, 1.0F, 1.0F, light, false);
        poseStack.popPose();
    }

    /**
     * One-off add-on structure on the contact wire. The model's local +X axis
     * (between {@code l_pose_b} and {@code l_pose_f}) follows the full 3D span
     * direction, so a span with height difference still tilts the part.
     */
    private static void drawSpecial(PoseStack poseStack, MultiBufferSource buffers,
                                    com.xoao.electricage.catenary.CatenaryComponents.Component component,
                                    Vec3 point, Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal < 1.0E-4D && Math.abs(dy) < 1.0E-4D) {
            return;
        }
        Level level = Minecraft.getInstance().level;
        int light = level == null ? 0
                : LevelRenderer.getLightColor(level, BlockPos.containing(point));
        float yaw = (float) Math.toDegrees(Math.atan2(-dz, dx));
        float roll = (float) Math.toDegrees(Math.atan2(dy, horizontal));
        poseStack.pushPose();
        poseStack.translate(point.x, point.y, point.z);
        poseStack.mulPose(Axis.YP.rotationDegrees(yaw));
        poseStack.mulPose(Axis.ZP.rotationDegrees(roll));
        poseStack.scale(component.scale(), component.scale(), component.scale());
        // The wire must pass through l_pose_b / l_pose_f, not through the model
        // origin, so shift the model by the midpoint of those two markers.
        Vec3 marker = poseMarker(component.model());
        poseStack.translate(-marker.x, -marker.y, -marker.z);
        ObjModelRenderer.renderWorld(poseStack, buffers, component.model(),
                1.0F, 1.0F, 1.0F, 1.0F, light, false);
        poseStack.popPose();
    }

    /** Midpoint of the {@code l_pose_b} / {@code l_pose_f} wire markers. */
    private static Vec3 poseMarker(String model) {
        ObjModelRenderer.Bounds front = ObjModelRenderer.groupBounds(model, "l_pose_f");
        ObjModelRenderer.Bounds back = ObjModelRenderer.groupBounds(model, "l_pose_b");
        if (front == null && back == null) {
            return Vec3.ZERO;
        }
        double sumX = 0.0D;
        double sumY = 0.0D;
        double sumZ = 0.0D;
        int count = 0;
        for (ObjModelRenderer.Bounds bounds : new ObjModelRenderer.Bounds[]{front, back}) {
            if (bounds == null) {
                continue;
            }
            sumX += (bounds.minX() + bounds.maxX()) * 0.5D;
            sumY += (bounds.minY() + bounds.maxY()) * 0.5D;
            sumZ += (bounds.minZ() + bounds.maxZ()) * 0.5D;
            count++;
        }
        return new Vec3(sumX / count, sumY / count, sumZ / count);
    }

    /** Wireframe box around one add-on structure while the wrench is held. */
    private static void drawSpecialBox(PoseStack poseStack, MultiBufferSource buffers,
                                       com.xoao.electricage.catenary.CatenaryComponents.Component component,
                                       Vec3 point, Vec3 from, Vec3 to, float[] color) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dz, dx));
        float roll = (float) Math.toDegrees(Math.atan2(dy, horizontal));
        poseStack.pushPose();
        poseStack.translate(point.x, point.y, point.z);
        poseStack.mulPose(Axis.YP.rotationDegrees(yaw));
        poseStack.mulPose(Axis.ZP.rotationDegrees(roll));
        poseStack.scale(component.scale(), component.scale(), component.scale());
        Vec3 marker = poseMarker(component.model());
        poseStack.translate(-marker.x, -marker.y, -marker.z);
        VertexConsumer consumer = quads(buffers);
        double hx = 0.34D;
        double hy = 0.14D;
        double hz = 0.14D;
        Vec3[] corners = {
                new Vec3(-hx, -hy, -hz), new Vec3(hx, -hy, -hz),
                new Vec3(hx, -hy, hz), new Vec3(-hx, -hy, hz),
                new Vec3(-hx, hy, -hz), new Vec3(hx, hy, -hz),
                new Vec3(hx, hy, hz), new Vec3(-hx, hy, hz)};
        int[][] edges = {
                {0, 1}, {1, 2}, {2, 3}, {3, 0},
                {4, 5}, {5, 6}, {6, 7}, {7, 4},
                {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        for (int[] edge : edges) {
            drawTube(poseStack, consumer, corners[edge[0]], corners[edge[1]], 0.01D,
                    color[0], color[1], color[2]);
        }
        poseStack.popPose();
    }

    /**
     * Left-button drag: moves the hovered structure so it follows the cursor
     * on the camera plane. The per-pixel distance comes from the actual field
     * of view, so the part no longer flies away from the wire.
     */
    private static void handleSpecialDrag(Minecraft minecraft, boolean holdingTool) {
        boolean down = holdingTool && minecraft.getWindow() != null
                && org.lwjgl.glfw.GLFW.glfwGetMouseButton(minecraft.getWindow().getWindow(),
                org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
        double mouseX = minecraft.mouseHandler.xpos();
        double mouseY = minecraft.mouseHandler.ypos();
        if (down && !leftDown && hoverPos != null) {
            dragPos = hoverPos;
            dragSpan = hoverSpan;
            dragTrack = hoverTrack;
            dragGroup = hoverGroup;
            dragId = hoverId;
            dragAxis = hoverAxis;
            // Drop any off-axis remainder (old free drags) on grab.
            dragOffset = hoverAxis.lengthSqr() > 1.0E-8D
                    ? hoverAxis.scale(hoverOffset.dot(hoverAxis)) : hoverOffset;
            dragDistance = Math.max(1.0D, hoverAlong);
            dragMouseX = mouseX;
            dragMouseY = mouseY;
        }
        if (down && dragPos != null && minecraft.player != null) {
            double dx = mouseX - dragMouseX;
            double dy = mouseY - dragMouseY;
            if (dx != 0.0D || dy != 0.0D) {
                Vec3 look = minecraft.player.getLookAngle();
                Vec3 right = look.cross(new Vec3(0.0D, 1.0D, 0.0D));
                right = right.lengthSqr() < 1.0E-6D ? new Vec3(1.0D, 0.0D, 0.0D) : right.normalize();
                Vec3 up = right.cross(look).normalize();
                double windowHeight = Math.max(1.0D, minecraft.getWindow().getHeight());
                double fov = Math.toRadians(minecraft.options.fov().get());
                double perPixel = 2.0D * Math.tan(fov / 2.0D) * dragDistance / windowHeight;
                // The structure may only slide along its own span, never off
                // the wire: project the cursor movement onto the span axis.
                Vec3 wanted = right.scale(dx * perPixel).add(up.scale(-dy * perPixel));
                if (dragAxis.lengthSqr() > 1.0E-8D) {
                    dragOffset = dragOffset.add(dragAxis.scale(wanted.dot(dragAxis)));
                }
                if (dragOffset.lengthSqr() > 16.0D) {
                    dragOffset = dragOffset.normalize().scale(4.0D);
                }
                dragMouseX = mouseX;
                dragMouseY = mouseY;
                long now = System.currentTimeMillis();
                if (now - lastOffsetSent > 120L) {
                    lastOffsetSent = now;
                    SpecialMovePayload.send(dragPos, dragSpan, dragTrack, dragGroup, dragId, dragOffset);
                }
            }
        }
        if (!down && dragPos != null) {
            SpecialMovePayload.send(dragPos, dragSpan, dragTrack, dragGroup, dragId, dragOffset);
            dragPos = null;
            dragSpan = null;
            dragTrack = "";
            dragGroup = "";
            dragId = "";
            dragAxis = Vec3.ZERO;
        }
        leftDown = down;
    }

    /** Keeps the left click from breaking the block behind a dragged part. */
    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (event.isAttack() && (dragPos != null || hoverPos != null)) {
            event.setCanceled(true);
        }
    }

    /**
     * Position of a special structure on the span. {@code s}/{@code m}/{@code e}
     * pick the start, middle or end; a trailing number is the distance in
     * centimetres, so the default {@code e50} sits 50 cm before the end.
     */
    private static double specialT(String distance, double span) {
        String value = distance == null ? "" : distance.trim().toLowerCase(java.util.Locale.ROOT);
        if (value.isEmpty()) {
            value = "e50";
        }
        char anchor = value.charAt(0);
        double meters = 0.5D;
        if (value.length() > 1) {
            try {
                meters = Double.parseDouble(value.substring(1)) / 100.0D;
            } catch (NumberFormatException ignored) {
                // Keep the 50 cm default when the number is malformed.
            }
        }
        double fraction = span < 1.0E-4D ? 0.0D : meters / span;
        double t = switch (anchor) {
            case 's' -> fraction;
            case 'm' -> 0.5D;
            default -> 1.0D - fraction;
        };
        return Math.max(0.0D, Math.min(1.0D, t));
    }

    /**
     * Draws every jumper clamp stored on one pole. The clamp keeps its authored
     * upright orientation: its local +X follows the span, {@code pose} sits on
     * the contact wire and {@code cable} on the messenger wire. {@code hang} is
     * stretched between the two groups, and {@code inN} is tied to the matching
     * switch {@code outN}.
     */
    private static void drawGrids(PoseStack poseStack, MultiBufferSource buffers, Level level,
                                  SupportPoleBlockEntity pole,
                                  Map<BlockPos, SupportPoleBlockEntity> byPos) {
        for (SupportPoleBlockEntity.GridLink grid : pole.grids()) {
            SupportType type = SupportRegistry.get(grid.modelId());
            if (type == null || type.category() != SupportCategory.GRID) {
                continue;
            }
            if (!hasSpan(pole, grid)) {
                continue;
            }
            Vec3 from = WireLinks.point(pole, grid.local(), grid.localGroup());
            Vec3 fromMessenger = SupportNodes.hpose(pole, grid.local(), grid.localGroup());
            Vec3 to;
            Vec3 toMessenger;
            if (grid.track().isEmpty()) {
                SupportPoleBlockEntity other = byPos.get(grid.other());
                if (other == null) {
                    continue;
                }
                to = WireLinks.point(other, grid.remote(), grid.group());
                toMessenger = SupportNodes.hpose(other, grid.remote(), grid.group());
            } else {
                to = FrameNodes.point(level, grid.other(), grid.track(), grid.group());
                toMessenger = FrameNodes.messengerPoint(level, grid.other(), grid.track(),
                        grid.group());
            }
            if (from == null || to == null) {
                continue;
            }
            if (fromMessenger == null) {
                fromMessenger = from.add(0.0D, 0.9D, 0.0D);
            }
            if (toMessenger == null) {
                toMessenger = to.add(0.0D, 0.9D, 0.0D);
            }
            double t = Math.max(0.0D, Math.min(1.0D, grid.t()));
            Vec3 contact = lerp(from, to, t);
            Vec3 messenger = JumperGrid.messengerPoint(fromMessenger, toMessenger, from, to, t);
            drawGridModel(poseStack, buffers, level, type, pole, grid, byPos,
                    contact, messenger, from, to);
        }
    }

    /** True while the span the clamp was installed on still exists. */
    private static boolean hasSpan(SupportPoleBlockEntity pole, SupportPoleBlockEntity.GridLink grid) {
        for (SupportPoleBlockEntity.Link link : pole.links()) {
            if (link.local() == grid.local() && link.localGroup().equals(grid.localGroup())
                    && link.remote() == grid.remote() && link.pos().equals(grid.other())
                    && link.track().equals(grid.track()) && link.group().equals(grid.group())) {
                return true;
            }
        }
        return false;
    }

    private static void drawGridModel(PoseStack poseStack, MultiBufferSource buffers, Level level,
                                      SupportType type, SupportPoleBlockEntity pole,
                                      SupportPoleBlockEntity.GridLink grid,
                                      Map<BlockPos, SupportPoleBlockEntity> byPos,
                                      Vec3 contact, Vec3 messenger, Vec3 from, Vec3 to) {
        String model = type.model();
        List<String> poseGroups = JumperGrid.poseGroups(model);
        List<String> cableGroups = JumperGrid.cableGroups(model);
        if (poseGroups.isEmpty() && cableGroups.isEmpty()) {
            return;
        }
        Vec3 poseAnchor = JumperGrid.poseAnchor(model);
        Vec3 cableAnchor = JumperGrid.cableAnchor(model);
        float scale = (float) (type.scale() * pole.gaugeScale(grid.local().side()));
        float yaw = (float) Math.toDegrees(Math.atan2(-(to.z - from.z), to.x - from.x));
        if (grid.mirror()) {
            // 方向翻转：整个网格绕竖直轴转 180°，让 in 端子朝向另一侧。
            yaw += 180.0F;
        }
        int light = LevelRenderer.getLightColor(level, BlockPos.containing(contact));

        if (!poseGroups.isEmpty()) {
            poseStack.pushPose();
            poseStack.translate(contact.x, contact.y, contact.z);
            poseStack.mulPose(Axis.YP.rotationDegrees(yaw));
            poseStack.scale(scale, scale, scale);
            poseStack.translate(-poseAnchor.x, -poseAnchor.y, -poseAnchor.z);
            ObjModelRenderer.renderWorld(poseStack, buffers, model, poseGroups,
                    1.0F, 1.0F, 1.0F, 1.0F, light, false);
            poseStack.popPose();
        }
        if (!cableGroups.isEmpty()) {
            poseStack.pushPose();
            poseStack.translate(messenger.x, messenger.y, messenger.z);
            poseStack.mulPose(Axis.YP.rotationDegrees(yaw));
            poseStack.scale(scale, scale, scale);
            poseStack.translate(-cableAnchor.x, -cableAnchor.y, -cableAnchor.z);
            ObjModelRenderer.renderWorld(poseStack, buffers, model, cableGroups,
                    1.0F, 1.0F, 1.0F, 1.0F, light, false);
            poseStack.popPose();
        }
        ObjModelRenderer.Bounds hang = ObjModelRenderer.groupBounds(model, "hang");
        Double poseTop = JumperGrid.maxY(model, poseGroups);
        Double cableBottom = JumperGrid.minY(model, cableGroups);
        if (hang != null && poseTop != null && cableBottom != null) {
            double bottom = contact.y + scale * (poseTop - poseAnchor.y);
            double top = messenger.y + scale * (cableBottom - cableAnchor.y);
            double authored = hang.maxY() - hang.minY();
            if (authored > 1.0E-5D && top > bottom) {
                double vertical = (top - bottom) / authored;
                poseStack.pushPose();
                poseStack.translate(contact.x, contact.y, contact.z);
                poseStack.mulPose(Axis.YP.rotationDegrees(yaw));
                poseStack.scale(scale, scale, scale);
                poseStack.translate(-poseAnchor.x, -poseAnchor.y, -poseAnchor.z);
                poseStack.translate(0.0D, hang.minY(), 0.0D);
                poseStack.scale(1.0F, (float) vertical, 1.0F);
                poseStack.translate(0.0D, -hang.minY(), 0.0D);
                ObjModelRenderer.renderWorld(poseStack, buffers, model, List.of("hang"),
                        1.0F, 1.0F, 1.0F, 1.0F, light, false);
                poseStack.popPose();
            }
        }
        // 接触线夹的 pose_in 到承力索夹的 cable_out：模型里没有实体的吊弦，
        // 由这里补细线；双夹模型可能有多个 cable_out。
        for (JumperGrid.Dropper dropper : JumperGrid.droppers(model)) {
            Vec3 poseInLocal = JumperGrid.groupCenter(model, dropper.poseIn());
            Vec3 cableOutLocal = JumperGrid.lowestPoint(model, dropper.cableOut());
            if (poseInLocal == null || cableOutLocal == null) {
                continue;
            }
            Vec3 poseIn = gridPoint(contact, poseAnchor, poseInLocal, scale, yaw);
            Vec3 cableOut = gridPoint(messenger, cableAnchor, cableOutLocal, scale, yaw);
            drawTube(poseStack, quads(buffers), poseIn, cableOut, JUMPER_RADIUS,
                    0.12F, 0.12F, 0.13F);
        }
        if (!grid.inGroup().isEmpty() && !grid.outGroup().isEmpty()) {
            SupportPoleBlockEntity switchPole = byPos.get(grid.switchPos());
            Vec3 out = switchPole == null ? null
                    : SupportNodes.switchOut(switchPole, grid.outGroup());
            Vec3 inLocal = JumperGrid.groupCenter(model, grid.inGroup());
            if (out != null && inLocal != null) {
                Vec3 in = gridPoint(messenger, cableAnchor, inLocal, scale, yaw);
                drawJumper(poseStack, buffers, in, out);
            }
        }
    }

    /** Maps one normalized model point through a clamp's anchor/scale/yaw. */
    private static Vec3 gridPoint(Vec3 anchor, Vec3 modelAnchor, Vec3 point,
                                  double scale, float yaw) {
        double dx = (point.x - modelAnchor.x) * scale;
        double dy = (point.y - modelAnchor.y) * scale;
        double dz = (point.z - modelAnchor.z) * scale;
        double radians = Math.toRadians(yaw);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        return anchor.add(dx * cos + dz * sin, dy, -dx * sin + dz * cos);
    }

    /** Slack jumper cable between a clamp terminal and a switch output. */
    private static void drawJumper(PoseStack poseStack, MultiBufferSource buffers,
                                   Vec3 from, Vec3 to) {
        double distance = from.distanceTo(to);
        if (distance < 1.0E-3D) {
            return;
        }
        double sag = Math.min(0.35D, distance * 0.04D);
        int segments = 10;
        VertexConsumer consumer = quads(buffers);
        Vec3 previous = from;
        for (int i = 1; i <= segments; i++) {
            double t = (double) i / segments;
            Vec3 point = lerp(from, to, t).subtract(0.0D, 4.0D * sag * t * (1.0D - t), 0.0D);
            drawTube(poseStack, consumer, previous, point, JUMPER_RADIUS,
                    0.12F, 0.12F, 0.13F);
            previous = point;
        }
    }

    private static void drawTube(PoseStack poseStack, VertexConsumer consumer, Vec3 from, Vec3 to,
                                 double radius, float red, float green, float blue) {
        CatenaryRenderer.drawTube(poseStack, consumer, from, to, radius, red, green, blue, 1.0F);
    }
}
