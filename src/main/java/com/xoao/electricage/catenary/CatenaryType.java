package com.xoao.electricage.catenary;

/**
 * One catenary definition loaded from {@code assets/irelectricage/catenary/*.json}.
 *
 * @param id          file name without the extension, stored in track markers
 * @param model       resource location of the catenary model (required)
 * @param displayName name shown on the wrench button
 * @param sagging     true for a soft wire that visibly droops between supports
 * @param rigid       true for a rigid contact wire built from one block wire models
 * @param straight    true for a tight wire drawn without any gravity sag
 * @param component   optional component id from {@code wire/component} that adds detail
 */
public record CatenaryType(String id, String model, String displayName,
                           boolean sagging, boolean rigid, boolean straight, String component) {

    public CatenaryType(String id, String model, String displayName,
                        boolean sagging, boolean rigid, boolean straight) {
        this(id, model, displayName, sagging, rigid, straight, "");
    }
}
