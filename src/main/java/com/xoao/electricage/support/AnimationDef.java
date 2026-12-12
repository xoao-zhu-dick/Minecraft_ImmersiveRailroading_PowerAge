package com.xoao.electricage.support;

/**
 * 原版 IR 列车 JSON 里的一个 {@code animations} 条目。
 *
 * <p>字段与列车 JSON 完全一致：{@code control_group} 和 {@code readout}
 * 二选一，{@code animatrix} 指向 {@code .anim} 文件；其余都是播放参数。</p>
 *
 * @param controlGroup   作为动画变量来源的控制组名，可为空
 * @param readout        作为动画变量来源的 READOUT 名，可为空
 * @param animatrix      {@code .anim} 文件在资源包内的相对路径
 * @param mode           播放方式
 * @param offset         执行前加到动画变量上的偏移
 * @param invert         是否反转动画变量
 * @param framesPerTick  每游戏刻播放多少帧
 * @param sound          播放动画时的音效，可为空
 */
public record AnimationDef(String controlGroup, String readout, String animatrix,
                           AnimatorMode mode, float offset, boolean invert,
                           float framesPerTick, String sound) {

    public AnimationDef {
        controlGroup = controlGroup == null ? "" : controlGroup.trim();
        readout = readout == null ? "" : readout.trim();
        animatrix = animatrix == null ? "" : animatrix.trim();
        mode = mode == null ? AnimatorMode.VALUE : mode;
        sound = sound == null ? "" : sound.trim();
    }

    /** 一条声明至少要有动画文件和一个变量来源才有意义。 */
    public boolean valid() {
        return !this.animatrix.isEmpty()
                && (!this.controlGroup.isEmpty() || !this.readout.isEmpty());
    }
}
