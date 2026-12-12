package com.xoao.electricage.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.client.ObjModelRenderer.Bounds;
import com.xoao.electricage.client.ObjModelRenderer.GroupReadout;
import com.xoao.electricage.item.WrenchActionPayload;
import com.xoao.electricage.support.SupportPoleBlockEntity;
import com.xoao.electricage.support.SupportRegistry;
import com.xoao.electricage.support.SupportType;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * IR Control/Readout behaviour for switch models. Geometry is driven directly
 * by the object-name morphemes; no Animatrix clip is needed for a door or a
 * translating toggle.
 */
@EventBusSubscriber(modid = IRElectricAge.MODID, value = Dist.CLIENT)
public final class ReadoutControls {
    private static final double PICK_DISTANCE = 8.0D;
    private static final long SEND_INTERVAL_MS = 80L;
    private static final Map<String, List<Control>> MODELS = new HashMap<>();

    private static Drag drag;
    private static long lastSent;

    private ReadoutControls() {
    }

    /** Per-group matrices in original OBJ space, ready to merge with Animatrix. */
    public static Map<String, Matrix4f> transforms(SupportType type, SupportPoleBlockEntity pole) {
        if (type == null || pole == null) {
            return Map.of();
        }
        Map<String, Matrix4f> result = new HashMap<>();
        for (Control control : controls(type.model())) {
            float value = drag != null && drag.pole == pole
                    && drag.control.key().equalsIgnoreCase(control.key())
                    ? drag.value : pole.controlPosition(control.key());
            Matrix4f matrix = control.matrix(value);
            for (Part part : control.parts()) {
                result.put(part.name(), matrix);
            }
        }
        return result;
    }

    public static void clear() {
        MODELS.clear();
        drag = null;
    }

