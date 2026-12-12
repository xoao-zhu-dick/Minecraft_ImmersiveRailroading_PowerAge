package com.xoao.electricage.client;

import java.util.List;
import java.util.function.BooleanSupplier;

import com.xoao.electricage.catenary.CatenaryComponents;
import com.xoao.electricage.catenary.CatenaryRegistry;
import com.xoao.electricage.catenary.CatenaryType;
import com.xoao.electricage.menu.CatenaryWrenchMenu;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * Configuration screen opened by right-clicking air with the catenary wrench.
 *
 * <p>Mirrors the support-pole picker: the catenary types are listed on the left
 * and the selected one is previewed on the right. The track gauge lives on the
 * support-pole tool instead, so this screen only picks the wire style.</p>
 */
public final class CatenaryWrenchScreen extends AbstractContainerScreen<CatenaryWrenchMenu> {
    private static final int PANEL_COLOR = 0xE0202020;
    private static final int PREVIEW_COLOR = 0xE0101010;
    private static final int LIST_COLOR = 0xE0181818;
    private static final int BORDER_COLOR = 0xFF808080;
    private static final int SELECTED_COLOR = 0xFF55FF55;
    private static final int PREVIEW_X = 212;
    private static final int LIST_TOP = 34;
    private static final int ROW_HEIGHT = 17;
    private static final int VISIBLE_ROWS = 4;
    private static final int LIST_WIDTH = 200;
    /** Checkbox list of selectable add-on structures, below the wire styles. */
    private static final int SPECIAL_TOP = 118;
    private static final int SPECIAL_ROW = 15;
    private static final int VISIBLE_SPECIALS = 3;

    private int scroll;
    private int hoverIndex = -1;
    private int lastSpecialMask = -1;

    public CatenaryWrenchScreen(CatenaryWrenchMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = 340;
        this.imageHeight = 214;
    }

    @Override
    protected void init() {
        super.init();
        this.clearWidgets();
        buildWidgets();
    }

    private void buildWidgets() {
        List<CatenaryType> types = CatenaryRegistry.all();
        this.scroll = Math.max(0, Math.min(this.scroll, Math.max(0, types.size() - VISIBLE_ROWS)));
        int rows = Math.min(VISIBLE_ROWS, Math.max(0, types.size() - this.scroll));
        for (int row = 0; row < rows; row++) {
            int index = this.scroll + row;
            CatenaryType type = types.get(index);
            this.addRenderableWidget(new OptionButton(
                    this.leftPos + 8,
                    this.topPos + LIST_TOP + row * ROW_HEIGHT,
                    LIST_WIDTH, 16,
                    Component.literal(type.displayName()),
                    () -> type.id().equals(selectedId()),
                    button -> sendButton(CatenaryWrenchMenu.BUTTON_CATENARY_BASE + index)));
        }
        List<CatenaryComponents.Component> addOns = CatenaryComponents.specials();
        int addOnRows = Math.min(VISIBLE_SPECIALS, addOns.size());
        for (int i = 0; i < addOnRows; i++) {
            CatenaryComponents.Component addOn = addOns.get(i);
            boolean enabled = (this.menu.getSpecialsMask() & (1 << i)) != 0;
            int button = i;
            this.addRenderableWidget(Button.builder(
                            Component.literal((enabled ? "[x] " : "[ ] ") + addOn.displayName()),
                            pressed -> sendButton(CatenaryWrenchMenu.BUTTON_SPECIAL_BASE + button))
                    .bounds(this.leftPos + 8,
                            this.topPos + SPECIAL_TOP + i * SPECIAL_ROW,
                            LIST_WIDTH, 13)
                    .build());
        }
        this.lastSpecialMask = this.menu.getSpecialsMask();
    }

