package com.xoao.electricage.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import com.xoao.electricage.menu.SupportAddonMenu;
import com.xoao.electricage.support.SupportCategory;
import com.xoao.electricage.support.SupportRegistry;
import com.xoao.electricage.support.SupportType;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * Left-list / right-preview picker for one add-on category. Choosing a model
 * saves it on the tool; the next right click on a support column applies it.
 *
 * <p>Registration arms are grouped into boxes like the old pole-tool picker, so
 * a drop-down above the list switches between box folders.</p>
 */
public final class SupportAddonScreen extends AbstractContainerScreen<SupportAddonMenu> {
    private static final int PANEL_COLOR = 0xE0202020;
    private static final int PREVIEW_COLOR = 0xE0101010;
    private static final int LIST_COLOR = 0xE0181818;
    private static final int BORDER_COLOR = 0xFF808080;
    private static final int SELECTED_COLOR = 0xFF55FF55;
    private static final int PREVIEW_X = 212;
    private static final int LIST_TOP = 34;
    private static final int ROW_HEIGHT = 17;
    private static final int VISIBLE_ROWS = 5;
    private static final int CATEGORY_WIDTH = 200;

    private int scroll;
    private SupportType previewType;
    private Button mirrorButton;
    private Button boxButton;
    private String selectedBox = "";
    private boolean boxOpen;

    public SupportAddonScreen(SupportAddonMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = 340;
        this.imageHeight = 170;
    }

    @Override
    protected void init() {
        super.init();
        if (this.menu.category() == SupportCategory.ROD && this.selectedBox.isEmpty()) {
            this.selectedBox = defaultBox();
        }
        int total = rowCount();
        this.scroll = Math.max(0, Math.min(this.scroll, Math.max(0, total - VISIBLE_ROWS)));
        if (this.menu.category() == SupportCategory.ROD) {
            this.boxButton = this.addRenderableWidget(Button.builder(
                            Component.literal(boxButtonLabel()),
                            button -> toggleBoxMenu())
                    .bounds(this.leftPos + 8, this.topPos + 14, CATEGORY_WIDTH, 15)
                    .build());
        }
        int rows = Math.min(VISIBLE_ROWS, Math.max(0, total - this.scroll));
        for (int row = 0; row < rows; row++) {
            int display = this.scroll + row;
            int y = this.topPos + LIST_TOP + row * ROW_HEIGHT;
            if (this.boxOpen) {
                List<String> boxes = SupportRegistry.boxes(SupportCategory.ROD);
                if (display >= boxes.size()) {
                    continue;
                }
                String box = boxes.get(display);
                this.addRenderableWidget(new OptionButton(
                        this.leftPos + 8, y, CATEGORY_WIDTH, 16,
                        Component.literal(boxRowLabel(box)),
                        () -> box.equals(this.selectedBox),
                        button -> selectBox(box)));
                continue;
            }
            if (display == 0) {
                this.addRenderableWidget(new OptionButton(
                        this.leftPos + 8, y, CATEGORY_WIDTH, 16,
                        Component.translatable("gui.irelectricage.addon.none"),
                        () -> this.menu.getIndex() < 0,
                        button -> {
                            sendButton(SupportAddonMenu.BUTTON_NONE);
                            onClose();
                        }));
                continue;
            }
            List<SupportType> types = pickerTypes();
            int index = display - 1;
            if (index < 0 || index >= types.size()) {
                continue;
            }
            SupportType type = types.get(index);
            int global = SupportRegistry.all(this.menu.category()).indexOf(type);
            this.addRenderableWidget(new OptionButton(
                    this.leftPos + 8, y, CATEGORY_WIDTH, 16,
                    Component.literal(type.displayName()),
                    () -> this.menu.getIndex() == global,
                    button -> {
                        sendButton(SupportAddonMenu.BUTTON_BASE + global);
                        onClose();
                    }));
        }
        if (this.menu.category() == SupportCategory.ANCHOR
                || this.menu.category() == SupportCategory.GRID) {
            this.mirrorButton = this.addRenderableWidget(Button.builder(
                            mirrorLabel(),
                            button -> sendButton(SupportAddonMenu.BUTTON_MIRROR))
                    .bounds(this.leftPos + 8, this.topPos + this.imageHeight - 30, CATEGORY_WIDTH, 16)
                    .build());
        }
    }

    private Component mirrorLabel() {
        if (this.menu.category() == SupportCategory.GRID) {
            return Component.translatable(this.menu.isMirror()
                    ? "gui.irelectricage.grid.direction_reverse"
                    : "gui.irelectricage.grid.direction_forward");
        }
        return Component.translatable(this.menu.isMirror()
                ? "gui.irelectricage.support.mirror_on"
                : "gui.irelectricage.support.mirror_off");
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (this.mirrorButton != null) {
            this.mirrorButton.setMessage(mirrorLabel());
        }
    }

    @Override
    public void onClose() {
        // Saving happens when the screen closes, like the pole tool.
        sendButton(SupportAddonMenu.BUTTON_CONFIRM);
        super.onClose();
    }

    /** Models of the current box folder; other categories stay flat. */
    private List<SupportType> pickerTypes() {
        List<SupportType> all = SupportRegistry.all(this.menu.category());
        if (this.menu.category() != SupportCategory.ROD) {
            return all;
        }
        List<SupportType> filtered = new ArrayList<>();
        for (SupportType type : all) {
            if (boxOf(type).equals(this.selectedBox)) {
                filtered.add(type);
            }
        }
        return filtered;
    }

    private int rowCount() {
        if (this.boxOpen) {
            return SupportRegistry.boxes(SupportCategory.ROD).size();
        }
        return pickerTypes().size() + 1;
    }

