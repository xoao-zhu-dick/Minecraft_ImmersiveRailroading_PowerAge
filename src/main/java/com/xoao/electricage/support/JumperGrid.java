package com.xoao.electricage.support;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.xoao.electricage.client.ObjModelRenderer;

import net.minecraft.world.phys.Vec3;

/**
 * Geometry helpers for the jumper-clamp ("grid") models.
 *
 * <p>A grid OBJ is authored around two master groups: {@code pose} sits on the
 * contact wire and {@code cable} on the messenger wire; the groups
 * {@code pose_*}/{@code cable_*} follow their master, {@code hang} is stretched
 * vertically between them, and {@code inN} is the terminal that ties to the
 * switch output {@code outN} with the same number.</p>
 */
public final class JumperGrid {
    private static final double SAG_RATIO = 0.0075D;
    private static final double SAG_MIN = 0.05D;
    private static final double SAG_MAX = 0.8D;

    private JumperGrid() {
    }

    /** Group names of a grid model, lower case as authored. */
    public static List<String> groupNames(String model) {
        return ObjModelRenderer.groupNames(model);
    }

    /** Terminals {@code inN} of a grid model, in authored order. */
    public static List<String> inGroups(String model) {
        List<String> result = new ArrayList<>();
        for (String name : ObjModelRenderer.groupNames(model)) {
            if (isInGroup(name)) {
                result.add(name);
            }
        }
        return result;
    }

    /** Groups that follow the contact-wire master ({@code pose}, {@code pose_1}, ...). */
    public static List<String> poseGroups(String model) {
        List<String> result = new ArrayList<>();
        for (String name : ObjModelRenderer.groupNames(model)) {
            if (name.startsWith("pose")) {
                result.add(name);
            }
        }
        return result;
    }

    /** One dropper pair; both groups must share the same number suffix. */
    public record Dropper(String poseIn, String cableOut) {
    }

    /**
     * Dropper pairs by number: {@code pose_in}↔{@code cable_out},
     * {@code pose_in1}↔{@code cable_out1}. A {@code cable_out2} without a
     * matching {@code pose_in2} is ignored instead of being tied to the wrong
     * clamp.
     */
    public static List<Dropper> droppers(String model) {
        Map<String, String> poseIns = new HashMap<>();
        for (String name : groupNames(model)) {
            if (name.startsWith("pose_in")) {
                poseIns.put(name.substring("pose_in".length()), name);
            }
        }
        List<Dropper> result = new ArrayList<>();
        for (String name : groupNames(model)) {
            if (name.startsWith("cable_out")) {
                String poseIn = poseIns.get(name.substring("cable_out".length()));
                if (poseIn != null) {
                    result.add(new Dropper(poseIn, name));
                }
            }
        }
        return result;
    }

    /** Groups that follow the messenger master ({@code cable}, {@code cable_1}, {@code in1}, ...). */
    public static List<String> cableGroups(String model) {
        List<String> result = new ArrayList<>();
        for (String name : ObjModelRenderer.groupNames(model)) {
            if (name.startsWith("cable") || isInGroup(name)) {
                result.add(name);
            }
        }
        return result;
    }

    public static boolean isInGroup(String group) {
        return group != null && group.startsWith("in") && group.length() > 2
                && group.substring(2).chars().allMatch(Character::isDigit);
    }

    /** Numeric suffix of {@code in11}/{@code out11}; {@code null} when absent. */
    public static String digits(String group, String prefix) {
        if (group == null || prefix == null || group.length() <= prefix.length()
                || !group.startsWith(prefix)) {
            return null;
        }
        String suffix = group.substring(prefix.length());
        if (suffix.isEmpty() || !suffix.chars().allMatch(Character::isDigit)) {
            return null;
        }
        return suffix;
    }

    /** Centre of one model group in normalized model space, or {@code null}. */
    public static Vec3 groupCenter(String model, String group) {
        ObjModelRenderer.Bounds bounds = ObjModelRenderer.groupBounds(model, group);
        if (bounds == null) {
            return null;
        }
        return new Vec3((bounds.minX() + bounds.maxX()) * 0.5D,
                (bounds.minY() + bounds.maxY()) * 0.5D,
                (bounds.minZ() + bounds.maxZ()) * 0.5D);
    }

    /** Centre of a group's lowest vertices, used as a dropper attachment point. */
    public static Vec3 lowestPoint(String model, String group) {
        return ObjModelRenderer.groupLowestPoint(model, group);
    }

    /** Contact-wire master point ({@code pose}), falling back to the model origin. */
    public static Vec3 poseAnchor(String model) {
        ObjModelRenderer.Point point = ObjModelRenderer.point(model, "pose");
        if (point != null) {
            return new Vec3(point.x(), point.y(), point.z());
        }
        Vec3 first = groupCenter(model, "pose_1");
        return first != null ? first : ObjModelRenderer.origin(model);
    }

    /** Messenger master point ({@code cable}), falling back to the pose anchor. */
    public static Vec3 cableAnchor(String model) {
        Vec3 cable = groupCenter(model, "cable");
        if (cable != null) {
            return cable;
        }
        Vec3 fallback = groupCenter(model, "cable_1");
        return fallback != null ? fallback : poseAnchor(model);
    }

    /** Highest point of the contact-wire groups, or {@code null}. */
    public static Double maxY(String model, List<String> groups) {
        Double max = null;
        for (String group : groups) {
            ObjModelRenderer.Bounds bounds = ObjModelRenderer.groupBounds(model, group);
            if (bounds == null) {
                continue;
            }
            max = max == null ? bounds.maxY() : Math.max(max, bounds.maxY());
        }
        return max;
    }

    /** Lowest point of the messenger groups, or {@code null}. */
    public static Double minY(String model, List<String> groups) {
        Double min = null;
        for (String group : groups) {
            ObjModelRenderer.Bounds bounds = ObjModelRenderer.groupBounds(model, group);
            if (bounds == null) {
                continue;
            }
            min = min == null ? bounds.minY() : Math.min(min, bounds.minY());
        }
        return min;
    }

    /**
     * Messenger-wire point at {@code t}, using the same sag as the built-in
     * catenary so a clamp always sits exactly on the drawn wire.
     */
    public static Vec3 messengerPoint(Vec3 fromMessenger, Vec3 toMessenger,
                                      Vec3 contactA, Vec3 contactB, double t) {
        double span = fromMessenger.distanceTo(toMessenger);
        double sag = Math.max(SAG_MIN, Math.min(SAG_MAX, span * SAG_RATIO));
        double gap = Math.min(fromMessenger.y, toMessenger.y)
                - Math.max(contactA.y, contactB.y);
        if (gap > 0.0D) {
            sag = Math.min(sag, gap * 0.7D);
        }
        double drop = 4.0D * sag * t * (1.0D - t);
        return fromMessenger.add(toMessenger.subtract(fromMessenger).scale(t))
                .subtract(0.0D, drop, 0.0D);
    }
}
