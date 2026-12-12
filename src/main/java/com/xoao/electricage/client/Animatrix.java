package com.xoao.electricage.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.joml.Matrix4f;
import org.joml.Vector4f;

import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.support.AnimationDef;
import com.xoao.electricage.support.AnimatorMode;
import com.xoao.electricage.support.SupportPack;
import com.xoao.electricage.support.SupportType;

/**
 * 原版 Animatrix（{@code .anim}）动画的加载与播放。
 *
 * <p>文件格式与 Cam 的 animatrix.py 导出器一致：</p>
 * <pre>
 * O &lt;物体名&gt;
 * A &lt;物体名&gt;_&lt;网格名&gt;
 * M 16 个逗号分隔的浮点数   // 一帧一个 4x4 变换
 * M ...
 * O &lt;下一个物体名&gt;
 * ...
 * </pre>
 *
 * <p>第 0 帧是基准帧（矩阵≈单位阵，与导出的 OBJ 姿态一致），所以矩阵可以
 * 直接作用在 OBJ 原始坐标上。OBJ 解析时整模型做过一次归一化平移，因此
 * 应用矩阵前要先把顶点还原到原始坐标、变换后再平移回去。</p>
 */
public final class Animatrix {
    /** 未提供外部状态时，控制组保持 OBJ 的 authored/closed 姿态。 */
    private static final float DEFAULT_VALUE = 0.0F;

    private static final Map<String, Clip> CLIPS = new HashMap<>();
    private static final Map<String, Run> RUNS = new HashMap<>();
    /** READOUT / 控制组的外部取值表，供后续接入真实状态时写入。 */
    private static final Map<String, Float> VARIABLES = new HashMap<>();

    private Animatrix() {
    }

    /**
     * 写入一个动画变量（READOUT 名或控制组名，大小写不敏感）。
     * 未写入的名字一律取 {@link #DEFAULT_VALUE}。
     */
    public static void setVariable(String name, float value) {
        if (name == null || name.isBlank()) {
            return;
        }
        VARIABLES.put(name.trim().toLowerCase(Locale.ROOT), value);
    }

    /** 当前动画变量值。 */
    public static float variable(String name) {
        if (name == null || name.isBlank()) {
            return DEFAULT_VALUE;
        }
        Float value = VARIABLES.get(name.trim().toLowerCase(Locale.ROOT));
        return value == null ? DEFAULT_VALUE : value;
    }

    /**
     * 计算一个模型此刻每个面组该用的变换矩阵。
     *
     * @param type     带 {@code animations} 声明的支持项
     * @param key      动画状态键（通常含方块坐标），同一条动画在这里保存播放进度
     * @param gameTime 当前世界游戏刻
     * @return 小写面组名 → 原始 4x4 矩阵；没有动画时返回空表
     */
    public static Map<String, Matrix4f> transforms(SupportType type, String key, long gameTime) {
        return transforms(type, key, gameTime, Animatrix::variable);
    }

    /** 同上，但由调用者按当前支柱提供 READOUT / 控制组的真实值。 */
    public static Map<String, Matrix4f> transforms(SupportType type, String key, long gameTime,
                                                   java.util.function.Function<String, Float> values) {
        if (type == null || type.animations().isEmpty()) {
            return Map.of();
        }
        Map<String, Matrix4f> result = new HashMap<>();
        int index = 0;
        for (AnimationDef def : type.animations()) {
            if (def.valid()) {
                Clip clip = clip(def.animatrix());
                if (clip != null) {
                    String name = def.readout().isEmpty() ? def.controlGroup() : def.readout();
                    Float supplied = values.apply(name);
                    float value = supplied == null ? 0.0F : supplied;
                    value = def.invert() ? 1.0F - value : value;
                    value += def.offset();
                    int frame = frame(clip, def, value, key + "#" + index, gameTime);
                    for (Map.Entry<String, Matrix4f[]> entry : clip.objects.entrySet()) {
                        Matrix4f[] sequence = entry.getValue();
                        if (sequence.length == 0) {
                            continue;
                        }
                        int clamped = Math.min(frame, sequence.length - 1);
                        result.put(entry.getKey(), sequence[clamped]);
                    }
                }
            }
            index++;
        }
        return result;
    }

    /** 丢弃所有已加载动画和播放状态；资源重载时调用。 */
    public static void clear() {
        CLIPS.clear();
        RUNS.clear();
        VARIABLES.clear();
    }