    /** Box of the installed arm, or the first registered box. */
    private String defaultBox() {
        List<SupportType> all = SupportRegistry.all(SupportCategory.ROD);
        int index = this.menu.getIndex();
        if (index >= 0 && index < all.size()) {
            return boxOf(all.get(index));
        }
        List<String> boxes = SupportRegistry.boxes(SupportCategory.ROD);
        return boxes.isEmpty() ? SupportRegistry.DEFAULT_BOX : boxes.get(0);
    }

    private static String boxOf(SupportType type) {
        String box = type.box();
        return box == null || box.isEmpty() ? SupportRegistry.DEFAULT_BOX : box;
    }

    private String boxButtonLabel() {
        String name = this.selectedBox.isEmpty() ? SupportRegistry.DEFAULT_BOX : this.selectedBox;
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        return "分类: " + name + " ▾";
    }

    /** Nested box path shown as an indented row in the dropdown. */
    private static String boxRowLabel(String path) {
        int depth = 0;
        for (int i = 0; i < path.length(); i++) {
            if (path.charAt(i) == '/') {
                depth++;
            }
        }
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (depth == 0) {
            return name;
        }
        StringBuilder label = new StringBuilder();
        for (int i = 0; i < depth; i++) {
            label.append("　");
        }
        return label.append("└ ").append(name).toString();
    }

    private void toggleBoxMenu() {
        this.boxOpen = !this.boxOpen;
        this.scroll = 0;
        this.clearWidgets();
        this.init();
    }

    private void selectBox(String box) {
        this.selectedBox = box;
        this.boxOpen = false;
        this.scroll = 0;
        this.clearWidgets();
        this.init();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int max = Math.max(0, rowCount() - VISIBLE_ROWS);
        int before = this.scroll;
        this.scroll = Math.max(0, Math.min(max, this.scroll - (int) Math.signum(scrollY)));
        if (this.scroll != before) {
            this.clearWidgets();
            this.init();
        }
        return true;
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        guiGraphics.fill(this.leftPos, this.topPos, this.leftPos + this.imageWidth, this.topPos + this.imageHeight,
                PANEL_COLOR);
        drawBorder(guiGraphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, BORDER_COLOR);
        guiGraphics.fill(this.leftPos + 6, this.topPos + 12,
                this.leftPos + PREVIEW_X - 4, this.topPos + this.imageHeight - 8, LIST_COLOR);
        drawBorder(guiGraphics, this.leftPos + 6, this.topPos + 12,
                PREVIEW_X - 10, this.imageHeight - 20, BORDER_COLOR);
        guiGraphics.fill(this.leftPos + PREVIEW_X, this.topPos + 16,
                this.leftPos + this.imageWidth - 8, this.topPos + this.imageHeight - 8, PREVIEW_COLOR);
        drawBorder(guiGraphics, this.leftPos + PREVIEW_X, this.topPos + 16,
                this.imageWidth - PREVIEW_X - 8, this.imageHeight - 24, BORDER_COLOR);
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        int labelColor = 0xA0A0A0;
        guiGraphics.drawString(this.font, this.title, 8, 6, 0xFFFFFF, false);
        if (this.menu.category() != SupportCategory.ROD) {
            guiGraphics.drawString(this.font, Component.translatable("gui.irelectricage.addon.pick"),
                    8, 18, labelColor, false);
        }
        int total = rowCount();
        guiGraphics.drawString(this.font, Component.literal((this.scroll + 1) + "-"
                        + Math.min(total, this.scroll + VISIBLE_ROWS) + " / " + total),
                8, this.imageHeight - 52, labelColor, false);
        guiGraphics.drawString(this.font, Component.translatable("gui.irelectricage.support.preview"),
                PREVIEW_X + 6, 22, labelColor, false);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        if (this.boxButton != null) {
            this.boxButton.setMessage(Component.literal(boxButtonLabel()));
        }
        updatePreviewTarget(mouseX, mouseY);
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        renderPreview(guiGraphics);
        renderSelectionName(guiGraphics);
    }

    private void updatePreviewTarget(int mouseX, int mouseY) {
        if (this.boxOpen) {
            this.previewType = null;
            return;
        }
        int localY = mouseY - this.topPos - LIST_TOP;
        int row = localY / ROW_HEIGHT;
        if (localY < 0 || row >= VISIBLE_ROWS
                || mouseX < this.leftPos + 8 || mouseX > this.leftPos + 8 + CATEGORY_WIDTH) {
            this.previewType = null;
            return;
        }
        int display = this.scroll + row;
        if (display == 0) {
            this.previewType = null;
            return;
        }
        List<SupportType> types = pickerTypes();
        int index = display - 1;
        this.previewType = index >= 0 && index < types.size() ? types.get(index) : null;
    }

    private void renderPreview(GuiGraphics guiGraphics) {
        SupportType target = this.previewType;
        if (target == null && this.menu.getIndex() >= 0) {
            target = SupportRegistry.byIndex(this.menu.category(), this.menu.getIndex());
        }
        if (target == null) {
            return;
        }
        float centerX = this.leftPos + PREVIEW_X + 60.0F;
        float centerY = this.topPos + 88.0F;
        ObjModelRenderer.render(guiGraphics, target.model(), centerX, centerY, 130.0F, 20.0F, target.scale());
    }

    private void renderSelectionName(GuiGraphics guiGraphics) {
        int x = this.leftPos + PREVIEW_X + 6;
        int y = this.topPos + this.imageHeight - 20;
        SupportType target = this.previewType;
        if (target == null && this.menu.getIndex() >= 0) {
            target = SupportRegistry.byIndex(this.menu.category(), this.menu.getIndex());
        }
        if (target != null) {
            guiGraphics.drawString(this.font, Component.literal(target.displayName()), x, y, 0xFFFFFF, false);
        }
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
