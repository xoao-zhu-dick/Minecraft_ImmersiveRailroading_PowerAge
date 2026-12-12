package com.xoao.electricage.client;

import java.util.List;
import java.util.function.BooleanSupplier;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.xoao.electricage.menu.SupportPoleMenu;
import com.xoao.electricage.registry.ModBlocks;
import com.xoao.electricage.support.SupportCategory;
import com.xoao.electricage.support.SupportRegistry;
import com.xoao.electricage.support.SupportSelection;
import com.xoao.electricage.support.SupportType;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * Placement screen for the support-pole tool.
 *
 * <p>Only the column and the contact-wire height are chosen here; the
 * registration arm, power circuit and guy anchor are fitted later by
 * right-clicking the placed column with their own tools.</p>
 */
public final class SupportPoleScreen extends AbstractContainerScreen<SupportPoleMenu> {
    private static final int PANEL_COLOR = 0xE0202020;
    private static final int PREVIEW_COLOR = 0xE0101010;
    private static final int LIST_COLOR = 0xE0181818;
    private static final int BORDER_COLOR = 0xFF808080;
    private static final int SELECTED_COLOR = 0xFF55FF55;
    private static final int PREVIEW_X = 212;
    private static final int LIST_TOP = 34;
    private static final int ROW_HEIGHT = 17;
    private static final int VISIBLE_ROWS = 6;
    private static final int CATEGORY_WIDTH = 200;

    private Button poleRow;

    private boolean picking;
    private int scroll;
    private SupportType previewType;

    public SupportPoleScreen(SupportPoleMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = 340;
        this.imageHeight = 170;
    }

    @Override
    protected void init() {
        super.init();
        if (!this.picking) {
            buildMainPage();
        } else {
            buildPickerPage();
        }
        refreshLabels();
    }

    private void buildMainPage() {
        this.poleRow = this.addRenderableWidget(Button.builder(
                        Component.empty(),
                        button -> openPicker())
                .bounds(this.leftPos + 8, this.topPos + 26, CATEGORY_WIDTH, 16)
                .build());
        this.addRenderableWidget(Button.builder(
                        Component.literal("-"),
                        button -> sendButton(SupportPoleMenu.BUTTON_HEIGHT_MINUS))
                .bounds(this.leftPos + 8, this.topPos + 54, 20, 16)
                .build());
        this.addRenderableWidget(Button.builder(
                        Component.literal("+"),
                        button -> sendButton(SupportPoleMenu.BUTTON_HEIGHT_PLUS))
                .bounds(this.leftPos + 8 + CATEGORY_WIDTH - 20, this.topPos + 54, 20, 16)
                .build());
    }

