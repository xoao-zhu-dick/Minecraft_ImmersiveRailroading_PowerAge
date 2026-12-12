package com.xoao.electricage.client;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.support.SupportPack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/**
 * Converts {@code .obj}, {@code .mqo} and {@code .mqoz} pack models into a
 * triangle list and draws it in the world and in the menu preview.
 *
 * <p>The single most important detail here is the vertex layout. Every entity
 * {@link RenderType} uses {@code VertexFormat.Mode.QUADS}; the buffer allocates
 * indices as {@code vertices / 4 * 6}, so the consumer must receive vertices in
 * groups of four. Emitting three vertices per triangle let the fourth slot of
 * each quad pair up with the first vertex of the next face, which stretched
 * long slivers across the mast and produced the vertical tears, holes and
 * scrambled texture mapping. Each triangle is therefore uploaded as a quad
 * whose fourth vertex repeats the third; the extra vertex is degenerate and
 * adds no visible geometry.</p>
 *
 * <p>Winding is never guessed or corrected. Only triangles that are verified to
 * have valid indices are emitted, both faces are drawn through
 * {@code entityCutoutNoCull}, and a flat up normal is used in world space so a
 * reversed face can never shade its own surface black.</p>
 */
public final class ObjModelRenderer {
    private static final Map<String, Mesh> MESHES = new HashMap<>();
    private static final Map<String, Mesh> GEOMETRY = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    private static final Map<String, ResourceLocation> TEXTURES = new HashMap<>();

    private static final float PITCH = 20.0F;
    private static final float YAW = 40.0F;
    private static final float[] LIGHT = normalize(0.35F, 0.85F, 0.45F);
    /**
     * 材质或贴图缺失时使用的纯白贴图，保证只有 OBJ 的测试模型也能显示出来。
     */
    private static final ResourceLocation WHITE_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/misc/white.png");

    private ObjModelRenderer() {
    }

    /**
     * Draws one pack model centred on the given GUI point.
     *
     * @param maxPixels    longest side of the model in GUI pixels
     * @param pixelsPerBlock shared scale cap so all previews keep their proportions
     * @return {@code false} when the model or its texture is unavailable
     */
    public static boolean render(GuiGraphics graphics, String modelPath,
                                 float centerX, float centerY,
                                 float maxPixels, float pixelsPerBlock, float modelScale) {
        Mesh mesh = mesh(modelPath);
        if (mesh == null || mesh.texture == null) {
            return false;
        }
        float extent = Math.max(mesh.sizeX, Math.max(mesh.sizeY, mesh.sizeZ));
        if (extent <= 0.0F || modelScale <= 0.0F) {
            return false;
        }
        // Both terms are pixels per model unit: the first fits the preview box,
        // the second keeps every part at the same real-world scale.
        float scale = Math.min(maxPixels / extent, pixelsPerBlock * modelScale);
        if (scale <= 0.0F) {
            return false;
        }

        PoseStack poseStack = graphics.pose();
        MultiBufferSource.BufferSource buffers = graphics.bufferSource();
        VertexConsumer consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(mesh.texture));

        poseStack.pushPose();
        poseStack.translate(centerX, centerY, 100.0D);
        poseStack.scale(scale, -scale, scale);
        poseStack.mulPose(Axis.XP.rotationDegrees(PITCH));
        poseStack.mulPose(Axis.YP.rotationDegrees(YAW));
        poseStack.translate(-mesh.centerX, -mesh.centerY, -mesh.centerZ);
        Matrix4f matrix = poseStack.last().pose();