    /** Starts a click/drag before vanilla can begin breaking the anchor block. */
    @SubscribeEvent
    public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != null) {
            return;
        }
        if (drag != null) {
            event.setCanceled(true);
            return;
        }
        Hit hit = pick(minecraft.player);
        if (hit == null) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(true);
        Control control = hit.control();
        SupportPoleBlockEntity pole = hit.pole();
        float value = pole.controlPosition(control.key());
        if (control.toggle()) {
            value = value >= 0.5F ? 0.0F : 1.0F;
            pole.setControlPosition(control.key(), value);
            send(pole, control, value);
            return;
        }
        Vec3 center = worldCenter(pole, hit.switchType(), control, value);
        drag = new Drag(pole, hit.switchType(), control, value, control.press(),
                lookPoint(minecraft.player, center));
        if (control.press()) {
            drag.value = 1.0F;
            pole.setControlPosition(control.key(), 1.0F);
            send(pole, control, 1.0F);
        }
    }

    /** Look-vector dragging equivalent to IR Control.clientMovementDelta. */
    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || drag == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        boolean down = player != null && minecraft.screen == null && minecraft.getWindow() != null
                && org.lwjgl.glfw.GLFW.glfwGetMouseButton(minecraft.getWindow().getWindow(),
                org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
        if (!down || drag.pole.isRemoved()) {
            if (drag.press) {
                drag.value = 0.0F;
                drag.pole.setControlPosition(drag.control.key(), 0.0F);
            }
            send(drag.pole, drag.control, drag.value);
            drag = null;
            return;
        }
        if (drag.press) {
            return;
        }

        Vec3 center = worldCenter(drag.pole, drag.switchType, drag.control, drag.value);
        Vec3 current = lookPoint(player, center);
        Vec3 movement = current.subtract(drag.lastLook);
        drag.lastLook = current;
        double length = movement.length();
        if (length < 1.0E-7D) {
            return;
        }

        float applied = Math.min(0.1F, (float) length);
        Vec3 grabbed = center.add(movement);
        Vec3 next = worldCenter(drag.pole, drag.switchType, drag.control, drag.value + applied);
        Vec3 previous = worldCenter(drag.pole, drag.switchType, drag.control, drag.value - applied);
        double nextDistance = grabbed.distanceTo(next);
        double previousDistance = grabbed.distanceTo(previous);
        double divisor = nextDistance < previousDistance ? nextDistance : previousDistance;
        if (divisor < 1.0E-8D) {
            return;
        }
        float delta = (float) (applied * length / divisor);
        delta = nextDistance < previousDistance ? delta : -delta;
        if (!Float.isFinite(delta)) {
            return;
        }
        drag.value = Math.max(0.0F, Math.min(1.0F, drag.value + delta));
        drag.pole.setControlPosition(drag.control.key(), drag.value);
        long now = System.currentTimeMillis();
        if (now - lastSent >= SEND_INTERVAL_MS) {
            send(drag.pole, drag.control, drag.value);
        }
    }

    private static void send(SupportPoleBlockEntity pole, Control control, float value) {
        lastSent = System.currentTimeMillis();
        WrenchActionPayload.send(WrenchActionPayload.CONTROL, pole.getBlockPos(),
                Math.round(Math.max(0.0F, Math.min(1.0F, value)) * 100.0F),
                InteractionHand.MAIN_HAND, "", control.key());
    }

    private static Hit pick(Player player) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(PICK_DISTANCE));
        Hit nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (SupportPoleBlockEntity pole : SupportPoleRenderer.poles()) {
            if (pole.isRemoved() || pole.switchId().isEmpty()) {
                continue;
            }
            SupportType switchType = SupportRegistry.get(pole.switchId());
            if (switchType == null) {
                continue;
            }
            for (Control control : controls(switchType.model())) {
                if (control.noInteract()) {
                    continue;
                }
                float value = pole.controlPosition(control.key());
                Matrix4f world = worldMatrix(pole, switchType, control, value);
                if (world == null) {
                    continue;
                }
                for (Part part : control.parts()) {
                    AABB box = worldBounds(part.bounds(), world);
                    Optional<Vec3> clipped = box.inflate(0.025D).clip(eye, end);
                    if (clipped.isEmpty()) {
                        continue;
                    }
                    double distance = eye.distanceToSqr(clipped.get());
                    if (distance < nearestDistance) {
                        nearestDistance = distance;
                        nearest = new Hit(pole, switchType, control);
                    }
                }
            }
        }
        return nearest;
    }

    private static Vec3 lookPoint(Player player, Vec3 controlCenter) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        double distance = 1.0D + eye.add(look).distanceTo(controlCenter);
        return eye.add(look.scale(distance));
    }

    private static Vec3 worldCenter(SupportPoleBlockEntity pole, SupportType switchType,
                                    Control control, float value) {
        Matrix4f world = worldMatrix(pole, switchType, control, value);
        return world == null ? Vec3.ZERO : transform(control.center(), world);
    }

    /** Mount pose followed by the control matrix, including OBJ normalisation. */
    private static Matrix4f worldMatrix(SupportPoleBlockEntity pole, SupportType switchType,
                                        Control control, float value) {
        Matrix4f mount = mountMatrix(pole, switchType);
        if (mount == null) {
            return null;
        }
        Vec3 origin = ObjModelRenderer.origin(switchType.model());
        return mount.mul(new Matrix4f().translation((float) origin.x, (float) origin.y, (float) origin.z))
                .mul(control.matrix(value))
                .mul(new Matrix4f().translation((float) -origin.x, (float) -origin.y, (float) -origin.z));
    }

    /** Must match SupportAssemblyRenderer.drawSwitch exactly. */
    private static Matrix4f mountMatrix(SupportPoleBlockEntity entity, SupportType switchType) {
        SupportType pole = SupportRegistry.get(entity.poleId());
        if (pole == null) {
            return null;
        }
        BlockPos pos = entity.getBlockPos();
        double centerX = pos.getX() + 0.5D;
        double centerZ = pos.getZ() + 0.5D;
        Vec3 node = entity.node().subtract(centerX, pos.getY(), centerZ);
        float yaw = 0.0F;
        double horizontal = Math.sqrt(node.x * node.x + node.z * node.z);
        if (horizontal >= 1.0E-4D) {
            yaw = (float) Math.atan2(node.x, node.z);
        }
        float gaugeScale = Math.max(0.01F, entity.gaugeScale());
        float mastTop = ObjModelRenderer.maxY(pole.model()) * pole.scale() * gaugeScale;
        ObjModelRenderer.Point point = ObjModelRenderer.point(switchType.model(), "pose");
        Vec3 pose = point == null ? ObjModelRenderer.origin(switchType.model())
                : new Vec3(point.x(), point.y(), point.z());
        float scale = switchType.scale() * gaugeScale;
        return new Matrix4f().translation((float) centerX, (float) (pos.getY() + mastTop), (float) centerZ)
                .rotateY(yaw)
                .scale(scale)
                .translate((float) -pose.x, (float) -pose.y, (float) -pose.z);
    }

    private static AABB worldBounds(Bounds bounds, Matrix4f world) {
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;
        for (int corner = 0; corner < 8; corner++) {
            Vec3 point = transform(new Vec3(
                    (corner & 1) == 0 ? bounds.minX() : bounds.maxX(),
                    (corner & 2) == 0 ? bounds.minY() : bounds.maxY(),
                    (corner & 4) == 0 ? bounds.minZ() : bounds.maxZ()), world);
            minX = Math.min(minX, point.x);
            minY = Math.min(minY, point.y);
            minZ = Math.min(minZ, point.z);
            maxX = Math.max(maxX, point.x);
            maxY = Math.max(maxY, point.y);
            maxZ = Math.max(maxZ, point.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static Vec3 transform(Vec3 point, Matrix4f matrix) {
        Vector3f transformed = matrix.transformPosition(new Vector3f(
                (float) point.x, (float) point.y, (float) point.z));
        return new Vec3(transformed.x(), transformed.y(), transformed.z());
    }

    private static List<Control> controls(String model) {
        List<Control> cached = MODELS.get(model);
        if (cached != null) {
            return cached;
        }
        List<GroupReadout> groups = ObjModelRenderer.readouts(model);
        Map<String, Builder> builders = new LinkedHashMap<>();
        Map<String, String> ids = new HashMap<>();
        Vec3 origin = ObjModelRenderer.origin(model);
        for (GroupReadout group : groups) {
            if (!candidate(group)) {
                continue;
            }
            String id = group.component().toUpperCase(Locale.ROOT);
            String key = group.controlGroup().isEmpty() ? id
                    : group.controlGroup().toUpperCase(Locale.ROOT);
            Builder builder = builders.computeIfAbsent(key.toLowerCase(Locale.ROOT), ignored -> new Builder(key));
            ids.put(id, key.toLowerCase(Locale.ROOT));
            builder.toggle |= id.startsWith("TOGGLE") || token(group, "TOGGLE");
            builder.press |= token(group, "PRESS");
            builder.invert |= token(group, "INVERT");
            builder.noInteract |= token(group, "NOTOUCH") || token(group, "NOINTERACT");
            parseOffset(builder, group);
            parseTranslations(builder, group);
            int rotation = rotationToken(group);
            if (rotation >= 0) {
                builder.degrees = number(group.tokens().get(rotation + 1));
                Bounds bounds = ObjModelRenderer.groupBounds(model, group.group());
                Vec3 normal = ObjModelRenderer.groupNormal(model, group.group());
                if (bounds != null && normal != null) {
                    builder.pivot = new Vec3(
                            (bounds.minX() + bounds.maxX()) * 0.5D - origin.x,
                            (bounds.minY() + bounds.maxY()) * 0.5D - origin.y,
                            (bounds.minZ() + bounds.maxZ()) * 0.5D - origin.z);
                    builder.axis = normal;
                }
            }
        }
        for (GroupReadout group : groups) {
            String key = ids.get(group.component().toUpperCase(Locale.ROOT));
            Builder builder = key == null ? null : builders.get(key);
            if (builder == null || rotationToken(group) >= 0) {
                continue;
            }
            Bounds bounds = ObjModelRenderer.groupBounds(model, group.group());
            if (bounds != null) {
                builder.parts.add(new Part(group.group().toLowerCase(Locale.ROOT), bounds));
            }
        }
        List<Control> parsed = new ArrayList<>();
        for (Builder builder : builders.values()) {
            if (!builder.parts.isEmpty()) {
                parsed.add(builder.build());
            }
        }
        List<Control> result = List.copyOf(parsed);
        MODELS.put(model, result);
        return result;
    }

    private static boolean candidate(GroupReadout group) {
        String component = group.component().toUpperCase(Locale.ROOT);
        if (component.startsWith("DOOR") || component.startsWith("READOUT")
                || component.startsWith("CONTROL")) {
            return true;
        }
        for (String token : group.tokens()) {
            String upper = token.toUpperCase(Locale.ROOT);
            if (upper.equals("ROT") || upper.equals("TL") || upper.equals("SCALE")
                    || upper.equals("TOGGLE") || upper.equals("PRESS") || upper.equals("HIDE")
                    || upper.equals("CG") || upper.equals("LCG") || upper.equals("INVERT")
                    || upper.equals("NOTOUCH") || upper.equals("NOINTERACT")) {
                return true;
            }
        }
        return false;
    }

    private static boolean token(GroupReadout group, String wanted) {
        for (String token : group.tokens()) {
            if (token.equalsIgnoreCase(wanted)) {
                return true;
            }
        }
        return false;
    }

    private static int rotationToken(GroupReadout group) {
        for (int i = 0; i + 1 < group.tokens().size(); i++) {
            if (group.tokens().get(i).equalsIgnoreCase("ROT")
                    && !Float.isNaN(number(group.tokens().get(i + 1)))) {
                return i;
            }
        }
        return -1;
    }

    private static void parseOffset(Builder builder, GroupReadout group) {
        for (int i = 0; i + 1 < group.tokens().size(); i++) {
            if (group.tokens().get(i).equalsIgnoreCase("OFFSET")) {
                float value = number(group.tokens().get(i + 1));
                if (!Float.isNaN(value)) {
                    builder.offset = value;
                }
            }
        }
    }

    /**
     * 解析 {@code TL_<距离>_<轴>}，轴按 <b>Blender 习惯</b>书写。
     *
     * <p>Blender 默认的 OBJ 导出会做 Z-up → Y-up 转换，所以名字里的轴要先换算
     * 到 OBJ 空间再作用到顶点上：{@code X→X}、{@code Y→-Z}、{@code Z→Y}。
     * 另外原版 IR 的正则不接受负号，这里放宽成 {@code -Y} / {@code +Y}。</p>
     */
    private static void parseTranslations(Builder builder, GroupReadout group) {
        for (int i = 0; i + 2 < group.tokens().size(); i++) {
            if (!group.tokens().get(i).equalsIgnoreCase("TL")) {
                continue;
            }
            float value = number(group.tokens().get(i + 1));
            if (Float.isNaN(value)) {
                continue;
            }
            String axis = group.tokens().get(i + 2).toUpperCase(Locale.ROOT);
            double sign = axis.startsWith("-") ? -1.0D : 1.0D;
            String unsigned = axis.startsWith("-") || axis.startsWith("+") ? axis.substring(1) : axis;
            Vec3 translation = switch (unsigned) {
                case "X" -> new Vec3(value * sign, 0.0D, 0.0D);
                case "Y" -> new Vec3(0.0D, 0.0D, -value * sign);
                case "Z" -> new Vec3(0.0D, value * sign, 0.0D);
                default -> Vec3.ZERO;
            };
            builder.translation = builder.translation.add(translation);
        }
    }

    private static float number(String text) {
        try {
            return Float.parseFloat(text);
        } catch (NumberFormatException exception) {
            return Float.NaN;
        }
    }

    private record Part(String name, Bounds bounds) {
    }

    private record Control(String key, List<Part> parts, Vec3 center, Vec3 pivot, Vec3 axis,
                           float degrees, Vec3 translation, boolean invert, float offset,
                           boolean toggle, boolean press, boolean noInteract) {
        private Matrix4f matrix(float position) {
            float value = Math.max(0.0F, Math.min(1.0F, position)) + offset;
            value = invert ? 1.0F - value : value;
            Matrix4f matrix = new Matrix4f().translation(
                    (float) translation.x * value,
                    (float) translation.y * value,
                    (float) translation.z * value);
            if (pivot != null && axis != null && axis.lengthSqr() > 1.0E-8D) {
                matrix.translate((float) pivot.x, (float) pivot.y, (float) pivot.z)
                        .rotate((float) Math.toRadians(value * degrees),
                                new Vector3f((float) axis.x, (float) axis.y, (float) axis.z))
                        .translate((float) -pivot.x, (float) -pivot.y, (float) -pivot.z);
            }
            return matrix;
        }
    }

    private static final class Builder {
        private final String key;
        private final List<Part> parts = new ArrayList<>();
        private Vec3 pivot;
        private Vec3 axis;
        private float degrees;
        private Vec3 translation = Vec3.ZERO;
        private boolean invert;
        private float offset;
        private boolean toggle;
        private boolean press;
        private boolean noInteract;

        private Builder(String key) {
            this.key = key;
        }

        private Control build() {
            double x = 0.0D;
            double y = 0.0D;
            double z = 0.0D;
            for (Part part : parts) {
                x += (part.bounds().minX() + part.bounds().maxX()) * 0.5D;
                y += (part.bounds().minY() + part.bounds().maxY()) * 0.5D;
                z += (part.bounds().minZ() + part.bounds().maxZ()) * 0.5D;
            }
            int count = parts.size();
            return new Control(key, List.copyOf(parts), new Vec3(x / count, y / count, z / count),
                    pivot, axis, degrees, translation, invert, offset, toggle, press, noInteract);
        }
    }

    private record Hit(SupportPoleBlockEntity pole, SupportType switchType, Control control) {
    }

    private static final class Drag {
        private final SupportPoleBlockEntity pole;
        private final SupportType switchType;
        private final Control control;
        private final boolean press;
        private float value;
        private Vec3 lastLook;

        private Drag(SupportPoleBlockEntity pole, SupportType switchType, Control control,
                     float value, boolean press, Vec3 lastLook) {
            this.pole = pole;
            this.switchType = switchType;
            this.control = control;
            this.value = value;
            this.press = press;
            this.lastLook = lastLook;
        }
    }
}
