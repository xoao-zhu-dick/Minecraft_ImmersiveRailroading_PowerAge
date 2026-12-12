package com.xoao.electricage.rollingstock;

import cam72cam.immersiverailroading.entity.EntityRollingStock;
import cam72cam.immersiverailroading.registry.DefinitionManager;
import cam72cam.immersiverailroading.registry.EntityRollingStockDefinition;

/**
 * Reads electric traction metadata from live IR rolling stock definitions.
 *
 * <p>The type is declared with IR's stock JSON {@code tags} array, e.g.
 * {@code "tags": ["ec"]} or {@code "tags": ["cc"]}. A locomotive must only
 * carry one of these tags.</p>
 */
public final class RollingStockProperties {
    public static final String TAG_EC = "ec";
    public static final String TAG_CC = "cc";

    private RollingStockProperties() {
    }

    public static ElectricType getElectricType(EntityRollingStock stock) {
        if (stock == null) {
            return ElectricType.NONE;
        }

        EntityRollingStockDefinition definition = stock.getDefinition();
        if (definition == null) {
            return ElectricType.NONE;
        }

        boolean ec = DefinitionManager.isTaggedWith(definition, TAG_EC);
        boolean cc = DefinitionManager.isTaggedWith(definition, TAG_CC);

        if (ec && cc) {
            return ElectricType.INVALID;
        }
        if (ec) {
            return ElectricType.EC;
        }
        if (cc) {
            return ElectricType.CC;
        }
        return ElectricType.NONE;
    }
}
