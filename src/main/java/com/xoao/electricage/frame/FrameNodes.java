package com.xoao.electricage.frame;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import com.xoao.electricage.client.ObjModelRenderer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * World positions of the wire ports of soft cross-span nodes.
 *
 * <p>Mirrors the placement used by the node renderer, so a wire wired to a
 * node ends exactly on the model: the model is moved by its anchor group
 * ({@code op} / {@code pose}) and the port offset is rotated with it.</p>
 *
 * <p>Every {@code pose} / {@code poseN} group is exposed as its own port; a
 * model without any pose group exposes {@code hpose} instead.</p>
 */
public final class FrameNodes {
    /** One exposed port of a node: the model group name and its world point. */
    public record Port(String group, Vec3 point) {
    }

    private FrameNodes() {
    }

    /** All wire ports of one node, in authored pose order. */
    public static List<Port> ports(Level level, BlockPos columnPos, String trackName) {
        FramePoleBlockEntity column = column(level, columnPos);
        FramePoleBlockEntity mate = column == null ? null : mate(level, column);
        FrameTrackData track = track(column, trackName);
        if (column == null || mate == null || track == null) {
            return List.of();
        }
        String model = modelOf(track);
        if (model == null) {
            return List.of();
        }
        List<Port> result = new ArrayList<>();
        for (String group : contactGroups(model)) {
            Vec3 point = point(column, mate, track, group);
            if (point != null) {
                result.add(new Port(group, point));
            }
        }
        return result;
    }

    /** One named port of a node in world space. */
    public static Vec3 point(Level level, BlockPos columnPos, String trackName, String group) {
        FramePoleBlockEntity column = column(level, columnPos);
        FramePoleBlockEntity mate = column == null ? null : mate(level, column);
        FrameTrackData track = track(column, trackName);
        if (column == null || mate == null || track == null) {
            return null;
        }
        return point(column, mate, track, resolveGroup(modelOf(track), group));
    }

    /** First exposed contact group, used for links saved before groups existed. */
    private static String resolveGroup(String model, String group) {
        if (group != null && !group.isEmpty()) {
            return group;
        }
        if (model == null) {
            return "";
        }
        List<String> groups = contactGroups(model);
        return groups.isEmpty() ? "" : groups.get(0);
    }

    /**
     * Messenger attachment that belongs to one contact port. {@code poseN}
     * pairs with {@code hposeN} when present, otherwise the plain {@code hpose};
     * a node whose only port is {@code hpose} has no separate messenger.
     */
    public static Vec3 messengerPoint(Level level, BlockPos columnPos, String trackName,
                                      String contactGroup) {
        FramePoleBlockEntity column = column(level, columnPos);
        FramePoleBlockEntity mate = column == null ? null : mate(level, column);
        FrameTrackData track = track(column, trackName);
        if (column == null || mate == null || track == null) {
            return null;
        }
        String model = modelOf(track);
        String contact = resolveGroup(model, contactGroup);
        String group = messengerGroupFor(model, contact);
        return group == null ? null : point(column, mate, track, group);
    }

    /**
     * Messenger point of one port. An {@code hpose} port is already the
     * messenger; a {@code poseN} port pairs with {@code hposeN}, falling back
     * to its own pose when the model has no messenger group.
     */
    public static Vec3 messengerOf(Level level, BlockPos columnPos, String trackName, String group) {
        if (group != null && group.toLowerCase(java.util.Locale.ROOT).startsWith("hpose")) {
            return point(level, columnPos, trackName, group);
        }
        Vec3 paired = messengerPoint(level, columnPos, trackName, group);
        return paired != null ? paired : point(level, columnPos, trackName, group);
    }

