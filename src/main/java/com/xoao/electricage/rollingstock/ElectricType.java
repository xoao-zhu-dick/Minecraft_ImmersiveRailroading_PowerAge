package com.xoao.electricage.rollingstock;

/**
 * Electric traction type read from the IR rolling stock definition.
 */
public enum ElectricType {
    /** Not an electric locomotive. */
    NONE,
    /** Pantograph locomotive: powered only while on electrified track. */
    EC,
    /** Supercapacitor locomotive: stores charge and drains it off electrified track. */
    CC,
    /** Invalid definition: tagged as both EC and CC. */
    INVALID
}
