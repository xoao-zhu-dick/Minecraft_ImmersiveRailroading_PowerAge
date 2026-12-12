package com.xoao.electricage.menu;

import java.util.List;

import com.xoao.electricage.item.CatenaryPoleItem;
import com.xoao.electricage.registry.ModMenus;
import com.xoao.electricage.support.SupportCategory;
import com.xoao.electricage.support.SupportRegistry;
import com.xoao.electricage.support.SupportSelection;
import com.xoao.electricage.support.SupportType;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Placement screen state for the support-pole tool.
 *
 * <p>The tool only picks the column and its contact-wire height; registration
 * arms, power circuits and guy anchors are fitted afterwards with their own
 * tools by right-clicking the placed column.</p>
 */
public final class SupportPoleMenu extends AbstractContainerMenu {
    public static final int BUTTON_POLE_BASE = 10_000;
    public static final int BUTTON_CONFIRM = 40_002;
    public static final int BUTTON_CANCEL = 40_003;
    public static final int BUTTON_HEIGHT_MINUS = 40_004;
    public static final int BUTTON_HEIGHT_PLUS = 40_005;

    private static final int DATA_POLE = 0;
    private static final int DATA_HEIGHT = 1;

    private static final int HEIGHT_SCALE = 100;
    private static final float HEIGHT_STEP = 0.5F;
    private static final float HEIGHT_MIN = 0.5F;
    private static final float HEIGHT_MAX = 20.0F;

    private final BlockPos anchor;
    private final List<Vec3> nodes;

    private int poleIndex;
    private float height;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case DATA_POLE -> poleIndex;
                case DATA_HEIGHT -> Math.round(height * HEIGHT_SCALE);
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            switch (index) {
                case DATA_POLE -> poleIndex = value;
                case DATA_HEIGHT -> height = value / (float) HEIGHT_SCALE;
                default -> {
                }
            }
        }

        @Override
        public int getCount() {
            return DATA_HEIGHT + 1;
        }
    };

    public SupportPoleMenu(int containerId, Inventory inventory, BlockPos anchor, List<Vec3> nodes) {
        super(ModMenus.SUPPORT_POLE.get(), containerId);
        this.anchor = anchor;
        this.nodes = List.copyOf(nodes);
        SupportSelection stored = SupportSelection.read(heldTool(inventory.player));
        int storedPole = stored.poleId().isEmpty()
                ? -1 : indexOf(SupportCategory.POLE, stored.poleId());
        this.poleIndex = storedPole >= 0
                ? storedPole : SupportRegistry.defaultIndex(SupportCategory.POLE);
        this.height = stored.height();
        addDataSlots(this.data);
    }

    private static int indexOf(SupportCategory category, String id) {
        if (id == null || id.isEmpty()) {
            return -1;
        }
        List<SupportType> types = SupportRegistry.all(category);
        for (int i = 0; i < types.size(); i++) {
            if (types.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    public SupportPoleMenu(int containerId, Inventory inventory, FriendlyByteBuf buffer) {
        this(containerId, inventory, buffer.readBlockPos(), readNodes(buffer));
    }

    private static List<Vec3> readNodes(FriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        List<Vec3> list = new java.util.ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new Vec3(buffer.readFloat(), buffer.readFloat(), buffer.readFloat()));
        }
        return list;
    }

    public BlockPos getAnchor() {
        return this.anchor;
    }

    public List<Vec3> getNodes() {
        return this.nodes;
    }

    public int getPoleIndex() {
        return this.poleIndex;
    }

    /** Catenary height in blocks: the arm faces the wire at this height. */
    public float getHeight() {
        return this.height;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player.level().isClientSide) {
            return false;
        }
        if (id >= BUTTON_POLE_BASE && id < BUTTON_POLE_BASE + 1_000) {
            this.poleIndex = id - BUTTON_POLE_BASE;
        } else if (id == BUTTON_HEIGHT_MINUS) {
            this.height = clampHeight(this.height - HEIGHT_STEP);
        } else if (id == BUTTON_HEIGHT_PLUS) {
            this.height = clampHeight(this.height + HEIGHT_STEP);
        } else if (id == BUTTON_CONFIRM) {
            confirm(player);
        } else if (id == BUTTON_CANCEL) {
            if (player instanceof ServerPlayer serverPlayer) {
                serverPlayer.closeContainer();
            }
        } else {
            return false;
        }
        broadcastChanges();
        return true;
    }

    private void confirm(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        SupportSelection selection = selection();
        if (selection == null) {
            serverPlayer.displayClientMessage(
                    Component.translatable("gui.irelectricage.support.fail.no_selection"), true);
            return;
        }
        ItemStack stack = heldTool(serverPlayer);
        if (stack.isEmpty()) {
            return;
        }
        selection.write(stack);
        serverPlayer.displayClientMessage(
                Component.translatable("gui.irelectricage.support.saved"), true);
        serverPlayer.closeContainer();
    }

    /** Current screen choices, or {@code null} when no column type is available. */
    public SupportSelection selection() {
        SupportType pole = SupportRegistry.byIndex(SupportCategory.POLE, this.poleIndex);
        if (pole == null) {
            return null;
        }
        return new SupportSelection(pole.id(), List.of(), "", false, this.height, "", false);
    }

    private static float clampHeight(float value) {
        return Math.max(HEIGHT_MIN, Math.min(HEIGHT_MAX, value));
    }

    /** The pole tool the player is holding; used to persist the selection. */
    public static ItemStack heldTool(Player player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() instanceof CatenaryPoleItem) {
            return main;
        }
        ItemStack offhand = player.getOffhandItem();
        if (offhand.getItem() instanceof CatenaryPoleItem) {
            return offhand;
        }
        for (ItemStack stack : player.getInventory().items) {
            if (stack.getItem() instanceof CatenaryPoleItem) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