    /** World point of one model group of a known column pair and track row. */
    public static Vec3 point(FramePoleBlockEntity column, FramePoleBlockEntity mate,
                             FrameTrackData track, String group) {
        if (column == null || mate == null || track == null || group == null || group.isEmpty()) {
            return null;
        }
        if (track.platform() || track.nonElectric() || track.offset() < 0.0D) {
            return null;
        }
        String nodeType = track.nodeType();
        if (nodeType == null || nodeType.isEmpty()) {
            return null;
        }
        FrameTypeRegistry.FrameType type = FrameTypeRegistry.byId(FrameTypeRegistry.Kind.NODE, nodeType);
        if (type == null) {
            return null;
        }
        String model = type.model();
        ObjModelRenderer.Bounds anchor = bounds(model, anchorGroup(model));
        ObjModelRenderer.Bounds target = bounds(model, group);
        if (anchor == null || target == null) {
            return null;
        }

        Vec3 upperL = attachment(column, true);
        Vec3 upperR = attachment(mate, true);
        if (upperL == null || upperR == null) {
            return null;
        }
        double dx = mate.getBlockPos().getX() - column.getBlockPos().getX();
        double dz = mate.getBlockPos().getZ() - column.getBlockPos().getZ();
        double spanLength = Math.sqrt(dx * dx + dz * dz);
        if (spanLength < 1.0E-4D) {
            return null;
        }
        Vec3 axis = new Vec3(upperR.x - upperL.x, 0.0D, upperR.z - upperL.z);
        if (axis.length() < 1.0E-4D) {
            return null;
        }
        axis = axis.normalize();

        // Same orientation rules as FrameNodeRenderer: offsets in the table are
        // measured from the left column, so the right column mirrors them.
        boolean mirrored = column.right();
        double raw = Math.max(0.0D, Math.min(1.0D, track.offset() / spanLength));
        double u = mirrored ? 1.0D - raw : raw;
        Vec3 frame = upperL.add(upperR.subtract(upperL).scale(u));
        Vec3 lateral = mirrored ? axis.scale(-1.0D) : axis;
        Vec3 poseCenter = center(anchor);
        double stagger = (track.reverse() ? 3.0D : 1.0D) * track.pull() / 1000.0D;
        Vec3 contact = new Vec3(
                frame.x + lateral.x * stagger,
                column.getBlockPos().getY() + track.contactHeight(),
                frame.z + lateral.z * stagger);
        double yaw = Math.atan2(lateral.x, lateral.z) + (track.reverse() ? Math.PI : 0.0D);

        Vec3 offset = center(target).subtract(poseCenter);
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        return new Vec3(
                contact.x + offset.x * cos + offset.z * sin,
                contact.y + offset.y,
                contact.z - offset.x * sin + offset.z * cos);
    }

    private static FramePoleBlockEntity column(Level level, BlockPos pos) {
        return level != null && pos != null
                && level.getBlockEntity(pos) instanceof FramePoleBlockEntity column ? column : null;
    }

    private static FramePoleBlockEntity mate(Level level, FramePoleBlockEntity column) {
        BlockPos matePos = column.mate();
        if (matePos == null || !level.isLoaded(matePos)) {
            return null;
        }
        return level.getBlockEntity(matePos) instanceof FramePoleBlockEntity mate ? mate : null;
    }

    private static FrameTrackData track(FramePoleBlockEntity column, String name) {
        if (column == null || name == null) {
            return null;
        }
        for (FrameTrackData candidate : column.tracks()) {
            if (candidate.name().equals(name)) {
                return candidate;
            }
        }
        return null;
    }

    private static String modelOf(FrameTrackData track) {
        String nodeType = track == null ? null : track.nodeType();
        if (nodeType == null || nodeType.isEmpty()) {
            return null;
        }
        FrameTypeRegistry.FrameType type = FrameTypeRegistry.byId(FrameTypeRegistry.Kind.NODE, nodeType);
        return type == null ? null : type.model();
    }

    private static ObjModelRenderer.Bounds bounds(String model, String group) {
        return group == null ? null : ObjModelRenderer.groupBounds(model, group);
    }

    private static Vec3 center(ObjModelRenderer.Bounds b) {
        return new Vec3((b.minX() + b.maxX()) * 0.5D,
                (b.minY() + b.maxY()) * 0.5D,
                (b.minZ() + b.maxZ()) * 0.5D);
    }