        // The GUI has no depth buffer, so submit far triangles first and let
        // the nearest one paint over them.
        int triangleCount = mesh.positions.length / 9;
        float[] depth = new float[triangleCount];
        Integer[] order = new Integer[triangleCount];
        Vector4f center = new Vector4f();
        for (int triangle = 0; triangle < triangleCount; triangle++) {
            int p = triangle * 9;
            center.set((mesh.positions[p] + mesh.positions[p + 3] + mesh.positions[p + 6]) / 3.0F,
                    (mesh.positions[p + 1] + mesh.positions[p + 4] + mesh.positions[p + 7]) / 3.0F,
                    (mesh.positions[p + 2] + mesh.positions[p + 5] + mesh.positions[p + 8]) / 3.0F,
                    1.0F);
            matrix.transform(center);
            depth[triangle] = center.z();
            order[triangle] = triangle;
        }
        Arrays.sort(order, (a, b) -> Float.compare(depth[b], depth[a]));
        for (int triangle : order) {
            emitQuad(consumer, matrix, mesh, triangle, 0, 0, 0, 255, LightTexture.FULL_BRIGHT,
                    true, false);
        }
        poseStack.popPose();
        graphics.flush();
        return true;
    }

    /**
     * Draws one model at the current pose origin in world space, keeping the
     * model's own size and orientation.
     *
     * @param translucent {@code true} draws with alpha blending (ghost preview)
     * @return the render type that was used, or {@code null} when unavailable
     */
    public static RenderType renderWorld(PoseStack poseStack, MultiBufferSource buffers, String modelPath,
                                         float red, float green, float blue, float alpha,
                                         int light, boolean translucent) {
        return renderWorld(poseStack, buffers, modelPath, null,
                red, green, blue, alpha, light, translucent);
    }

    /** All object names of one model, in authored order. */
    public static java.util.List<String> groupNames(String modelPath) {
        Mesh mesh = mesh(modelPath);
        if (mesh == null) {
            return java.util.List.of();
        }
        java.util.List<String> names = new java.util.ArrayList<>(mesh.groups.size());
        for (Group group : mesh.groups) {
            names.add(group.name);
        }
        return names;
    }

    /**
     * 原版 IR READOUT 词元的解析结果。
     *
     * <p>IR 把组件类型和修饰符全部编码在 OBJ 的 {@code o}/{@code g} 名字里，
     * 用下划线分隔，例如 {@code DOOR1_ROT_90}、{@code TOGGLE3_TL_.01_-Y}、
     * {@code BOGEY_FRONT_RANGE_0_180}。这里只做解析并暴露出去，不驱动任何行为。</p>
     *
     * @param group           原始物体名
     * @param component       第一段，通常是组件类型（{@code DOOR1}、{@code TOGGLE3}…）
     * @param tokens          下划线切分后的全部词元
     * @param rotationDegrees {@code ROT_<角度>} 的角度，未声明为 {@link Float#NaN}
     * @param controlGroup    {@code CG_<名>} 或 {@code LCG_<名>} 的控制组名
     * @param rangeMin        {@code _RANGE_min_max} 的下界，未声明为 {@link Float#NaN}
     * @param rangeMax        {@code _RANGE_min_max} 的上界，未声明为 {@link Float#NaN}
     * @param flags           识别到的修饰符（GLOBAL / INVERT / FULLBRIGHT / TOGGLE）
     */
    public record GroupReadout(String group, String component, java.util.List<String> tokens,
                               float rotationDegrees, String controlGroup,
                               float rangeMin, float rangeMax, java.util.Set<String> flags) {
    }

    /** 解析一个模型全部物体名里的 READOUT 词元，按 OBJ 书写顺序返回。 */
    public static java.util.List<GroupReadout> readouts(String modelPath) {
        Mesh mesh = geometry(modelPath);
        if (mesh == null) {
            return java.util.List.of();
        }
        java.util.List<GroupReadout> result = new java.util.ArrayList<>(mesh.groups.size());
        for (Group group : mesh.groups) {
            result.add(readout(group.rawName));
        }
        return result;
    }

    private static GroupReadout readout(String raw) {
        String name = raw == null ? "" : raw;
        String[] tokens = name.split("_");
        String component = tokens.length == 0 ? name : tokens[0];
        float rotation = Float.NaN;
        float rangeMin = Float.NaN;
        float rangeMax = Float.NaN;
        String controlGroup = "";
        java.util.Set<String> flags = new java.util.LinkedHashSet<>();
        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i].toUpperCase(Locale.ROOT);
            switch (token) {
                case "CG", "LCG" -> {
                    if (i + 1 < tokens.length) {
                        controlGroup = tokens[i + 1];
                    }
                }
                case "ROT" -> {
                    if (i + 1 < tokens.length) {
                        rotation = number(tokens[i + 1]);
                    }
                }
                case "RANGE" -> {
                    if (i + 2 < tokens.length) {
                        rangeMin = number(tokens[i + 1]);
                        rangeMax = number(tokens[i + 2]);
                    }
                }
                case "GLOBAL" -> flags.add("GLOBAL");
                case "INVERT" -> flags.add("INVERT");
                case "FULLBRIGHT" -> flags.add("FULLBRIGHT");
                case "TOGGLE" -> flags.add("TOGGLE");
                default -> {
                }
            }
        }
        return new GroupReadout(name, component, java.util.List.of(tokens), rotation,
                controlGroup, rangeMin, rangeMax, java.util.Set.copyOf(flags));
    }

    private static float number(String text) {
        try {
            return Float.parseFloat(text);
        } catch (NumberFormatException exception) {
            return Float.NaN;
        }
    }

    /** IR 的 ROT 面只是转轴标记，不是可见几何体。 */
    private static boolean isRotationMarker(String rawName) {
        String[] tokens = rawName.split("_");
        for (int i = 0; i + 1 < tokens.length; i++) {
            if (tokens[i].equalsIgnoreCase("ROT") && !Float.isNaN(number(tokens[i + 1]))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Draws only the named object groups of one model at the current pose.
     *
     * <p>Group names are matched in lower case; a {@code null} collection draws
     * the whole model. Parts such as the upper/lower retaining-rope clamps are
     * authored at a fixed height in the column, so the caller brackets each
     * group set in its own pose translation.</p>
     */
    public static RenderType renderWorld(PoseStack poseStack, MultiBufferSource buffers, String modelPath,
                                         Collection<String> groups,
                                         float red, float green, float blue, float alpha,
                                         int light, boolean translucent) {
        return renderWorld(poseStack, buffers, modelPath, groups, null,
                red, green, blue, alpha, light, translucent);
    }

    /**
     * 同上，但允许每个面组先做一次局部变换（Animatrix 的一帧）。
     *
     * @param transforms 小写面组名 → 原始 OBJ 空间的 4x4 矩阵；没有条目则不变换
     */
    public static RenderType renderWorld(PoseStack poseStack, MultiBufferSource buffers, String modelPath,
                                         Collection<String> groups, Map<String, Matrix4f> transforms,
                                         float red, float green, float blue, float alpha,
                                         int light, boolean translucent) {
        Mesh mesh = mesh(modelPath);
        if (mesh == null || mesh.texture == null) {
            return null;
        }
        // Both faces are drawn so a face wound inward cannot leave a hole;
        // the flat up normal keeps the diffuse term even on both sides.
        RenderType type = translucent
                ? RenderType.entityTranslucent(mesh.texture)
                : RenderType.entityCutoutNoCull(mesh.texture);
        VertexConsumer consumer = buffers.getBuffer(type);
        Matrix4f matrix = poseStack.last().pose();
        int r = color(red);
        int g = color(green);
        int b = color(blue);
        int a = color(alpha);
        boolean animate = transforms != null && !transforms.isEmpty() && !mesh.groups.isEmpty();
        if (groups == null && !animate && !mesh.hasRotationMarkers) {
            int triangleCount = mesh.positions.length / 9;
            for (int triangle = 0; triangle < triangleCount; triangle++) {
                emitQuad(consumer, matrix, mesh, triangle, r, g, b, a, light, false, true);
            }
            return type;
        }
        Vector3f scratch = new Vector3f();
        for (Group group : mesh.groups) {
            if ((groups != null && !groups.contains(group.name)) || isRotationMarker(group.rawName)) {
                continue;
            }
            Matrix4f transform = null;
            if (animate) {
                Matrix4f raw = transforms.get(group.name);
                if (raw != null) {
                    // 归一化时整模型被平移过，矩阵要作用在原始坐标上。
                    transform = new Matrix4f().translation(mesh.originX, mesh.originY, mesh.originZ)
                            .mul(raw)
                            .mul(new Matrix4f().translation(-mesh.originX, -mesh.originY, -mesh.originZ));
                }
            }
            for (int triangle = group.triStart; triangle < group.triEnd; triangle++) {
                emitQuad(consumer, matrix, mesh, triangle, r, g, b, a, light, false, true,
                        transform, scratch);
            }
        }
        return type;
    }

    /** Centre height of one named group in normalized model space. */
    public static float groupCenterY(String modelPath, String group) {
        Mesh mesh = geometry(modelPath);
        Group found = mesh == null ? null : findGroup(mesh, group);
        if (found == null || !found.hasBounds) {
            return 0.0F;
        }
        return (found.minY + found.maxY) * 0.5F;
    }

    /** Normalized bounding box of one named group, or {@code null}. */
    public static Bounds groupBounds(String modelPath, String group) {
        Mesh mesh = geometry(modelPath);
        Group found = mesh == null ? null : findGroup(mesh, group);
        if (found == null || !found.hasBounds) {
            return null;
        }
        return new Bounds(found.minX, found.minY, found.minZ,
                found.maxX, found.maxY, found.maxZ);
    }

    /** One group's bounds in normalized model space. */
    public record Bounds(float minX, float minY, float minZ,
                         float maxX, float maxY, float maxZ) {
    }

    /**
     * 一个面组的平均法线，用作 IR {@code ROT} 标记的转轴。
     *
     * <p>无封口的小方块标记（例如 {@code DOOR1_ROT_-90}）法线会互相抵消成零，
     * 这时按各轴法线绝对值和挑出主轴，再用该轴上的有符号和定方向，结果不受
     * 导出时面序变化影响。</p>
     */
    public static Vec3 groupNormal(String modelPath, String group) {
        Mesh mesh = geometry(modelPath);
        Group found = mesh == null ? null : findGroup(mesh, group);
        if (found == null || found.triEnd <= found.triStart) {
            return null;
        }
        double x = 0.0D;
        double y = 0.0D;
        double z = 0.0D;
        double ax = 0.0D;
        double ay = 0.0D;
        double az = 0.0D;
        for (int triangle = found.triStart; triangle < found.triEnd; triangle++) {
            int p = triangle * 9;
            double nx = mesh.normals[p];
            double ny = mesh.normals[p + 1];
            double nz = mesh.normals[p + 2];
            x += nx;
            y += ny;
            z += nz;
            ax += Math.abs(nx);
            ay += Math.abs(ny);
            az += Math.abs(nz);
        }
        double length = Math.sqrt(x * x + y * y + z * z);
        if (length >= 1.0E-4D) {
            return new Vec3(x / length, y / length, z / length);
        }
        if (ax < 1.0E-8D && ay < 1.0E-8D && az < 1.0E-8D) {
            return null;
        }
        // 法线抵消：取绝对值和最大的那根轴，符号优先用有符号和，其次用第一个面。
        int component;
        double signed;
        if (ax >= ay && ax >= az) {
            component = 0;
            signed = x;
        } else if (ay >= az) {
            component = 1;
            signed = y;
        } else {
            component = 2;
            signed = z;
        }
        if (Math.abs(signed) < 1.0E-6D) {
            signed = mesh.normals[found.triStart * 9 + component];
        }
        if (Math.abs(signed) < 1.0E-6D) {
            return null;
        }
        double sign = Math.signum(signed);
        return new Vec3(component == 0 ? sign : 0.0D,
                component == 1 ? sign : 0.0D,
                component == 2 ? sign : 0.0D);
    }

    /**
     * Centre of the lowest vertices of one group in normalized model space.
     * Used to attach a dropper to the underside of a cable clamp.
     */
    public static Vec3 groupLowestPoint(String modelPath, String group) {
        Mesh mesh = geometry(modelPath);
        Group found = mesh == null ? null : findGroup(mesh, group);
        if (found == null || !found.hasBounds) {
            return null;
        }
        // 有些端子只用线段（无三角面），例如 cable_out1/pose_in1；
        // 用包围盒中心的 x/z 和最低 y 作为挂点。
        if (found.triEnd <= found.triStart) {
            return new Vec3((found.minX + found.maxX) * 0.5D, found.minY,
                    (found.minZ + found.maxZ) * 0.5D);
        }
        float band = 0.001F;
        double x = 0.0D;
        double y = 0.0D;
        double z = 0.0D;
        int count = 0;
        for (int triangle = found.triStart; triangle < found.triEnd; triangle++) {
            for (int corner = 0; corner < 3; corner++) {
                int p = (triangle * 3 + corner) * 3;
                if (mesh.positions[p + 1] <= found.minY + band) {
                    x += mesh.positions[p];
                    y += mesh.positions[p + 1];
                    z += mesh.positions[p + 2];
                    count++;
                }
            }
        }
        if (count == 0) {
            return null;
        }
        return new Vec3(x / count, y / count, z / count);
    }

    /**
     * Uploads one triangle as a quad, repeating the third vertex in the fourth
     * slot. The entity vertex format requires vertices in groups of four.
     */
    private static void emitQuad(VertexConsumer consumer, Matrix4f matrix, Mesh mesh, int triangle,
                                 int red, int green, int blue, int alpha, int light,
                                 boolean shaded, boolean flatNormal) {
        emitQuad(consumer, matrix, mesh, triangle, red, green, blue, alpha, light,
                shaded, flatNormal, null, null);
    }

    /** 同上，可先对顶点做一次模型空间变换（Animatrix 播放）。 */
    private static void emitQuad(VertexConsumer consumer, Matrix4f matrix, Mesh mesh, int triangle,
                                 int red, int green, int blue, int alpha, int light,
                                 boolean shaded, boolean flatNormal,
                                 Matrix4f transform, Vector3f scratch) {
        int base = triangle * 3;
        for (int slot = 0; slot < 4; slot++) {
            int vertex = base + (slot < 3 ? slot : 2);
            int p = vertex * 3;
            int q = vertex * 2;
            float nx = flatNormal ? 0.0F : mesh.normals[p];
            float ny = flatNormal ? 1.0F : mesh.normals[p + 1];
            float nz = flatNormal ? 0.0F : mesh.normals[p + 2];
            float x = mesh.positions[p];
            float y = mesh.positions[p + 1];
            float z = mesh.positions[p + 2];
            if (transform != null && scratch != null) {
                scratch.set(x, y, z);
                transform.transformPosition(scratch);
                x = scratch.x();
                y = scratch.y();
                z = scratch.z();
            }
            consumer.addVertex(matrix, x, y, z);
            if (shaded) {
                int level = Math.max(0, Math.min(255, (int) (shade(nx, ny, nz) * 255.0F)));
                consumer.setColor(level, level, level, 255);
            } else {
                consumer.setColor(red, green, blue, alpha);
            }
            consumer.setUv(mesh.uvs[q], 1.0F - mesh.uvs[q + 1]);
            consumer.setOverlay(OverlayTexture.NO_OVERLAY);
            consumer.setLight(light);
            consumer.setNormal(nx, ny, nz);
        }
    }

    private static int color(float value) {
        return Math.max(0, Math.min(255, Math.round(value * 255.0F)));
    }

    /** Highest model-space Y, used to hang parts from the top of a column. */
    public static float maxY(String modelPath) {
        Mesh mesh = mesh(modelPath);
        return mesh == null ? 0.0F : mesh.maxY;
    }

    /** Opaque world render type of one model, or {@code null} when unavailable. */
    public static RenderType worldRenderType(String modelPath) {
        Mesh mesh = mesh(modelPath);
        if (mesh == null || mesh.texture == null) {
            return null;
        }
        return RenderType.entityCutoutNoCull(mesh.texture);
    }

    /** 原始模型原点在归一化模型坐标中的位置。 */
    public static Vec3 origin(String modelPath) {
        Mesh mesh = geometry(modelPath);
        return mesh == null ? Vec3.ZERO : new Vec3(mesh.originX, mesh.originY, mesh.originZ);
    }

    /**
     * Largest horizontal distance from the vertical axis over one model-space
     * height band, used to rest a part against the column surface.
     *
     * <p>The whole-model extent is useless for this purpose: a column's base
     * flange is far wider than its trunk, so using the bbox radius leaves a
     * visible gap at the arm height. Sampling the band the bracket actually
     * covers gives the real surface radius there.</p>
     */
    public static float horizontalRadiusAt(String modelPath, float centerY, float halfBand) {
        Mesh mesh = geometry(modelPath);
        if (mesh == null) {
            return 0.0F;
        }
        float band = Math.max(0.0F, halfBand);
        float low = centerY - band;
        float high = centerY + band;
        float radius = 0.0F;
        float[] positions = mesh.positions;
        for (int i = 0; i < positions.length; i += 3) {
            float y = positions[i + 1];
            if (y < low || y > high) {
                continue;
            }
            float x = positions[i];
            float z = positions[i + 2];
            float distance = (float) Math.sqrt(x * x + z * z);
            if (distance > radius) {
                radius = distance;
            }
        }
        return radius > 0.0F ? radius : Math.max(mesh.sizeX, mesh.sizeZ) * 0.5F;
    }

    /**
     * Attachment anchors authored into an OBJ through the object names
     * {@code base}, {@code pose} and {@code hpose}, expressed in the same
     * centred model space as the rendered mesh. Each named object contributes
     * the centre of its own bounding box, so exporters that cannot store a
     * single vertex still work.
     *
     * @return {@code null} when the model has no usable base/pose pair
     */
    public static Anchor anchor(String modelPath) {
        Mesh mesh = geometry(modelPath);
        if (mesh == null || !mesh.hasAnchors) {
            return null;
        }
        return new Anchor(mesh.baseX, mesh.baseY, mesh.baseZ,
                mesh.poseX, mesh.poseY, mesh.poseZ,
                mesh.hposeX, mesh.hposeY, mesh.hposeZ,
                Math.max(mesh.sizeX, mesh.sizeZ) * 0.5F);
    }

    /**
     * Anchor geometry that also accepts models whose two wire points are
     * marked with the frame objects {@code h_std} / {@code l_std} instead of
     * {@code pose} / {@code hpose} (the 1:2 pulley tensioner). The lower
     * marker becomes the contact-wire point and the higher one the messenger
     * point, matching the layout of the other anchor models.
     *
     * @return {@code null} when the model has no base object at all
     */
    public static Anchor anchorLoose(String modelPath) {
        Mesh mesh = geometry(modelPath);
        if (mesh == null) {
            return null;
        }
        if (mesh.hasAnchors) {
            return anchor(modelPath);
        }
        if (!mesh.baseFound) {
            return null;
        }
        Group first = findGroup(mesh, "h_std");
        Group second = findGroup(mesh, "l_std");
        if (first != null && !first.hasBounds) {
            first = null;
        }
        if (second != null && !second.hasBounds) {
            second = null;
        }
        Group contact;
        Group messenger = null;
        if (first != null && second != null) {
            boolean firstLower = (first.minY + first.maxY) <= (second.minY + second.maxY);
            contact = firstLower ? first : second;
            messenger = firstLower ? second : first;
        } else {
            contact = first != null ? first : second;
        }
        if (contact == null) {
            return null;
        }
        return new Anchor(mesh.baseX, mesh.baseY, mesh.baseZ,
                centerX(contact), centerY(contact), centerZ(contact),
                messenger == null ? 0.0F : centerX(messenger),
                messenger == null ? 0.0F : centerY(messenger),
                messenger == null ? 0.0F : centerZ(messenger),
                Math.max(mesh.sizeX, mesh.sizeZ) * 0.5F);
    }

    private static float centerX(Group group) {
        return (group.minX + group.maxX) * 0.5F;
    }

    private static float centerY(Group group) {
        return (group.minY + group.maxY) * 0.5F;
    }

    private static float centerZ(Group group) {
        return (group.minZ + group.maxZ) * 0.5F;
    }

    /**
     * Model-space anchors plus the horizontal radius. {@code pose} is the
     * contact-wire attachment, {@code hpose} the messenger-wire attachment.
     */
    public record Anchor(float baseX, float baseY, float baseZ,
                         float poseX, float poseY, float poseZ,
                         float hposeX, float hposeY, float hposeZ, float radius) {
    }

    /** One named attachment point in normalized model space. */
    public record Point(float x, float y, float z) {
    }

    /**
     * Named attachment point ({@code pose}, {@code hpose}, {@code pose1},
     * {@code hpose1}, {@code pose2}, {@code hpose2}), or {@code null}.
     */
    public static Point point(String modelPath, String name) {
        Mesh mesh = geometry(modelPath);
        if (mesh == null) {
            return null;
        }
        String key = name.toLowerCase(Locale.ROOT);
        if (!mesh.anchorNames.contains(key)) {
            return null;
        }
        float[] value = mesh.points.get(key);
        return value == null ? null : new Point(value[0], value[1], value[2]);
    }

    private static boolean isAnchorName(String name) {
        return switch (name) {
            case "pose", "hpose", "pose1", "hpose1", "pose2", "hpose2" -> true;
            default -> false;
        };
    }

    /** Drops parsed meshes and uploaded textures; call on resource reload. */
    public static void clear() {
        MESHES.clear();
        GEOMETRY.clear();
        FAILED.clear();
        TEXTURES.clear();
    }

    private static Mesh mesh(String modelPath) {
        Mesh cached = MESHES.get(modelPath);
        if (cached != null) {
            return cached;
        }
        if (FAILED.contains(modelPath)) {
            return null;
        }
        Mesh parsed = parse(modelPath, true);
        if (parsed == null) {
            FAILED.add(modelPath);
            return null;
        }
        MESHES.put(modelPath, parsed);
        return parsed;
    }

    private static Mesh parse(String modelPath, boolean withTexture) {
        byte[] data = SupportPack.read(modelPath);
        if (data == null) {
            return null;
        }
        data = maybeInflate(data);
        String text = new String(data, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        if (text.startsWith("Metasequoia Document")) {
            return parseMqo(modelPath, text, withTexture);
        }
        return parseObj(modelPath, text, withTexture);
    }

    /**
     * Geometry-only variant used by the server to resolve {@code base}/{@code
     * pose}/{@code hpose} anchors. Loading textures needs the client texture
     * manager, so the attachment points must not depend on it.
     */
    private static Mesh geometry(String modelPath) {
        Mesh cached = GEOMETRY.get(modelPath);
        if (cached != null) {
            return cached;
        }
        if (FAILED.contains(modelPath)) {
            return null;
        }
        Mesh parsed = parse(modelPath, false);
        if (parsed == null) {
            FAILED.add(modelPath);
            return null;
        }
        GEOMETRY.put(modelPath, parsed);
        return parsed;
    }

    /** Inflates a zlib/gzip wrapped model (used by some {@code .mqoz} exporters). */
    private static byte[] maybeInflate(byte[] data) {
        if (data.length < 2) {
            return data;
        }
        int first = data[0] & 0xFF;
        int second = data[1] & 0xFF;
        boolean zlib = first == 0x78 && (second == 0x01 || second == 0x9C || second == 0xDA);
        boolean gzip = first == 0x1F && second == 0x8B;
        boolean zip = first == 0x50 && second == 0x4B;
        if (zip) {
            // Metasequoia 4 wraps the model in a small zip (.mqoz) together
            // with a thumbnail.
            try (ZipInputStream stream = new ZipInputStream(new ByteArrayInputStream(data))) {
                ZipEntry entry;
                while ((entry = stream.getNextEntry()) != null) {
                    String name = entry.getName().toLowerCase(Locale.ROOT);
                    if (name.endsWith(".mqo") || name.endsWith(".mqoz")) {
                        byte[] inner = stream.readAllBytes();
                        if (inner.length > 0) {
                            return inner;
                        }
                    }
                }
            } catch (IOException exception) {
                return data;
            }
            return data;
        }
        if (!zlib && !gzip) {
            return data;
        }
        try (InputStream stream = gzip
                ? new GZIPInputStream(new ByteArrayInputStream(data))
                : new InflaterInputStream(new ByteArrayInputStream(data))) {
            return stream.readAllBytes();
        } catch (IOException exception) {
            return data;
        }
    }

    private static Mesh parseObj(String modelPath, String text, boolean withTexture) {
        List<float[]> positions = new ArrayList<>();
        List<float[]> uvs = new ArrayList<>();
        FloatList trianglePositions = new FloatList();
        FloatList triangleUvs = new FloatList();
        FloatList triangleNormals = new FloatList();
        String object = "";
        boolean skipFaces = false;
        int baseStart = -1;
        int baseEnd = -1;
        int poseStart = -1;
        int poseEnd = -1;
        int hposeStart = -1;
        int hposeEnd = -1;
        int pose1Start = -1;
        int pose1End = -1;
        int hpose1Start = -1;
        int hpose1End = -1;
        int pose2Start = -1;
        int pose2End = -1;
        int hpose2Start = -1;
        int hpose2End = -1;
        // Object name of every group plus the triangle index where it starts,
        // so a single model can be drawn group by group.
        List<String> groupNames = new ArrayList<>();
        List<Integer> groupStarts = new ArrayList<>();
        // Vertex index where each object starts, so vertex-only marker groups
        // (the invisible *_dis anchors) still get a usable centre.
        List<Integer> groupVertexStarts = new ArrayList<>();

        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            String[] parts = line.split("\\s+");
            switch (parts[0]) {
                case "o", "g" -> {
                    int size = positions.size();
                    switch (object.toLowerCase(Locale.ROOT)) {
                        case "base" -> {
                            if (baseStart >= 0 && baseEnd < 0) {
                                baseEnd = size;
                            }
                        }
                        case "pose" -> {
                            if (poseStart >= 0 && poseEnd < 0) {
                                poseEnd = size;
                            }
                        }
                        case "hpose" -> {
                            if (hposeStart >= 0 && hposeEnd < 0) {
                                hposeEnd = size;
                            }
                        }
                        case "pose1" -> {
                            if (pose1Start >= 0 && pose1End < 0) {
                                pose1End = size;
                            }
                        }
                        case "hpose1" -> {
                            if (hpose1Start >= 0 && hpose1End < 0) {
                                hpose1End = size;
                            }
                        }
                        case "pose2" -> {
                            if (pose2Start >= 0 && pose2End < 0) {
                                pose2End = size;
                            }
                        }
                        case "hpose2" -> {
                            if (hpose2Start >= 0 && hpose2End < 0) {
                                hpose2End = size;
                            }
                        }
                        default -> {
                        }
                    }
                    object = parts.length > 1 ? parts[1].trim() : "";
                    String objLower = object.toLowerCase(Locale.ROOT);
                    // 原始大小写保留给 READOUT 词元解析，渲染匹配仍用小写。
                    groupNames.add(object);
                    groupStarts.add(trianglePositions.size() / 9);
                    groupVertexStarts.add(positions.size());
                    // Attachment markers are invisible, never rendered.
                    skipFaces = isAnchorName(objLower);
                    switch (objLower) {
                        case "base" -> {
                            if (baseStart < 0) {
                                baseStart = size;
                            }
                        }
                        case "pose" -> {
                            if (poseStart < 0) {
                                poseStart = size;
                            }
                        }
                        case "hpose" -> {
                            if (hposeStart < 0) {
                                hposeStart = size;
                            }
                        }
                        case "pose1" -> {
                            if (pose1Start < 0) {
                                pose1Start = size;
                            }
                        }
                        case "hpose1" -> {
                            if (hpose1Start < 0) {
                                hpose1Start = size;
                            }
                        }
                        case "pose2" -> {
                            if (pose2Start < 0) {
                                pose2Start = size;
                            }
                        }
                        case "hpose2" -> {
                            if (hpose2Start < 0) {
                                hpose2Start = size;
                            }
                        }
                        default -> {
                        }
                    }
                }
                case "v" -> {
                    if (parts.length < 4) {
                        break;
                    }
                    positions.add(new float[] {Float.parseFloat(parts[1]), Float.parseFloat(parts[2]),
                            Float.parseFloat(parts[3])});
                }
                case "vt" -> {
                    if (parts.length < 3) {
                        break;
                    }
                    uvs.add(new float[] {Float.parseFloat(parts[1]), Float.parseFloat(parts[2])});
                }
                case "f" -> {
                    if (!skipFaces) {
                        addObjFace(parts, positions, uvs,
                                trianglePositions, triangleUvs, triangleNormals);
                    }
                }
                default -> {
                }
            }
        }
        if (positions.isEmpty() || trianglePositions.size() == 0) {
            return null;
        }
        int size = positions.size();
        if (baseStart >= 0 && baseEnd < 0) {
            baseEnd = size;
        }
        if (poseStart >= 0 && poseEnd < 0) {
            poseEnd = size;
        }
        if (hposeStart >= 0 && hposeEnd < 0) {
            hposeEnd = size;
        }
        if (pose1Start >= 0 && pose1End < 0) {
            pose1End = size;
        }
        if (hpose1Start >= 0 && hpose1End < 0) {
            hpose1End = size;
        }
        if (pose2Start >= 0 && pose2End < 0) {
            pose2End = size;
        }
        if (hpose2Start >= 0 && hpose2End < 0) {
            hpose2End = size;
        }
        return finishMesh(modelPath, positions, baseStart, baseEnd, poseStart, poseEnd,
                hposeStart, hposeEnd, pose1Start, pose1End, hpose1Start, hpose1End,
                pose2Start, pose2End, hpose2Start, hpose2End,
                trianglePositions, triangleUvs, triangleNormals,
                withTexture ? texture(modelPath, text) : null, groupNames, groupStarts,
                groupVertexStarts);
    }

    private static void addObjFace(String[] parts, List<float[]> positions, List<float[]> uvs,
                                   FloatList outPositions, FloatList outUvs, FloatList outNormals) {
        int count = parts.length - 1;
        if (count < 3) {
            return;
        }
        int[] vertex = new int[count];
        int[] uv = new int[count];
        for (int i = 0; i < count; i++) {
            String[] refs = parts[i + 1].split("/", -1);
            vertex[i] = resolve(refs[0], positions.size());
            uv[i] = refs.length > 1 ? resolve(refs[1], uvs.size()) : -1;
            if (vertex[i] < 0) {
                // One bad index would shift every following vertex, so drop the
                // whole face instead of emitting a partial triangle.
                return;
            }
        }
        float[][] points = new float[count][];
        float[][] coordinates = new float[count][];
        for (int i = 0; i < count; i++) {
            points[i] = positions.get(vertex[i]);
            coordinates[i] = uv[i] >= 0 ? uvs.get(uv[i]) : null;
        }
        addPolygon(points, coordinates, count, outPositions, outUvs, outNormals);
    }

    /**
     * Parses a Metasequoia {@code .mqo} document (also covers zlib/gzip
     * wrapped {@code .mqoz} files, which are inflated before this runs).
     *
     * <p>Every object keeps local vertex indices, so a face is shifted by the
     * number of vertices read before its object.</p>
     */
    private static Mesh parseMqo(String modelPath, String text, boolean withTexture) {
        List<float[]> positions = new ArrayList<>();
        FloatList trianglePositions = new FloatList();
        FloatList triangleUvs = new FloatList();
        FloatList triangleNormals = new FloatList();
        int vertexBase = 0;
        int remaining = 0;
        int mode = 0;
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (mode == 1) {
                String[] parts = line.split("\\s+");
                if (parts.length >= 3) {
                    positions.add(new float[] {Float.parseFloat(parts[0]), Float.parseFloat(parts[1]),
                            Float.parseFloat(parts[2])});
                }
                if (--remaining <= 0) {
                    mode = 0;
                }
                continue;
            }
            if (mode == 2) {
                addMqoFace(line, vertexBase, positions, trianglePositions, triangleUvs, triangleNormals);
                if (--remaining <= 0) {
                    mode = 0;
                }
                continue;
            }
            if (line.startsWith("Object ") || line.startsWith("object ")) {
                vertexBase = positions.size();
            } else if (line.startsWith("vertex ")) {
                remaining = blockCount(line);
                mode = remaining > 0 ? 1 : 0;
            } else if (line.startsWith("face ")) {
                remaining = blockCount(line);
                mode = remaining > 0 ? 2 : 0;
            }
        }
        if (positions.isEmpty() || trianglePositions.size() == 0) {
            return null;
        }
        return finishMesh(modelPath, positions, -1, -1, -1, -1, -1, -1,
                -1, -1, -1, -1, -1, -1, -1, -1,
                trianglePositions, triangleUvs, triangleNormals,
                withTexture ? mqoTexture(modelPath, text) : null, null, null, null);
    }

    private static void addMqoFace(String line, int vertexBase, List<float[]> positions,
                                   FloatList outPositions, FloatList outUvs, FloatList outNormals) {
        int open = line.indexOf("V(");
        int close = open < 0 ? -1 : line.indexOf(')', open);
        if (close < 0) {
            return;
        }
        String[] tokens = line.substring(open + 2, close).trim().split("\\s+");
        int count = tokens.length;
        if (count < 3) {
            return;
        }
        int[] index = new int[count];
        for (int i = 0; i < count; i++) {
            int value;
            try {
                value = Integer.parseInt(tokens[i]) + vertexBase;
            } catch (NumberFormatException exception) {
                return;
            }
            if (value < 0 || value >= positions.size()) {
                return;
            }
            index[i] = value;
        }
        float[] uv = null;
        int uvOpen = line.indexOf("UV(");
        if (uvOpen >= 0) {
            int uvClose = line.indexOf(')', uvOpen);
            if (uvClose > uvOpen) {
                String[] values = line.substring(uvOpen + 3, uvClose).trim().split("\\s+");
                if (values.length >= count * 2) {
                    uv = new float[count * 2];
                    try {
                        for (int i = 0; i < count * 2; i++) {
                            uv[i] = Float.parseFloat(values[i]);
                        }
                    } catch (NumberFormatException exception) {
                        uv = null;
                    }
                }
            }
        }
        float[][] points = new float[count][];
        float[][] coordinates = new float[count][];
        for (int i = 0; i < count; i++) {
            points[i] = positions.get(index[i]);
            coordinates[i] = uv == null ? null : new float[] {uv[i * 2], uv[i * 2 + 1]};
        }
        addPolygon(points, coordinates, count, outPositions, outUvs, outNormals);
    }

    /**
     * Emits one polygon as triangles that all share the same face normal.
     *
     * <p>Triangles are emitted directly, quads are split along their shorter
     * diagonal, and larger polygons are fanned from their average vertex so a
     * concave outline cannot produce a triangle cutting across the face.</p>
     */
    private static void addPolygon(float[][] points, float[][] coordinates, int count,
                                   FloatList outPositions, FloatList outUvs, FloatList outNormals) {
        float[] normal = newellNormal(points, count);
        if (count == 3) {
            emitTriangle(points, coordinates, 0, 1, 2, normal, outPositions, outUvs, outNormals);
            return;
        }
        if (count == 4) {
            if (squaredDistance(points[0], points[2]) <= squaredDistance(points[1], points[3])) {
                emitTriangle(points, coordinates, 0, 1, 2, normal, outPositions, outUvs, outNormals);
                emitTriangle(points, coordinates, 0, 2, 3, normal, outPositions, outUvs, outNormals);
            } else {
                emitTriangle(points, coordinates, 0, 1, 3, normal, outPositions, outUvs, outNormals);
                emitTriangle(points, coordinates, 1, 2, 3, normal, outPositions, outUvs, outNormals);
            }
            return;
        }
        float centerX = 0.0F;
        float centerY = 0.0F;
        float centerZ = 0.0F;
        float centerU = 0.0F;
        float centerV = 0.0F;
        int uvCount = 0;
        for (int i = 0; i < count; i++) {
            centerX += points[i][0];
            centerY += points[i][1];
            centerZ += points[i][2];
            if (coordinates[i] != null) {
                centerU += coordinates[i][0];
                centerV += coordinates[i][1];
                uvCount++;
            }
        }
        centerX /= count;
        centerY /= count;
        centerZ /= count;
        if (uvCount > 0) {
            centerU /= uvCount;
            centerV /= uvCount;
        }
        for (int i = 0; i < count; i++) {
            int next = (i + 1) % count;
            outPositions.add(centerX, centerY, centerZ);
            outUvs.add(centerU, centerV);
            outNormals.add(normal[0], normal[1], normal[2]);
            addVertex(points[i], coordinates[i], normal, outPositions, outUvs, outNormals);
            addVertex(points[next], coordinates[next], normal, outPositions, outUvs, outNormals);
        }
    }

    private static void emitTriangle(float[][] points, float[][] coordinates, int a, int b, int c,
                                     float[] normal, FloatList outPositions, FloatList outUvs,
                                     FloatList outNormals) {
        addVertex(points[a], coordinates[a], normal, outPositions, outUvs, outNormals);
        addVertex(points[b], coordinates[b], normal, outPositions, outUvs, outNormals);
        addVertex(points[c], coordinates[c], normal, outPositions, outUvs, outNormals);
    }

    private static void addVertex(float[] point, float[] uv, float[] normal,
                                  FloatList outPositions, FloatList outUvs, FloatList outNormals) {
        outPositions.add(point[0], point[1], point[2]);
        if (uv == null) {
            outUvs.add(0.0F, 0.0F);
        } else {
            outUvs.add(uv[0], uv[1]);
        }
        outNormals.add(normal[0], normal[1], normal[2]);
    }

    /** Newell normal for a polygon; used so both halves of a quad shade alike. */
    private static float[] newellNormal(float[][] points, int count) {
        float nx = 0.0F;
        float ny = 0.0F;
        float nz = 0.0F;
        for (int i = 0; i < count; i++) {
            float[] a = points[i];
            float[] b = points[(i + 1) % count];
            nx += (a[1] - b[1]) * (a[2] + b[2]);
            ny += (a[2] - b[2]) * (a[0] + b[0]);
            nz += (a[0] - b[0]) * (a[1] + b[1]);
        }
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length < 1.0E-6F) {
            return new float[] {0.0F, 1.0F, 0.0F};
        }
        return new float[] {nx / length, ny / length, nz / length};
    }

    private static float squaredDistance(float[] a, float[] b) {
        float dx = a[0] - b[0];
        float dy = a[1] - b[1];
        float dz = a[2] - b[2];
        return dx * dx + dy * dy + dz * dz;
    }

    /** Builds the shared mesh: recentre horizontally and rest the model on y = 0. */
    private static Mesh finishMesh(String modelPath, List<float[]> positions,
                                   int baseStart, int baseEnd,
                                   int poseStart, int poseEnd,
                                   int hposeStart, int hposeEnd,
                                   int pose1Start, int pose1End,
                                   int hpose1Start, int hpose1End,
                                   int pose2Start, int pose2End,
                                   int hpose2Start, int hpose2End,
                                   FloatList trianglePositions, FloatList triangleUvs,
                                   FloatList triangleNormals, ResourceLocation texture,
                                   List<String> groupNames, List<Integer> groupStarts,
                                   List<Integer> groupVertexStarts) {
        Mesh mesh = new Mesh();
        mesh.positions = trianglePositions.toArray();
        mesh.uvs = triangleUvs.toArray();
        mesh.normals = triangleNormals.toArray();
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        for (int i = 0; i < mesh.positions.length; i += 3) {
            float x = mesh.positions[i];
            float y = mesh.positions[i + 1];
            float z = mesh.positions[i + 2];
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }
        float offsetX = -(minX + maxX) * 0.5F;
        float offsetZ = -(minZ + maxZ) * 0.5F;
        float offsetY = -minY;
        mesh.originX = offsetX;
        mesh.originY = offsetY;
        mesh.originZ = offsetZ;
        for (int i = 0; i < mesh.positions.length; i += 3) {
            mesh.positions[i] += offsetX;
            mesh.positions[i + 1] += offsetY;
            mesh.positions[i + 2] += offsetZ;
        }
        mesh.sizeX = maxX - minX;
        mesh.sizeY = maxY - minY;
        mesh.sizeZ = maxZ - minZ;
        mesh.maxY = maxY - minY;
        mesh.centerX = 0.0F;
        mesh.centerY = (maxY - minY) * 0.5F;
        mesh.centerZ = 0.0F;
        mesh.texture = texture != null ? texture : WHITE_TEXTURE;

        // `o base` marks the mounting body, `o pose` the wire attachment point.
        // The base anchor is the centre of the proximal (lowest Z) face.
        boolean baseFound = false;
        if (baseStart >= 0) {
            int end = baseEnd < 0 ? positions.size() : Math.min(baseEnd, positions.size());
            if (end > baseStart) {
                float faceZ = Float.MAX_VALUE;
                for (int i = baseStart; i < end; i++) {
                    faceZ = Math.min(faceZ, positions.get(i)[2]);
                }
                float sumX = 0.0F;
                float sumY = 0.0F;
                int count = 0;
                for (int i = baseStart; i < end; i++) {
                    float[] vertex = positions.get(i);
                    if (Math.abs(vertex[2] - faceZ) <= 0.01F) {
                        sumX += vertex[0];
                        sumY += vertex[1];
                        count++;
                    }
                }
                if (count > 0) {
                    mesh.baseX = sumX / count + offsetX;
                    mesh.baseY = sumY / count + offsetY;
                    mesh.baseZ = faceZ + offsetZ;
                    baseFound = true;
                }
            }
        }
        mesh.baseFound = baseFound;
        boolean poseFound = false;
        float[] pose = rangeCenter(positions, poseStart, poseEnd);
        boolean directPose = pose != null;
        if (pose == null) {
            // Support poles only read the plain pose anchor; rods that author
            // pose1/hpose1 only (switch poles) still need a usable mount.
            pose = rangeCenter(positions, pose1Start, pose1End);
        }
        if (pose != null) {
            mesh.poseX = pose[0] + offsetX;
            mesh.poseY = pose[1] + offsetY;
            mesh.poseZ = pose[2] + offsetZ;
            poseFound = true;
        }
        float[] hpose = rangeCenter(positions, hposeStart, hposeEnd);
        boolean directHpose = hpose != null;
        if (hpose == null) {
            hpose = rangeCenter(positions, hpose1Start, hpose1End);
        }
        if (hpose != null) {
            mesh.hposeX = hpose[0] + offsetX;
            mesh.hposeY = hpose[1] + offsetY;
            mesh.hposeZ = hpose[2] + offsetZ;
        }
        storePoint(mesh, "pose1", rangeCenter(positions, pose1Start, pose1End), offsetX, offsetY, offsetZ);
        storePoint(mesh, "hpose1", rangeCenter(positions, hpose1Start, hpose1End), offsetX, offsetY, offsetZ);
        storePoint(mesh, "pose2", rangeCenter(positions, pose2Start, pose2End), offsetX, offsetY, offsetZ);
        storePoint(mesh, "hpose2", rangeCenter(positions, hpose2Start, hpose2End), offsetX, offsetY, offsetZ);
        if (directPose) {
            mesh.anchorNames.add("pose");
            mesh.points.put("pose", new float[] {mesh.poseX, mesh.poseY, mesh.poseZ});
        }
        if (directHpose) {
            mesh.anchorNames.add("hpose");
            mesh.points.put("hpose", new float[] {mesh.hposeX, mesh.hposeY, mesh.hposeZ});
        }
        mesh.hasAnchors = baseFound && poseFound;
        buildGroups(mesh, positions, groupNames, groupStarts, groupVertexStarts,
                offsetX, offsetY, offsetZ);
        return mesh;
    }

    /** Records each object's triangle range and normalized bounding box. */
    private static void buildGroups(Mesh mesh, List<float[]> sourcePositions, List<String> names,
                                    List<Integer> starts, List<Integer> vertexStarts,
                                    float offsetX, float offsetY, float offsetZ) {
        if (names == null || starts == null) {
            return;
        }
        int triangleCount = mesh.positions.length / 9;
        for (int i = 0; i < names.size(); i++) {
            Group group = new Group();
            group.rawName = names.get(i);
            group.name = names.get(i).toLowerCase(Locale.ROOT);
            mesh.hasRotationMarkers |= isRotationMarker(group.rawName);
            group.triStart = Math.min(starts.get(i), triangleCount);
            group.triEnd = i + 1 < starts.size()
                    ? Math.min(starts.get(i + 1), triangleCount)
                    : triangleCount;
            int vertexStart = vertexStarts != null && i < vertexStarts.size()
                    ? vertexStarts.get(i) : -1;
            // The last group has no following marker, so its vertices run to
            // the end of the file; otherwise a trailing anchor (e.g. "pose")
            // would end up with no bounds and the node would not render.
            int vertexEnd = vertexStarts != null
                    ? (i + 1 < vertexStarts.size() ? vertexStarts.get(i + 1) : sourcePositions.size())
                    : -1;
            float minX = Float.MAX_VALUE;
            float minY = Float.MAX_VALUE;
            float minZ = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE;
            float maxY = -Float.MAX_VALUE;
            float maxZ = -Float.MAX_VALUE;
            boolean bounds = false;
            if (group.triEnd > group.triStart) {
                // Normal path: use the triangles so the result is identical to
                // the previous behaviour for ordinary models.
                for (int triangle = group.triStart; triangle < group.triEnd; triangle++) {
                    int base = triangle * 9;
                    for (int vertex = 0; vertex < 3; vertex++) {
                        int p = base + vertex * 3;
                        float x = mesh.positions[p];
                        float y = mesh.positions[p + 1];
                        float z = mesh.positions[p + 2];
                        minX = Math.min(minX, x);
                        minY = Math.min(minY, y);
                        minZ = Math.min(minZ, z);
                        maxX = Math.max(maxX, x);
                        maxY = Math.max(maxY, y);
                        maxZ = Math.max(maxZ, z);
                    }
                }
                bounds = true;
            } else if (vertexStart >= 0 && vertexEnd > vertexStart) {
                // Marker groups such as *_dis have only vertices, no faces.
                for (int vertex = vertexStart; vertex < vertexEnd
                        && vertex < sourcePositions.size(); vertex++) {
                    float[] p = sourcePositions.get(vertex);
                    minX = Math.min(minX, p[0] + offsetX);
                    minY = Math.min(minY, p[1] + offsetY);
                    minZ = Math.min(minZ, p[2] + offsetZ);
                    maxX = Math.max(maxX, p[0] + offsetX);
                    maxY = Math.max(maxY, p[1] + offsetY);
                    maxZ = Math.max(maxZ, p[2] + offsetZ);
                }
                bounds = true;
            }
            if (bounds) {
                group.minX = minX;
                group.minY = minY;
                group.minZ = minZ;
                group.maxX = maxX;
                group.maxY = maxY;
                group.maxZ = maxZ;
                group.hasBounds = true;
            }
            mesh.groups.add(group);
        }
    }

    private static Group findGroup(Mesh mesh, String name) {
        String key = name.toLowerCase(Locale.ROOT);
        for (Group group : mesh.groups) {
            if (group.name.equals(key)) {
                return group;
            }
        }
        return null;
    }

    /** Stores one named attachment point (normalized model space). */
    private static void storePoint(Mesh mesh, String name, float[] center,
                                   float offsetX, float offsetY, float offsetZ) {
        if (center == null) {
            return;
        }
        float x = center[0] + offsetX;
        float y = center[1] + offsetY;
        float z = center[2] + offsetZ;
        mesh.points.put(name, new float[] {x, y, z});
        mesh.anchorNames.add(name);
        switch (name) {
            case "pose1" -> {
                mesh.pose1X = x;
                mesh.pose1Y = y;
                mesh.pose1Z = z;
            }
            case "hpose1" -> {
                mesh.hpose1X = x;
                mesh.hpose1Y = y;
                mesh.hpose1Z = z;
            }
            case "pose2" -> {
                mesh.pose2X = x;
                mesh.pose2Y = y;
                mesh.pose2Z = z;
            }
            case "hpose2" -> {
                mesh.hpose2X = x;
                mesh.hpose2Y = y;
                mesh.hpose2Z = z;
            }
            default -> {
            }
        }
    }

    /**
     * Centre of a named object's bounding box, so a tiny quad, disc or single
     * vertex all resolve to the same attachment point.
     */
    private static float[] rangeCenter(List<float[]> positions, int start, int end) {
        if (start < 0 || end <= start) {
            return null;
        }
        int limit = Math.min(end, positions.size());
        if (limit <= start) {
            return null;
        }
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        for (int i = start; i < limit; i++) {
            float[] vertex = positions.get(i);
            minX = Math.min(minX, vertex[0]);
            minY = Math.min(minY, vertex[1]);
            minZ = Math.min(minZ, vertex[2]);
            maxX = Math.max(maxX, vertex[0]);
            maxY = Math.max(maxY, vertex[1]);
            maxZ = Math.max(maxZ, vertex[2]);
        }
        return new float[] {(minX + maxX) * 0.5F, (minY + maxY) * 0.5F, (minZ + maxZ) * 0.5F};
    }

    /** Reads the count from a line such as {@code vertex 56 {} or {@code face 108 {}}. */
    private static int blockCount(String line) {
        int first = line.indexOf(' ');
        if (first < 0) {
            return 0;
        }
        int second = line.indexOf(' ', first + 1);
        String token = second < 0 ? line.substring(first + 1) : line.substring(first + 1, second);
        try {
            return Integer.parseInt(token.trim());
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private static int resolve(String token, int size) {
        if (token.isEmpty()) {
            return -1;
        }
        int index;
        try {
            index = Integer.parseInt(token);
        } catch (NumberFormatException exception) {
            return -1;
        }
        if (index < 0) {
            index = size + index;
        } else {
            index -= 1;
        }
        return index >= 0 && index < size ? index : -1;
    }

    private static ResourceLocation texture(String modelPath, String objText) {
        String folder = "";
        int slash = modelPath.lastIndexOf('/');
        if (slash >= 0) {
            folder = modelPath.substring(0, slash + 1);
        }
        String mtlName = null;
        for (String raw : objText.split("\n")) {
            String line = raw.trim();
            if (line.startsWith("mtllib ")) {
                mtlName = lastSegment(line.substring(7).trim());
                break;
            }
        }
        if (mtlName == null) {
            mtlName = lastSegment(modelPath).replace(".obj", "") + ".mtl";
        }
        String mtl = SupportPack.readText(folder + mtlName);
        if (mtl == null) {
            // Blender can export "hang12.mtl.mtl"; fall back to the model's own
            // base name so a renamed .mtl still resolves.
            mtl = SupportPack.readText(folder + lastSegment(modelPath).replace(".obj", "") + ".mtl");
        }
        if (mtl == null) {
            return null;
        }
        String imageName = null;
        for (String raw : mtl.split("\n")) {
            String line = raw.trim();
            if (line.toLowerCase(Locale.ROOT).startsWith("map_kd ")) {
                imageName = line.substring(7).trim();
                break;
            }
        }
        if (imageName == null) {
            return null;
        }
        String fileName = lastSegment(imageName);
        // Legacy: texture lives next to the OBJ
        ResourceLocation tex = loadTexture(folder + fileName);
        if (tex == null) {
            // New format: all textures centralized in _textures/
            tex = loadTexture("_textures/" + fileName);
        }
        return tex;
    }

    /**
     * Texture for an {@code .mqo} model: the first material's {@code tex(...)}
     * entry, falling back to any image stored next to the model.
     */
    private static ResourceLocation mqoTexture(String modelPath, String text) {
        String folder = "";
        int slash = modelPath.lastIndexOf('/');
        if (slash >= 0) {
            folder = modelPath.substring(0, slash + 1);
        }
        int index = text.indexOf("tex(\"");
        while (index >= 0) {
            int end = text.indexOf("\")", index + 5);
            if (end < 0) {
                break;
            }
            String name = lastSegment(text.substring(index + 5, end).trim());
            if (!name.isEmpty()) {
                ResourceLocation loaded = loadTexture(folder + name);
                if (loaded != null) {
                    return loaded;
                }
            }
            index = text.indexOf("tex(\"", end);
        }
        String parent = folder.isEmpty() ? "" : folder.substring(0, folder.length() - 1);
        for (String candidate : SupportPack.list(parent, ".png")) {
            ResourceLocation loaded = loadTexture(candidate);
            if (loaded != null) {
                return loaded;
            }
        }
        return null;
    }

    private static ResourceLocation loadTexture(String relative) {
        ResourceLocation cached = TEXTURES.get(relative);
        if (cached != null) {
            return cached;
        }
        byte[] png = SupportPack.read(relative);
        if (png == null) {
            return null;
        }
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(IRElectricAge.MODID,
                "preview/" + relative.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_"));
        try {
            NativeImage image = NativeImage.read(new ByteArrayInputStream(png));
            DynamicTexture texture = new DynamicTexture(image);
            Minecraft.getInstance().getTextureManager().register(id, texture);
        } catch (IOException exception) {
            IRElectricAge.LOGGER.warn("Failed to load preview texture {}", relative, exception);
            return null;
        }
        TEXTURES.put(relative, id);
        return id;
    }

    private static String lastSegment(String path) {
        String cleaned = path.replace('\\', '/');
        int slash = cleaned.lastIndexOf('/');
        return slash >= 0 ? cleaned.substring(slash + 1) : cleaned;
    }

    private static float shade(float nx, float ny, float nz) {
        float cp = (float) Math.cos(Math.toRadians(PITCH));
        float sp = (float) Math.sin(Math.toRadians(PITCH));
        float cy = (float) Math.cos(Math.toRadians(YAW));
        float sy = (float) Math.sin(Math.toRadians(YAW));
        float x = nx;
        float y = ny * cp - nz * sp;
        float z = ny * sp + nz * cp;
        float rx = x * cy + z * sy;
        float rz = -x * sy + z * cy;
        float dot = rx * LIGHT[0] + y * LIGHT[1] + rz * LIGHT[2];
        // Both faces are drawn; an absolute value keeps a face pointing away
        // from the light from turning black and reading as a hole.
        return 0.55F + 0.45F * Math.abs(dot);
    }

    private static float[] normalize(float x, float y, float z) {
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        return new float[] {x / length, y / length, z / length};
    }

    private static final class Mesh {
        private float[] positions;
        private float[] uvs;
        private float[] normals;
        private float sizeX;
        private float sizeY;
        private float sizeZ;
        private float maxY;
        private float originX;
        private float originY;
        private float originZ;
        private boolean hasRotationMarkers;
        private float centerX;
        private float centerY;
        private float centerZ;
        private boolean hasAnchors;
        private boolean baseFound;
        private float baseX;
        private float baseY;
        private float baseZ;
        private float poseX;
        private float poseY;
        private float poseZ;
        private float hposeX;
        private float hposeY;
        private float hposeZ;
        private float pose1X;
        private float pose1Y;
        private float pose1Z;
        private float hpose1X;
        private float hpose1Y;
        private float hpose1Z;
        private float pose2X;
        private float pose2Y;
        private float pose2Z;
        private float hpose2X;
        private float hpose2Y;
        private float hpose2Z;
        private final java.util.Set<String> anchorNames = new java.util.HashSet<>();
        private final java.util.Map<String, float[]> points = new java.util.HashMap<>();
        private final List<Group> groups = new ArrayList<>();
        private ResourceLocation texture;
    }

    /** One named object of a model: triangle slice plus normalized bounds. */
    private static final class Group {
        private String name;
        private String rawName;
        private int triStart;
        private int triEnd;
        private boolean hasBounds;
        private float minX;
        private float minY;
        private float minZ;
        private float maxX;
        private float maxY;
        private float maxZ;
    }

    private static final class FloatList {
        private float[] data = new float[256];
        private int size;

        private void add(float value) {
            if (this.size == this.data.length) {
                float[] grown = new float[this.data.length * 2];
                System.arraycopy(this.data, 0, grown, 0, this.size);
                this.data = grown;
            }
            this.data[this.size++] = value;
        }

        private void add(float x, float y) {
            add(x);
            add(y);
        }

        private void add(float x, float y, float z) {
            add(x);
            add(y);
            add(z);
        }

        private int size() {
            return this.size;
        }

        private float[] toArray() {
            return Arrays.copyOf(this.data, this.size);
        }
    }
}