    private void rebuild() {
        this.clearWidgets();
        buildWidgets();
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        guiGraphics.fill(this.leftPos, this.topPos, this.leftPos + this.imageWidth, this.topPos + this.imageHeight,
                PANEL_COLOR);
        drawBorder(guiGraphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, BORDER_COLOR);
        guiGraphics.fill(this.leftPos + 6, this.topPos + 30,
                this.leftPos + PREVIEW_X - 4, this.topPos + 170, LIST_COLOR);
        drawBorder(guiGraphics, this.leftPos + 6, this.topPos + 30, PREVIEW_X - 10, 140, BORDER_COLOR);
        guiGraphics.fill(this.leftPos + PREVIEW_X, this.topPos + 16,
                this.leftPos + this.imageWidth - 8, this.topPos + 206, PREVIEW_COLOR);
        drawBorder(guiGraphics, this.leftPos + PREVIEW_X, this.topPos + 16,
                this.imageWidth - PREVIEW_X - 8, 190, BORDER_COLOR);
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        int labelColor = 0xA0A0A0;
        guiGraphics.drawString(this.font, this.title, 8, 6, 0xFFFFFF, false);
        guiGraphics.drawString(this.font, Component.translatable("gui.irelectricage.catenary"),
                8, 18, labelColor, false);
        int total = CatenaryRegistry.all().size();
        guiGraphics.drawString(this.font, Component.literal((this.scroll + 1) + "-"
                        + Math.min(total, this.scroll + VISIBLE_ROWS) + " / " + total),
                8, 172, labelColor, false);
        if (!CatenaryComponents.specials().isEmpty()) {
            guiGraphics.drawString(this.font, Component.literal("可添加结构"),
                    8, SPECIAL_TOP - 12, labelColor, false);
        }
        guiGraphics.drawString(this.font, Component.translatable("gui.irelectricage.support.preview"),
                PREVIEW_X + 6, 22, labelColor, false);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        // The server confirms a checkbox click through a data slot; rebuild the
        // labels once so "[ ]" and "[x]" follow the synced mask.
        if (this.lastSpecialMask != this.menu.getSpecialsMask()) {
            rebuild();
        }
        updateHover(mouseX, mouseY);
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        renderPreview(guiGraphics);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = Math.max(0, CatenaryRegistry.all().size() - VISIBLE_ROWS);
        int before = this.scroll;
        this.scroll = Math.max(0, Math.min(max, this.scroll - (int) Math.signum(scrollY)));
        if (this.scroll != before) {
            rebuild();
        }
        return true;
    }

    private void updateHover(int mouseX, int mouseY) {
        int localY = mouseY - this.topPos - LIST_TOP;
        int row = localY / ROW_HEIGHT;
        boolean inside = localY >= 0 && row < VISIBLE_ROWS
                && mouseX >= this.leftPos + 8 && mouseX <= this.leftPos + 8 + LIST_WIDTH;
        int index = this.scroll + row;
        this.hoverIndex = inside && index < CatenaryRegistry.all().size() ? index : -1;
    }

    private void renderPreview(GuiGraphics guiGraphics) {
        CatenaryType target = this.menu.getCatenary();
        if (this.hoverIndex >= 0) {
            target = CatenaryRegistry.byIndex(this.hoverIndex);
        }
        int textX = this.leftPos + PREVIEW_X + 6;
        int textY = this.topPos + 194;
        if (target == null) {
            guiGraphics.drawString(this.font, Component.translatable("gui.irelectricage.no_catenary"),
                    textX, textY, 0xFFFFFF, false);
            return;
        }
        guiGraphics.drawString(this.font, Component.literal(target.displayName()), textX, textY, 0xFFFFFF, false);
        float centerX = this.leftPos + PREVIEW_X + 60.0F;
        float centerY = this.topPos + 104.0F;
        // The rigid style is a wire model from the pack, not a catenary
        // assembly, so preview that model directly. The tight style has no
        // model of its own and uses the straight sketch instead.
        String previewModel = target.rigid()
                ? CatenaryWireRenderer.contactWireModel()
                : (target.straight() ? null : target.model());
        if (previewModel != null
                && ObjModelRenderer.render(guiGraphics, previewModel, centerX, centerY, 150.0F, 22.0F, 1.0F)) {
            return;
        }
        drawCatenarySketch(guiGraphics, target);
    }

    /** Rigid contact wire: one straight beam hung between two masts. */
    private void drawRigidWireSketch(GuiGraphics guiGraphics) {
        int left = this.leftPos + PREVIEW_X + 8;
        int right = this.leftPos + this.imageWidth - 16;
        int top = this.topPos + 40;
        int wireY = this.topPos + 104;
        int mastX = left + 6;
        guiGraphics.fill(mastX, top - 8, mastX + 4, wireY + 4, 0xFFB0B0B0);
        guiGraphics.fill(right - 8, top - 8, right - 4, wireY + 4, 0xFFB0B0B0);
        guiGraphics.fill(mastX, wireY, right - 4, wireY + 4, 0xFFD8D8D8);
    }

