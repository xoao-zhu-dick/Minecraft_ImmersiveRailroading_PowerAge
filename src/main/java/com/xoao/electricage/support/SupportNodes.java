package com.xoao.electricage.support;

import com.xoao.electricage.client.ObjModelRenderer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Resolves the world-space attachment points of a placed support pole.
 *
 * <p>Only geometry is used, never a loaded texture, so the same numbers are
 * available on the server and on the client. The registration arm keeps its
 * authored length: its {@code base} sits on the column surface and it only
 * turns horizontally toward the wire node.</p>
 */
public final class SupportNodes {
    /** Rise of the messenger when a model carries no hpose anchor. */
    private static final double MESSENGER_RISE = 0.9D;

    private SupportNodes() {
    }

    /**
     * One arm mounted on one column. All offsets are already in blocks and the
     * {@link #pose()} / {@link #hpose()} helpers return world positions.
     */
    public record Mount(Vec3 center,
                        float translateX, float translateY, float translateZ,
                        float yaw, float scale, boolean mirrorX, boolean directHpose,
                        float baseX, float baseY, float baseZ,
                        float poseX, float poseY, float poseZ,
                        float hposeX, float hposeY, float hposeZ) {

        /** Contact-wire attachment point. */
        public Vec3 pose() {
            return anchorPoint(this.poseX, this.poseY, this.poseZ);
        }

        /** Messenger-wire attachment point. */
        public Vec3 hpose() {
            Vec3 contact = pose();
            Vec3 point = anchorPoint(this.hposeX, this.hposeY, this.hposeZ);
            // A model without an hpose anchor reports (0,0,0); keep the
            // messenger visibly above the contact wire in that case.
            if (!this.directHpose && point.y < contact.y + 0.1D) {
                return contact.add(0.0D, MESSENGER_RISE, 0.0D);
            }
            return point;
        }

        private Vec3 anchorPoint(float px, float py, float pz) {
            double localX = (px - this.baseX) * (double) this.scale * (this.mirrorX ? -1.0D : 1.0D);
            double localY = (py - this.baseY) * (double) this.scale;
            double localZ = (pz - this.baseZ) * (double) this.scale;
            double sin = Math.sin(this.yaw);
            double cos = Math.cos(this.yaw);
            // A YP rotation by this yaw maps local +Z onto the arm direction.
            double worldX = localX * cos + localZ * sin;
            double worldZ = -localX * sin + localZ * cos;
            return new Vec3(this.center.x + this.translateX + worldX,
                    this.center.y + this.translateY + localY,
                    this.center.z + this.translateZ + worldZ);
        }

        /** World position of a raw model-space point under this mount. */
        public Vec3 at(float px, float py, float pz) {
            return anchorPoint(px, py, pz);
        }
    }

    /** Mount frame of the first registration arm of a placed pole. */
    public static Mount mount(SupportPoleBlockEntity pole) {
        return mount(pole, 0);
    }