    private void buildPickerPage() {
        List<SupportType> types = SupportRegistry.all(SupportCategory.POLE);
        int total = types.size();
        this.scroll = Math.max(0, Math.min(this.scroll, Math.max(0, total - VISIBLE_ROWS)));
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.irelectricage.support.back"),
                        button -> closePicker())
                .bounds(this.leftPos + 8, this.topPos + 14, 56, 15)
                .build());
        int rows = Math.min(VISIBLE_ROWS, Math.max(0, total - this.scroll));
        for (int row = 0; row < rows; row++) {
            int index = this.scroll + row;
            SupportType type = types.get(index);
            this.addRenderableWidget(new OptionButton(
                    this.leftPos + 8, this.topPos + LIST_TOP + row * ROW_HEIGHT,
                    CATEGORY_WIDTH, 16,
                    Component.literal(type.displayName()),
                    () -> this.menu.getPoleIndex() == index,
                    button -> {
                        sendButton(SupportPoleMenu.BUTTON_POLE_BASE + index);
                        closePicker();
                    }));
        }
    }

    private void openPicker() {
        this.picking = true;
        this.scroll = 0;
        this.previewType = currentPole();
        this.clearWidgets();
        this.init();
    }

    private void closePicker() {
        this.picking = false;
        this.scroll = 0;
        this.clearWidgets();
        this.init();
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        refreshLabels();
    }

    private void refreshLabels() {
        if (this.poleRow != null) {
            this.poleRow.setMessage(Component.literal(typeName(this.menu.getPoleIndex())));
        }
    }

    /** 退出 UI 时自动保存到工具上。 */
    @Override
    public void onClose() {
        save();
        super.onClose();
    }

    private void save() {
        SupportSelection selection = this.menu.selection();
        Minecraft minecraft = this.minecraft;
        if (selection != null && minecraft != null && minecraft.player != null) {
            net.minecraft.world.item.ItemStack stack = SupportPoleMenu.heldTool(minecraft.player);
            if (!stack.isEmpty()) {
                selection.write(stack);
            }
        }
        sendButton(SupportPoleMenu.BUTTON_CONFIRM);
    }

    private String typeName(int index) {
        SupportType type = index < 0 ? null : SupportRegistry.byIndex(SupportCategory.POLE, index);
        return type == null ? "-" : type.displayName();
    }

    private SupportType currentPole() {
        return SupportRegistry.byIndex(SupportCategory.POLE, this.menu.getPoleIndex());
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (this.picking) {
            int total = SupportRegistry.all(SupportCategory.POLE).size();
            int max = Math.max(0, total - VISIBLE_ROWS);
            int before = this.scroll;
            this.scroll = Math.max(0, Math.min(max, this.scroll - (int) Math.signum(scrollY)));
            if (this.scroll != before) {
                this.clearWidgets();
                this.init();
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        guiGraphics.fill(this.leftPos, this.topPos, this.leftPos + this.imageWidth, this.topPos + this.imageHeight,
                PANEL_COLOR);
        drawBorder(guiGraphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, BORDER_COLOR);
        guiGraphics.fill(this.leftPos + PREVIEW_X, this.topPos + 16,
                this.leftPos + this.imageWidth - 8, this.topPos + this.imageHeight - 8, PREVIEW_COLOR);
        drawBorder(guiGraphics, this.leftPos + PREVIEW_X, this.topPos + 16,
                this.imageWidth - PREVIEW_X - 8, this.imageHeight - 24, BORDER_COLOR);
        if (this.picking) {
            guiGraphics.fill(this.leftPos + 6, this.topPos + 12,
                    this.leftPos + PREVIEW_X - 4, this.topPos + this.imageHeight - 8, LIST_COLOR);
            drawBorder(guiGraphics, this.leftPos + 6, this.topPos + 12,
                    PREVIEW_X - 10, this.imageHeight - 20, BORDER_COLOR);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        guiGraphics.drawString(this.font, this.title, 8, 6, 0xFFFFFF, false);
        int labelColor = 0xA0A0A0;
        if (!this.picking) {
            guiGraphics.drawString(this.font, Component.translatable("gui.irelectricage.support.pole_type"),
                    8, 16, labelColor, false);
            String heightText = Component.translatable("gui.irelectricage.height").getString()
                    + " " + String.format("%.1f", this.menu.getHeight());
            guiGraphics.drawString(this.font, Component.literal(heightText),
                    8 + CATEGORY_WIDTH / 2 - this.font.width(heightText) / 2, 58, 0xFFFFFF, false);
            if (SupportRegistry.all(SupportCategory.POLE).isEmpty()) {
                guiGraphics.drawString(this.font, Component.translatable("gui.irelectricage.support.empty"),
                        8, 34, 0xFF6666, false);
            }
            guiGraphics.drawString(this.font, Component.translatable("gui.irelectricage.support.hint"),
                    70, 6, 0x808080, false);
        } else {
            guiGraphics.drawString(this.font, Component.translatable("gui.irelectricage.support.pole_type"),
                    70, 18, 0xFFFFFF, false);
            int total = SupportRegistry.all(SupportCategory.POLE).size();
            guiGraphics.drawString(this.font, Component.literal((this.scroll + 1) + "-"
                            + Math.min(total, this.scroll + VISIBLE_ROWS) + " / " + total),
                    8, this.imageHeight - 30, labelColor, false);
        }
        guiGraphics.drawString(this.font, Component.translatable("gui.irelectricage.support.preview"),
                PREVIEW_X + 6, 22, labelColor, false);
    }

    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        refreshLabels();
        updatePreviewTarget(mouseX, mouseY);
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        renderPreview(guiGraphics);
        renderSelectionNames(guiGraphics);
    }

    private void updatePreviewTarget(int mouseX, int mouseY) {
        if (!this.picking) {
            return;
        }
        int localY = mouseY - this.topPos - LIST_TOP;
        int row = localY / ROW_HEIGHT;
        if (localY < 0 || row >= VISIBLE_ROWS
                || mouseX < this.leftPos + 8 || mouseX > this.leftPos + 8 + CATEGORY_WIDTH) {
            this.previewType = null;
            return;
        }
        List<SupportType> types = SupportRegistry.all(SupportCategory.POLE);
        int index = this.scroll + row;
        this.previewType = index >= 0 && index < types.size() ? types.get(index) : null;
    }

    private void renderPreview(GuiGraphics guiGraphics) {
        SupportType target = this.previewType;
        if (target == null) {
            target = currentPole();
        }
        float centerX = this.leftPos + PREVIEW_X + 60.0F;
        float centerY = this.topPos + 88.0F;
        if (target != null && ObjModelRenderer.render(guiGraphics, target.model(), centerX, centerY, 130.0F, 20.0F,
                target.scale())) {
            return;
        }
        PoseStack poseStack = guiGraphics.pose();
        poseStack.pushPose();
        poseStack.translate(centerX, centerY, 100.0D);
        poseStack.scale(40.0F, -40.0F, 40.0F);
        poseStack.mulPose(Axis.XP.rotationDegrees(20.0F));
        poseStack.mulPose(Axis.YP.rotationDegrees(40.0F));
        poseStack.translate(-0.5D, -0.5D, -0.5D);
        guiGraphics.flush();
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(
                ModBlocks.SUPPORT_POLE.get().defaultBlockState(),
                poseStack,
                guiGraphics.bufferSource(),
                0xF000F0,
                net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
        guiGraphics.flush();
        poseStack.popPose();
    }

    private void renderSelectionNames(GuiGraphics guiGraphics) {
        int x = this.leftPos + PREVIEW_X + 6;
        int y = this.topPos + this.imageHeight - 40;
        SupportType target = this.previewType != null ? this.previewType : currentPole();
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
