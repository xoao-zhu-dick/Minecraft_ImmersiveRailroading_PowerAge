package com.xoao.electricage.support;

/** Wire endpoints a support pole exposes to the wiring tool. */
public enum WirePort {
    /** Contact-wire attachment point of a registration arm. */
    ARM,
    /** Attachment point ({@code pose}) of the line circuit. */
    CIRCUIT,
    /** Registration arm of the second side of a double-sided pole. */
    ARM_B,
    /** Line circuit of the second side of a double-sided pole. */
    CIRCUIT_B,
    /** 下锚模型的接触网连接点。 */
    ANCHOR;

    /** Side index this port belongs to: 0 for the pointer side, 1 for the far side. */
    public int side() {
        return this == ARM_B || this == CIRCUIT_B ? 1 : 0;
    }

    /** True for both registration arms, whichever side they belong to. */
    public boolean isArm() {
        return this == ARM || this == ARM_B;
    }

    /** True for both line circuits, whichever side they belong to. */
    public boolean isCircuit() {
        return this == CIRCUIT || this == CIRCUIT_B;
    }

    /** 是否需要按接触网跨距绘制接触线和承力索。 */
    public boolean isContact() {
        return isArm() || this == ANCHOR;
    }

    /** Arm port of one side. */
    public static WirePort arm(int side) {
        return side == 1 ? ARM_B : ARM;
    }

    /** Circuit port of one side. */
    public static WirePort circuit(int side) {
        return side == 1 ? CIRCUIT_B : CIRCUIT;
    }
}
