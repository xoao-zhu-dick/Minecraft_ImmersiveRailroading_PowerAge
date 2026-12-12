package com.xoao.electricage.client;

import java.util.List;

import com.xoao.electricage.frame.FrameTypeRegistry;
import com.xoao.electricage.frame.FrameTypeRegistry.FrameType;
import com.xoao.electricage.frame.FrameTypeRegistry.Kind;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Model picker for the cross-span table: display names on the left and the
 * chosen model previewed on the right, matching the spreadsheet note.
 */
public final class FrameTypePickerScreen extends Screen {
    private static final int PANEL_WIDTH = 340;
    private static final int PANEL_HEIGHT = 210;
    private static final int LIST_X = 8;
    private static final int LIST_WIDTH = 196;
    private static final int LIST_TOP = 34;
    private static final int ROW_HEIGHT = 17;
    private static final int VISIBLE_ROWS = 8;
    private static final int PREVIEW_X = 212;

    private static final int PANEL_COLOR = 0xE0202020;
    private static final int PREVIEW_COLOR = 0xE0101010;
    private static final int BORDER_COLOR = 0xFF808080;

    private final FrameSpanScreen parent;
    private final Kind kind;
    private final String currentId;
    private final java.util.function.Consumer<String> onPick;

    private int left;
    private int top;
    private int scroll;
    private String previewId;

    public FrameTypePickerScreen(FrameSpanScreen parent, Kind kind, String currentId,
                                 java.util.function.Consumer<String> onPick) {
        super(titleKey(kind));
        this.parent = parent;
        this.kind = kind;
        this.currentId = currentId == null ? "" : currentId;
        this.onPick = onPick;
        this.previewId = this.currentId;
    }

    /** Model rows that fit under the "none" row of a node picker. */
    private int modelRows() {
        return this.kind == Kind.NODE ? Math.max(1, VISIBLE_ROWS - 1) : VISIBLE_ROWS;
    }

    private static Component titleKey(Kind kind) {
        return Component.translatable(kind == Kind.COLUMN
                ? "gui.irelectricage.frame.type.column"
                : "gui.irelectricage.frame.type.node");
    }

    @Override
    protected void init() {
        this.left = (this.width - PANEL_WIDTH) / 2;
        this.top = (this.height - PANEL_HEIGHT) / 2;
        List<FrameType> types = FrameTypeRegistry.all(this.kind);
        int visible = modelRows();
        int max = Math.max(0, types.size() - visible);
        this.scroll = Math.max(0, Math.min(this.scroll, max));

        addRenderableWidget(Button.builder(
                        Component.translatable("gui.irelectricage.frame.type.back"),
                        button -> returnToTable())
                .bounds(this.left + 8, this.top + 12, 56, 16).build());

        int offset = 0;
        if (this.kind == Kind.NODE) {
            String label = (this.currentId.isEmpty() ? "▶ " : "")
                    + Component.translatable("gui.irelectricage.frame.type.none").getString();
            addRenderableWidget(Button.builder(Component.literal(label), button -> pickNone())
                    .bounds(this.left + LIST_X, this.top + LIST_TOP, LIST_WIDTH, 16).build());
            offset = 1;
        }
        int rows = Math.min(visible, Math.max(0, types.size() - this.scroll));
        for (int row = 0; row < rows; row++) {
            FrameType type = types.get(this.scroll + row);
            String label = (type.id().equals(this.currentId) ? "▶ " : "") + type.displayName();
            addRenderableWidget(Button.builder(Component.literal(label), button -> pick(type))
                    .bounds(this.left + LIST_X, this.top + LIST_TOP + (row + offset) * ROW_HEIGHT,
                            LIST_WIDTH, 16)
                    .build());
        }
    }

    private void pick(FrameType type) {
        this.onPick.accept(type.id());
        returnToTable();
    }

    /** "无": removes the node and clears its wire links. */
    private void pickNone() {
        this.onPick.accept("");
        returnToTable();
    }

    private void returnToTable() {
        Minecraft.getInstance().setScreen(this.parent);
    }