    /** 求当前该显示第几帧。 */
    private static int frame(Clip clip, AnimationDef def, float value, String runKey, long gameTime) {
        int frames = clip.frameCount();
        int last = frames - 1;
        if (last <= 0) {
            return 0;
        }
        if (def.mode() == AnimatorMode.VALUE) {
            return clamp(Math.round(value * last), 0, last);
        }
        Run run = RUNS.computeIfAbsent(runKey, ignored -> new Run());
        if (run.lastTick < 0L) {
            run.lastTick = gameTime;
        }
        long delta = Math.max(0L, gameTime - run.lastTick);
        run.lastTick = gameTime;
        float step = delta * Math.max(0.0F, def.framesPerTick());
        boolean on = value >= AnimatorMode.ON_THRESHOLD;
        switch (def.mode()) {
            case PLAY_FORWARD -> {
                if (on) {
                    run.frame = Math.min(last, run.frame + step);
                }
            }
            case PLAY_REVERSE -> {
                if (!on) {
                    run.frame = Math.max(0.0F, run.frame - step);
                }
            }
            case PLAY_BOTH -> {
                if (on) {
                    run.frame = Math.min(last, run.frame + step);
                } else {
                    run.frame = Math.max(0.0F, run.frame - step);
                }
            }
            case LOOP -> {
                if (on) {
                    run.frame = wrap(run.frame + step, frames);
                }
            }
            case LOOP_SPEED -> run.frame = wrap(run.frame + step * Math.max(0.0F, value), frames);
            default -> {
            }
        }
        return clamp(Math.round(run.frame), 0, last);
    }

    private static float wrap(float frame, int frames) {
        float value = frame % frames;
        return value < 0.0F ? value + frames : value;
    }

    private static int clamp(int value, int low, int high) {
        return Math.max(low, Math.min(high, value));
    }

    private static Clip clip(String rawPath) {
        String path = resolvePath(rawPath);
        if (path.isEmpty()) {
            return null;
        }
        Clip cached = CLIPS.get(path);
        if (cached != null) {
            return cached;
        }
        String text = SupportPack.readText(path);
        if (text == null && path.indexOf('/') < 0) {
            // 只写了文件名时按 switch 的动画目录兜底。
            text = SupportPack.readText("switch/amin/" + path);
        }
        if (text == null) {
            IRElectricAge.LOGGER.warn("Animatrix file not found: {}", path);
            return null;
        }
        Clip parsed = parse(text);
        if (parsed == null) {
            IRElectricAge.LOGGER.warn("Animatrix file has no animation data: {}", path);
            return null;
        }
        CLIPS.put(path, parsed);
        return parsed;
    }

    /** 把原版风格的 ResourceLocation 收敛成资源包内的相对路径。 */
    private static String resolvePath(String raw) {
        if (raw == null) {
            return "";
        }
        String path = raw.replace('\\', '/').trim();
        int colon = path.indexOf(':');
        if (colon >= 0) {
            path = path.substring(colon + 1);
        }
        String root = SupportPack.ROOT;
        if (path.startsWith(root)) {
            path = path.substring(root.length());
        }
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        if (!path.isEmpty() && !path.toLowerCase(Locale.ROOT).endsWith(".anim")) {
            path = path + ".anim";
        }
        return path;
    }

    private static Clip parse(String text) {
        Map<String, List<Matrix4f>> objects = new HashMap<>();
        List<Matrix4f> current = null;
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            if (line.startsWith("O ")) {
                String name = line.substring(2).trim().toLowerCase(Locale.ROOT);
                current = name.isEmpty() ? null : objects.computeIfAbsent(name, k -> new ArrayList<>());
            } else if (line.startsWith("A ")) {
                // 只有物体名参与匹配，网格名忽略。
            } else if (line.startsWith("M ") && current != null) {
                Matrix4f matrix = parseMatrix(line.substring(2));
                if (matrix != null) {
                    current.add(matrix);
                }
            }
        }
        if (objects.isEmpty()) {
            return null;
        }
        Map<String, Matrix4f[]> baked = new HashMap<>();
        int frames = 0;
        for (Map.Entry<String, List<Matrix4f>> entry : objects.entrySet()) {
            List<Matrix4f> value = entry.getValue();
            if (value.isEmpty()) {
                continue;
            }
            baked.put(entry.getKey(), value.toArray(new Matrix4f[0]));
            frames = Math.max(frames, value.size());
        }
        return baked.isEmpty() ? null : new Clip(Map.copyOf(baked), frames);
    }

    /** 16 个逗号分隔的浮点数，按行主序读入（每 4 个是矩阵的一行）。 */
    private static Matrix4f parseMatrix(String text) {
        String[] parts = text.split(",");
        if (parts.length < 16) {
            return null;
        }
        float[] value = new float[16];
        try {
            for (int i = 0; i < 16; i++) {
                value[i] = Float.parseFloat(parts[i].trim());
            }
        } catch (NumberFormatException exception) {
            return null;
        }
        // 用 setRow 明确指到数学意义上的第 i 行，避免列主序字段带来的转置歧义。
        Matrix4f matrix = new Matrix4f();
        matrix.setRow(0, new Vector4f(value[0], value[1], value[2], value[3]));
        matrix.setRow(1, new Vector4f(value[4], value[5], value[6], value[7]));
        matrix.setRow(2, new Vector4f(value[8], value[9], value[10], value[11]));
        matrix.setRow(3, new Vector4f(value[12], value[13], value[14], value[15]));
        return matrix;
    }

    /** 一个 {@code .anim} 文件：物体名 → 逐帧矩阵。 */
    private record Clip(Map<String, Matrix4f[]> objects, int frameCount) {
    }

    /** 一条动画的播放进度。 */
    private static final class Run {
        private float frame;
        private long lastTick = -1L;
    }
}