    /** Placeholder preview for packs whose catenary model cannot be loaded. */
    private void drawCatenarySketch(GuiGraphics guiGraphics, CatenaryType type) {
        if (type != null && type.rigid()) {
            drawRigidWireSketch(guiGraphics);
            return;
        }
        if (type != null && type.straight()) {
            drawStraightWireSketch(guiGraphics);
            return;
        }
        if (type != null && type.sagging()) {
            drawSoftWireSketch(guiGraphics);
            return;
        }
        int left = this.leftPos + PREVIEW_X + 8;
        int right = this.leftPos + this.imageWidth - 16;
        int top = this.topPos + 40;
        int contactY = this.topPos + 150;
        int mastX = left + 6;
        guiGraphics.fill(mastX, top - 8, mastX + 4, contactY, 0xFFB0B0B0);
        guiGraphics.fill(left, contactY, right, contactY + 1, 0xFF2A2A2A);
        int width = Math.max(1, right - left);
        for (int x = left; x <= right; x++) {
            double t = (double) (x - left) / width;
            int y = (int) Math.round(top + 18.0D * 4.0D * t * (1.0D - t));
            guiGraphics.fill(x, y, x + 1, y + 1, 0xFF55555A);
        }
        for (int x = left + 14; x < right - 6; x += 14) {
            double t = (double) (x - left) / width;
            int y = (int) Math.round(top + 18.0D * 4.0D * t * (1.0D - t));
            guiGraphics.fill(x, y, x + 1, contactY, 0xFF55555A);
        }
    }

    /** Preview of the "软垂线" style: one soft wire hanging down between its ends. */
    private void drawSoftWireSketch(GuiGraphics guiGraphics) {
        int left = this.leftPos + PREVIEW_X + 8;
        int right = this.leftPos + this.imageWidth - 16;
        int top = this.topPos + 40;
        int mastX = left + 6;
        int anchorY = this.topPos + 62;
        guiGraphics.fill(mastX, top, mastX + 4, anchorY + 46, 0xFFB0B0B0);
        int width = Math.max(1, right - mastX);
        for (int x = mastX; x <= right; x++) {
            double t = (double) (x - mastX) / width;
            int y = (int) Math.round(anchorY + 62.0D * 4.0D * t * (1.0D - t));
            guiGraphics.fill(x, y, x + 1, y + 2, 0xFF9A9AA0);
        }
    }

    /** Preview of the tight messenger: a straight wire, no gravity sag. */
    private void drawStraightWireSketch(GuiGraphics guiGraphics) {
        int left = this.leftPos + PREVIEW_X + 8;
        int right = this.leftPos + this.imageWidth - 16;
        int top = this.topPos + 40;
        int wireY = this.topPos + 88;
        int mastX = left + 6;
        guiGraphics.fill(mastX, top - 8, mastX + 4, wireY + 24, 0xFFB0B0B0);
        guiGraphics.fill(right - 8, top - 8, right - 4, wireY + 24, 0xFFB0B0B0);
        guiGraphics.fill(mastX, wireY, right - 4, wireY + 2, 0xFF9A9AA0);
    }

    private String selectedId() {
        CatenaryType current = this.menu.getCatenary();
        return current == null ? "" : current.id();
    }

    private static void drawBorder(GuiGraphics guiGraphics, int x, int y, int width, int height, int color) {
        guiGraphics.fill(x, y, x + width, y + 1, color);
        guiGraphics.fill(x, y + height - 1, x + width, y + height, color);
        guiGraphics.fill(x, y, x + 1, y + height, color);
        guiGraphics.fill(x + width - 1, y, x + width, y + height, color);
    }

    private void sendButton(int buttonId) {
        if (this.minecraft != null && this.minecraft.gameMode != null) {
            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, buttonId);
        }
    }

    private static final class OptionButton extends Button {
        private final BooleanSupplier selected;

        private OptionButton(int x, int y, int width, int height, Component message,
                             BooleanSupplier selected, OnPress onPress) {
            super(x, y, width, height, message, onPress, Button.DEFAULT_NARRATION);
            this.selected = selected;
        }

        @Override
        protected void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
            super.renderWidget(guiGraphics, mouseX, mouseY, partialTick);
            if (this.selected.getAsBoolean()) {
                int x = getX() - 1;
                int y = getY() - 1;
                int width = getWidth() + 2;
                int height = getHeight() + 2;
                guiGraphics.fill(x, y, x + width, y + 1, SELECTED_COLOR);
                guiGraphics.fill(x, y + height - 1, x + width, y + height, SELECTED_COLOR);
                guiGraphics.fill(x, y, x + 1, y + height, SELECTED_COLOR);
                guiGraphics.fill(x + width - 1, y, x + width, y + height, SELECTED_COLOR);
            }
        }
    }
}