    @Override
    public void onClose() {
        returnToTable();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = Math.max(0, FrameTypeRegistry.all(this.kind).size() - modelRows());
        int before = this.scroll;
        this.scroll = Math.max(0, Math.min(max, this.scroll - (int) Math.signum(scrollY)));
        if (this.scroll != before) {
            this.clearWidgets();
            this.init();
        }
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.fill(this.left, this.top, this.left + PANEL_WIDTH, this.top + PANEL_HEIGHT,
                PANEL_COLOR);
        border(graphics, this.left, this.top, PANEL_WIDTH, PANEL_HEIGHT);
        graphics.fill(this.left + LIST_X - 2, this.top + LIST_TOP - 2,
                this.left + LIST_X + LIST_WIDTH + 2, this.top + PANEL_HEIGHT - 8,
                0xE0181818);
        border(graphics, this.left + LIST_X - 2, this.top + LIST_TOP - 2,
                LIST_WIDTH + 4, PANEL_HEIGHT - LIST_TOP - 6);
        graphics.fill(this.left + PREVIEW_X, this.top + 16,
                this.left + PANEL_WIDTH - 8, this.top + PANEL_HEIGHT - 8, PREVIEW_COLOR);
        border(graphics, this.left + PREVIEW_X, this.top + 16,
                PANEL_WIDTH - PREVIEW_X - 8, PANEL_HEIGHT - 24);
        updatePreview(mouseX, mouseY);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawString(this.font, this.title, this.left + 72, this.top + 16,
                0xFFFFFF, false);
        List<FrameType> types = FrameTypeRegistry.all(this.kind);
        if (types.isEmpty() && this.kind != Kind.NODE) {
            graphics.drawString(this.font,
                    Component.translatable("gui.irelectricage.frame.type.empty"),
                    this.left + LIST_X + 4, this.top + LIST_TOP + 4, 0xFF6666, false);
            return;
        }
        if (!types.isEmpty()) {
            graphics.drawString(this.font, (this.scroll + 1) + "-"
                            + Math.min(types.size(), this.scroll + modelRows()) + " / "
                            + types.size(),
                    this.left + LIST_X, this.top + PANEL_HEIGHT - 24, 0xA0A0A0, false);
        }
        float centerX = this.left + PREVIEW_X + (PANEL_WIDTH - PREVIEW_X - 8) / 2.0F;
        float centerY = this.top + PANEL_HEIGHT / 2.0F + 4.0F;
        if (this.kind == Kind.NODE && this.previewId.isEmpty()) {
            Component none = Component.translatable("gui.irelectricage.frame.type.none");
            graphics.drawString(this.font, none,
                    (int) (centerX - this.font.width(none) / 2.0F),
                    (int) centerY, 0xFFFFFF, false);
            return;
        }
        FrameType target = FrameTypeRegistry.byId(this.kind, this.previewId);
        if (target == null) {
            target = FrameTypeRegistry.defaultType(this.kind);
        }
        if (target != null && !ObjModelRenderer.render(graphics, target.model(),
                centerX, centerY, 140.0F, 20.0F, 1.0F)) {
            graphics.drawString(this.font, Component.literal(target.displayName()),
                    (int) (centerX - this.font.width(target.displayName()) / 2.0F),
                    (int) centerY, 0xFFFFFF, false);
        }
        if (target != null) {
            graphics.drawString(this.font, Component.literal(target.displayName()),
                    this.left + PREVIEW_X + 6, this.top + PANEL_HEIGHT - 40,
                    0xFFFFFF, false);
        }
    }

    private void updatePreview(int mouseX, int mouseY) {
        int localY = mouseY - this.top - LIST_TOP;
        int row = localY / ROW_HEIGHT;
        if (localY < 0 || row >= VISIBLE_ROWS
                || mouseX < this.left + LIST_X || mouseX > this.left + LIST_X + LIST_WIDTH) {
            return;
        }
        if (this.kind == Kind.NODE) {
            if (row == 0) {
                this.previewId = "";
                return;
            }
            row -= 1;
        }
        List<FrameType> types = FrameTypeRegistry.all(this.kind);
        int index = this.scroll + row;
        if (index >= 0 && index < types.size()) {
            this.previewId = types.get(index).id();
        }
    }

    private static void border(GuiGraphics graphics, int x, int y, int width, int height) {
        graphics.fill(x, y, x + width, y + 1, BORDER_COLOR);
        graphics.fill(x, y + height - 1, x + width, y + height, BORDER_COLOR);
        graphics.fill(x, y, x + 1, y + height, BORDER_COLOR);
        graphics.fill(x + width - 1, y, x + width, y + height, BORDER_COLOR);
    }
}
