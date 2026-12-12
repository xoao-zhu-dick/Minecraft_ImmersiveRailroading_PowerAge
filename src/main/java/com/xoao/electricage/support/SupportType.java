package com.xoao.electricage.support;

import java.util.List;

/**
 * One selectable entry loaded from the electricage addon pack.
 *
 * @param id              file name without the extension, stored on the pole block entity
 * @param category        pole / rod / circuit / wire option group
 * @param model           pack-relative model file, e.g. {@code stick/column/cable1.obj}
 * @param displayName     name shown on the option button
 * @param box             slash separated menu path, e.g. {@code 原版} or {@code 原版/防风}
 * @param defaultSelected pre-selected in the placement screen
 * @param scale           model units per block; {@code 1.0} for models already authored in blocks
 * @param soft            wire only: hangs along a sagging curve instead of lying rigid
 * @param messenger       wire only: replaces the messenger wire of the standard catenary
 * @param animations      原版格式的 {@code animations} 声明，按 Animatrix 播放
 */
public record SupportType(String id, SupportCategory category, String model,
                          String displayName, String box, boolean defaultSelected, float scale,
                          boolean soft, boolean messenger, List<AnimationDef> animations) {

    public SupportType {
        box = box == null ? "" : box.trim();
        animations = animations == null ? List.of() : List.copyOf(animations);
    }

    public SupportType(String id, SupportCategory category, String model,
                       String displayName, String box, boolean defaultSelected, float scale,
                       boolean soft, boolean messenger) {
        this(id, category, model, displayName, box, defaultSelected, scale, soft, messenger, List.of());
    }

    public SupportType(String id, SupportCategory category, String model,
                       String displayName, boolean defaultSelected) {
        this(id, category, model, displayName, "", defaultSelected, 1.0F, false, false, List.of());
    }
}