    /** Placement anchor of the node model, matching the renderer's priority. */
    private static String anchorGroup(String model) {
        List<String> names = ObjModelRenderer.groupNames(model);
        if (names.contains("op")) {
            return "op";
        }
        if (names.contains("pose")) {
            return "pose";
        }
        String numbered = smallestNumbered(names, "pose");
        if (numbered != null) {
            return numbered;
        }
        return names.contains("pose_dis") ? "pose_dis" : null;
    }

    /** Every pose/poseN group, or hpose when the model has no pose at all. */
    private static List<String> contactGroups(String model) {
        List<String> names = ObjModelRenderer.groupNames(model);
        List<String> result = new ArrayList<>();
        if (names.contains("pose")) {
            result.add("pose");
        }
        TreeMap<Integer, String> numbered = new TreeMap<>();
        for (String name : names) {
            Integer index = numberedSuffix(name, "pose");
            if (index != null) {
                numbered.put(index, name);
            }
        }
        result.addAll(numbered.values());
        if (result.isEmpty()) {
            String messenger = messengerGroup(model);
            if (messenger != null) {
                result.add(messenger);
            }
        }
        return result;
    }

    /** Messenger group that pairs with one contact port. */
    private static String messengerGroupFor(String model, String contactGroup) {
        if (model == null || contactGroup == null || !contactGroup.startsWith("pose")) {
            return null;
        }
        List<String> names = ObjModelRenderer.groupNames(model);
        String suffix = contactGroup.substring("pose".length());
        if (!suffix.isEmpty()) {
            String direct = "hpose" + suffix;
            if (names.contains(direct)) {
                return direct;
            }
        }
        if (names.contains("hpose")) {
            return "hpose";
        }
        return smallestNumbered(names, "hpose");
    }

    private static String messengerGroup(String model) {
        List<String> names = ObjModelRenderer.groupNames(model);
        if (names.contains("hpose")) {
            return "hpose";
        }
        return smallestNumbered(names, "hpose");
    }

    private static String smallestNumbered(List<String> names, String prefix) {
        String best = null;
        int bestIndex = Integer.MAX_VALUE;
        for (String name : names) {
            Integer index = numberedSuffix(name, prefix);
            if (index != null && index < bestIndex) {
                bestIndex = index;
                best = name;
            }
        }
        return best;
    }

    /** Numeric suffix of {@code prefix1} / {@code prefix.001}, or {@code null}. */
    private static Integer numberedSuffix(String name, String prefix) {
        if (!name.startsWith(prefix)) {
            return null;
        }
        String suffix = name.substring(prefix.length());
        if (suffix.startsWith(".")) {
            suffix = suffix.substring(1);
        }
        if (suffix.isEmpty()) {
            return null;
        }
        try {
            return Integer.parseInt(suffix);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    /** Rope attachment point of one column, in world space. */
    private static Vec3 attachment(FramePoleBlockEntity column, boolean upper) {
        String model = modelOf(column);
        String group = upper
                ? (column.right() ? "hsoild_reverse" : "hsoild_normal")
                : (column.right() ? "lsoild_reverse" : "lsoild_normal");
        ObjModelRenderer.Bounds bounds = ObjModelRenderer.groupBounds(model, group);
        if (bounds == null) {
            return null;
        }
        double yaw = Math.toRadians(column.yaw());
        double localZ = bounds.minZ();
        BlockPos pos = column.getBlockPos();
        return new Vec3(pos.getX() + 0.5D + localZ * Math.sin(yaw),
                pos.getY() + (upper ? column.upperHeight() : column.lowerHeight()),
                pos.getZ() + 0.5D + localZ * Math.cos(yaw));
    }

    private static String modelOf(FramePoleBlockEntity column) {
        String id = column.right() ? column.rightColumnType() : column.leftColumnType();
        FrameTypeRegistry.FrameType type = FrameTypeRegistry.byId(FrameTypeRegistry.Kind.COLUMN, id);
        if (type == null) {
            type = FrameTypeRegistry.defaultType(FrameTypeRegistry.Kind.COLUMN);
        }
        return type == null ? "" : type.model();
    }
}
