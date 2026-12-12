package com.xoao.electricage.support;

import java.util.Locale;

/** Which option group a catalog entry belongs to. */
public enum SupportCategory {
    POLE,
    ROD,
    CIRCUIT,
    WIRE,
    ANCHOR,
    /** High-voltage switch models mounted on top of a column. */
    SWITCH,
    /** Jumper clamps dropped onto a contact wire and tied to a switch. */
    GRID;

    public static SupportCategory byName(String name) {
        if (name == null) {
            return null;
        }
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "pole" -> POLE;
            case "rod" -> ROD;
            case "circuit" -> CIRCUIT;
            case "wire" -> WIRE;
            case "anchor" -> ANCHOR;
            case "switch" -> SWITCH;
            case "grid" -> GRID;
            default -> null;
        };
    }
}
