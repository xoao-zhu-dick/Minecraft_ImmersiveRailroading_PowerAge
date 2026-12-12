package com.xoao.electricage.support;

import java.util.Locale;

/**
 * 原版 Immersive Railroading {@code animations} 块里的 {@code mode} 取值。
 *
 * <p>语义照搬原版文档：动画变量大于等于 {@code 0.95} 视为“开”，
 * 小于它视为“关”。</p>
 */
public enum AnimatorMode {
    /** 动画变量直接就是动画百分比。 */
    VALUE,
    /** 变量大于等于 0.95 时正向播放。 */
    PLAY_FORWARD,
    /** 变量小于 0.95 时反向播放。 */
    PLAY_REVERSE,
    /** 正向加反向：开时正向、关时反向，像门一样来回。 */
    PLAY_BOTH,
    /** 变量大于 0.95 时循环播放。 */
    LOOP,
    /** 循环播放，速度随变量变化。 */
    LOOP_SPEED;

    /** 动画变量的“开”阈值。 */
    public static final float ON_THRESHOLD = 0.95F;

    public static AnimatorMode byName(String name) {
        if (name == null || name.isBlank()) {
            return VALUE;
        }
        String key = name.trim().toUpperCase(Locale.ROOT);
        for (AnimatorMode mode : values()) {
            if (mode.name().equals(key)) {
                return mode;
            }
        }
        return VALUE;
    }
}