    /** Mount frame of the registration arm of one side of a placed pole. */
    public static Mount mount(SupportPoleBlockEntity pole, int side) {
        if (pole == null || !pole.hasSide(side)) {
            return null;
        }
        SupportSelection selection = new SupportSelection(pole.poleId(), pole.rodIds(),
                pole.circuitId(), pole.doubleSide(), SupportSelection.DEFAULT_HEIGHT,
                pole.anchorId(), pole.anchorMirror());
        if (selection.rods().isEmpty()) {
            return null;
        }
        BlockPos pos = pole.getBlockPos();
        Vec3 center = new Vec3(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
        return mount(selection.pole(), selection.rods().get(0), pole.node(side), center,
                pole.gaugeScale(side));
    }

    /** 按连线端口解析对应的模型挂载点。 */
    public static Mount mount(SupportPoleBlockEntity pole, WirePort port) {
        if (pole == null || port == null) {
            return null;
        }
        if (port == WirePort.ANCHOR) {
            return anchorMount(pole);
        }
        if (port.isCircuit()) {
            return circuitMount(pole, port.side());
        }
        return port.isArm() ? mount(pole, port.side()) : null;
    }

    /**
     * Contact groups the rod of one side exposes. A model with a plain
     * {@code pose} exposes one node; one that only authored {@code pose1..N}
     * (switch poles) exposes every numbered pose.
     */
    public static List<String> contactGroups(SupportPoleBlockEntity pole, int side) {
        if (pole == null || !pole.hasSide(side)) {
            return List.of();
        }
        String model = rodModel(pole);
        if (model.isEmpty()) {
            return List.of();
        }
        List<String> names = ObjModelRenderer.groupNames(model);
        if (names.contains("pose")) {
            return List.of("");
        }
        List<String> groups = new ArrayList<>();
        for (String name : names) {
            if (!name.startsWith("pose") || name.length() <= 4) {
                continue;
            }
            String suffix = name.substring(4);
            if (suffix.chars().allMatch(Character::isDigit)) {
                groups.add(name);
            }
        }
        groups.sort(Comparator.comparingInt(SupportNodes::groupNumber));
        return groups;
    }

    /** World contact point of one exposed group; {@code ""} means the plain pose. */
    public static Vec3 rodPoint(SupportPoleBlockEntity pole, int side, String group) {
        Mount mount = mount(pole, side);
        if (mount == null) {
            return null;
        }
        if (group == null || group.isEmpty()) {
            return mount.pose();
        }
        ObjModelRenderer.Point point = ObjModelRenderer.point(rodModel(pole), group);
        return point == null ? mount.pose() : mount.at(point.x(), point.y(), point.z());
    }

    /** World messenger point paired with a contact group ({@code poseN -> hposeN}). */
    public static Vec3 rodHpose(SupportPoleBlockEntity pole, int side, String group) {
        Mount mount = mount(pole, side);
        if (mount == null) {
            return null;
        }
        if (group == null || group.isEmpty()) {
            return mount.hpose();
        }
        ObjModelRenderer.Point point = ObjModelRenderer.point(rodModel(pole), "h" + group);
        return point == null ? mount.hpose() : mount.at(point.x(), point.y(), point.z());
    }

    /**
     * 某个接触端口的承力索挂点。下锚端口用下锚自己的 hpose，
     * 不能被当成定位杆而迁到柱子的 hpose 上。
     */
    public static Vec3 hpose(SupportPoleBlockEntity pole, WirePort port, String group) {
        if (pole == null || port == null) {
            return null;
        }
        if (port == WirePort.ANCHOR) {
            Mount mount = anchorMount(pole);
            return mount == null ? null : mount.hpose();
        }
        return rodHpose(pole, port.side(), group);
    }

    private static String rodModel(SupportPoleBlockEntity pole) {
        SupportSelection selection = new SupportSelection(pole.poleId(), pole.rodIds(),
                pole.circuitId(), pole.doubleSide(), SupportSelection.DEFAULT_HEIGHT,
                pole.anchorId(), pole.anchorMirror());
        if (selection.rods().isEmpty()) {
            return "";
        }
        return selection.rods().get(0).model();
    }

    private static int groupNumber(String group) {
        int start = 4;
        while (start < group.length() && !Character.isDigit(group.charAt(start))) {
            start++;
        }
        try {
            return Integer.parseInt(group.substring(start));
        } catch (RuntimeException exception) {
            return Integer.MAX_VALUE;
        }
    }

    /**
     * 高压开关暴露的接线端子（模型组 {@code outN}）在世界中的位置。
     * 换算方式与 {@code SupportAssemblyRenderer.drawSwitch} 完全一致：
     * 模型原点立在柱顶，{@code pose} 对准柱顶，并按 side 0 的方向偏航。
     */
    public static java.util.Map<String, Vec3> switchOuts(SupportPoleBlockEntity pole) {
        if (pole == null || pole.switchId().isEmpty()) {
            return java.util.Map.of();
        }
        SupportType switchType = SupportRegistry.get(pole.switchId());
        if (switchType == null) {
            return java.util.Map.of();
        }
        String model = switchType.model();
        ObjModelRenderer.Point pose = ObjModelRenderer.point(model, "pose");
        float poseX;
        float poseY;
        float poseZ;
        if (pose != null) {
            poseX = pose.x();
            poseY = pose.y();
            poseZ = pose.z();
        } else {
            Vec3 origin = ObjModelRenderer.origin(model);
            poseX = (float) origin.x;
            poseY = (float) origin.y;
            poseZ = (float) origin.z;
        }
        BlockPos pos = pole.getBlockPos();
        Vec3 columnNode = pole.node();
        float yaw = 0.0F;
        if (columnNode != null) {
            Vec3 center = new Vec3(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
            Vec3 nodeLocal = columnNode.subtract(center);
            double horizontal = Math.sqrt(nodeLocal.x * nodeLocal.x + nodeLocal.z * nodeLocal.z);
            if (horizontal >= 1.0E-4D) {
                yaw = (float) Math.atan2(nodeLocal.x, nodeLocal.z);
            }
        }
        // 柱顶高度与 drawSwitch 相同：柱模型的最大 Y × 柱缩放。
        SupportType poleType = new SupportSelection(pole.poleId(), pole.rodIds(), pole.circuitId(),
                pole.doubleSide(), SupportSelection.DEFAULT_HEIGHT, pole.anchorId(),
                pole.anchorMirror()).pole();
        if (poleType == null) {
            return java.util.Map.of();
        }
        float mastTop = ObjModelRenderer.maxY(poleType.model()) * poleType.scale() * pole.gaugeScale();
        float scale = switchType.scale() * pole.gaugeScale();
        float sin = (float) Math.sin(yaw);
        float cos = (float) Math.cos(yaw);
        java.util.Map<String, Vec3> result = new java.util.LinkedHashMap<>();
        for (String group : ObjModelRenderer.groupNames(model)) {
            if (!isOutGroup(group)) {
                continue;
            }
            ObjModelRenderer.Bounds bounds = ObjModelRenderer.groupBounds(model, group);
            if (bounds == null) {
                continue;
            }
            float lx = (bounds.minX() + bounds.maxX()) * 0.5F - poseX;
            float ly = (bounds.minY() + bounds.maxY()) * 0.5F - poseY;
            float lz = (bounds.minZ() + bounds.maxZ()) * 0.5F - poseZ;
            double worldX = pos.getX() + 0.5D + (lx * cos + lz * sin) * scale;
            double worldY = pos.getY() + mastTop + ly * scale;
            double worldZ = pos.getZ() + 0.5D + (-lx * sin + lz * cos) * scale;
            result.put(group, new Vec3(worldX, worldY, worldZ));
        }
        return result;
    }

    /** 一个开关端子（组名如 {@code out1}）的世界坐标，没有时返回 {@code null}。 */
    public static Vec3 switchOut(SupportPoleBlockEntity pole, String group) {
        if (group == null || group.isEmpty()) {
            return null;
        }
        return switchOuts(pole).get(group);
    }

    /** 组名是否为开关端子（{@code out} + 数字）。 */
    public static boolean isOutGroup(String group) {
        return group != null && group.startsWith("out") && group.length() > 3
                && group.substring(3).chars().allMatch(Character::isDigit);
    }

    /** 已放置柱体的下锚模型挂载点。 */
    public static Mount anchorMount(SupportPoleBlockEntity pole) {
        if (pole == null) {
            return null;
        }
        SupportSelection selection = new SupportSelection(pole.poleId(), pole.rodIds(),
                pole.circuitId(), pole.doubleSide(), SupportSelection.DEFAULT_HEIGHT,
                pole.anchorId(), pole.anchorMirror());
        SupportType anchor = selection.anchor();
        if (anchor == null) {
            return null;
        }
        BlockPos pos = pole.getBlockPos();
        Vec3 center = new Vec3(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
        return anchorMount(selection.pole(), anchor, pole.node(), center,
                pole.gaugeScale(), pole.anchorMirror(), pole.rodIds().isEmpty());
    }

    /**
     * 下锚模型：OBJ 原始原点对准方块中心，pose 对准接触网高度。
     */
    public static Mount anchorMount(SupportType poleType, SupportType anchorType,
                                    Vec3 nodeWorld, Vec3 center, float gaugeScale, boolean mirrorX) {
        return anchorMount(poleType, anchorType, nodeWorld, center, gaugeScale, mirrorX, false);
    }

    /**
     * @param endPole line-end column without a registration arm: the pulley
     *                faces the track instead of turning 90° along the wire
     */
    public static Mount anchorMount(SupportType poleType, SupportType anchorType,
                                    Vec3 nodeWorld, Vec3 center, float gaugeScale, boolean mirrorX,
                                    boolean endPole) {
        if (poleType == null || anchorType == null || nodeWorld == null || center == null) {
            return null;
        }
        ObjModelRenderer.Anchor anchor = ObjModelRenderer.anchorLoose(anchorType.model());
        if (anchor == null) {
            return null;
        }
        Vec3 origin = ObjModelRenderer.origin(anchorType.model());
        Vec3 nodeLocal = nodeWorld.subtract(center);
        double horizontal = Math.sqrt(nodeLocal.x * nodeLocal.x + nodeLocal.z * nodeLocal.z);
        float armYaw = horizontal < 1.0E-4D ? 0.0F : (float) Math.atan2(nodeLocal.x, nodeLocal.z);
        float yaw = armYaw + (endPole ? 0.0F : (float) Math.PI / 2.0F)
                + (mirrorX ? (float) Math.PI : 0.0F);
        float scale = anchorType.scale() * gaugeScale;
        // 以模型原点对齐方块/column 中心，pose 中心对齐接触网高度。
        float translateY = (float) (nodeLocal.y - anchor.poseY() * scale + origin.y * scale);
        boolean directHpose = anchor.hposeX() != 0.0F || anchor.hposeY() != 0.0F || anchor.hposeZ() != 0.0F;
        return new Mount(center, 0.0F, translateY, 0.0F,
                yaw, scale, false, directHpose,
                (float) origin.x, (float) origin.y, (float) origin.z,
                anchor.poseX(), anchor.poseY(), anchor.poseZ(),
                anchor.hposeX(), anchor.hposeY(), anchor.hposeZ());
    }

    /** Mount frame of the circuit (line insulator) of a placed pole. */
    public static Mount circuitMount(SupportPoleBlockEntity pole) {
        return circuitMount(pole, 0);
    }

    /** Mount frame of the circuit (line insulator) of one side of a placed pole. */
    public static Mount circuitMount(SupportPoleBlockEntity pole, int side) {
        if (pole == null || !pole.hasSide(side)) {
            return null;
        }
        SupportSelection selection = new SupportSelection(pole.poleId(), pole.rodIds(),
                pole.circuitId(), pole.doubleSide(), SupportSelection.DEFAULT_HEIGHT,
                pole.anchorId(), pole.anchorMirror());
        SupportType circuit = selection.circuit();
        if (circuit == null) {
            return null;
        }
        BlockPos pos = pole.getBlockPos();
        Vec3 center = new Vec3(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
        double dx = 0.0D;
        double dz = 0.0D;
        Vec3 node = pole.node(side);
        if (node != null) {
            dx = node.x - center.x;
            dz = node.z - center.z;
        }
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        boolean hasArm = horizontal >= 1.0E-4D;
        float armYaw = hasArm ? (float) Math.atan2(dx / horizontal, dz / horizontal) : 0.0F;
        return circuitMount(selection.pole(), circuit, armYaw, hasArm, pole.gaugeScale(side), center);
    }

    /**
     * Mount frame for the circuit model. Its authored {@code base} anchor is
     * placed on the column's top point and the body points away from the
     * registration arm, so it never shares the contact-wire side of the pole.
     * The circuit's {@code pose} is a valid wire endpoint just like the arm's
     * pose.
     */
    public static Mount circuitMount(SupportType poleType, SupportType circuitType,
                                     float armYaw, boolean hasArm, float gaugeScale, Vec3 center) {
        if (poleType == null || circuitType == null || center == null) {
            return null;
        }
        ObjModelRenderer.Anchor anchor = ObjModelRenderer.anchor(circuitType.model());
        if (anchor == null) {
            return null;
        }
        Vec3 origin = ObjModelRenderer.origin(circuitType.model());
        float scale = circuitType.scale() * gaugeScale;
        float mastTop = ObjModelRenderer.maxY(poleType.model()) * poleType.scale() * gaugeScale;
        float yaw = hasArm ? armYaw + (float) Math.PI : 0.0F;
        float translateY = mastTop - (ObjModelRenderer.maxY(circuitType.model()) - (float) origin.y) * scale;
        return new Mount(center,
                0.0F, translateY, 0.0F,
                yaw, scale, false, false,
                (float) origin.x, (float) origin.y, (float) origin.z,
                anchor.poseX(), anchor.poseY(), anchor.poseZ(),
                0.0F, 0.0F, 0.0F);
    }

    /**
     * Mount frame for one arm. OBJ 原始原点对准方块中心，pose 对准接触网节点高度。
     */
    public static Mount mount(SupportType poleType, SupportType rodType, Vec3 nodeWorld, Vec3 center,
                              float gaugeScale) {
        if (rodType == null || nodeWorld == null) {
            return null;
        }
        ObjModelRenderer.Anchor anchor = ObjModelRenderer.anchor(rodType.model());
        if (anchor == null) {
            return null;
        }
        Vec3 origin = ObjModelRenderer.origin(rodType.model());
        float scale = rodType.scale() * gaugeScale;
        Vec3 nodeLocal = nodeWorld.subtract(center);
        double horizontal = Math.sqrt(nodeLocal.x * nodeLocal.x + nodeLocal.z * nodeLocal.z);
        double directionX = horizontal < 1.0E-4D ? 0.0D : nodeLocal.x / horizontal;
        double directionZ = horizontal < 1.0E-4D ? 1.0D : nodeLocal.z / horizontal;
        // pose世界Y = translateY + (poseY - originY) * scale = nodeLocal.y
        // → translateY = nodeLocal.y - pose原始Y * scale
        // pose原始Y = poseY - originY
        float translateY = (float) (nodeLocal.y - (anchor.poseY() - origin.y) * scale);
        return new Mount(center,
                0.0F, translateY, 0.0F,
                (float) Math.atan2(directionX, directionZ), scale, false, false,
                (float) origin.x, (float) origin.y, (float) origin.z,
                anchor.poseX(), anchor.poseY(), anchor.poseZ(),
                anchor.hposeX(), anchor.hposeY(), anchor.hposeZ());
    }

    /**
     * Column surface radius at the arm's mounting height. The whole-model bbox
     * is far wider (base flange), so the trunk is sampled over the band the
     * bracket actually covers.
     */
    public static float thickness(SupportType poleType, float height, float band, float gaugeScale) {
        if (poleType == null || poleType.scale() <= 0.0F) {
            return 0.0F;
        }
        float scale = poleType.scale() * gaugeScale;
        return Math.max(0.05F, ObjModelRenderer.horizontalRadiusAt(poleType.model(),
                height / scale, band / scale) * scale);
    }
}
