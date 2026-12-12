package com.xoao.electricage.menu;

import java.util.List;

import com.xoao.electricage.item.SupportAddonItem;
import com.xoao.electricage.registry.ModMenus;
import com.xoao.electricage.support.AddonSelection;
import com.xoao.electricage.support.SupportCategory;
import com.xoao.electricage.support.SupportRegistry;
import com.xoao.electricage.support.SupportType;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;

/**
 * Model picker of one add-on tool.
 *
 * <p>Works like the pole tool screen: the choice is stored on the held item
 * when the screen closes, and the next right click on a support column applies
 * it directly.</p>
 */
public final class SupportAddonMenu extends AbstractContainerMenu {
    public static final int BUTTON_BASE = 70_000;
    public static final int BUTTON_NONE = 40_020;
    public static final int BUTTON_MIRROR = 40_021;
    public static final int BUTTON_CONFIRM = 40_002;
    public static final int BUTTON_CANCEL = 40_003;

    private static final int DATA_INDEX = 0;
    private static final int DATA_MIRROR = 1;

    private final SupportCategory category;

    private int index;
    private boolean mirror;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int slot) {
            return switch (slot) {
                case DATA_INDEX -> index;
                case DATA_MIRROR -> mirror ? 1 : 0;
                default -> 0;
            };
        }

        @Override
        public void set(int slot, int value) {
            switch (slot) {
                case DATA_INDEX -> index = value;
                case DATA_MIRROR -> mirror = value != 0;
                default -> {
                }
            }
        }

        @Override
        public int getCount() {
            return DATA_MIRROR + 1;
        }
    };

    public SupportAddonMenu(int containerId, Inventory inventory, SupportCategory category) {
        super(ModMenus.SUPPORT_ADDON.get(), containerId);
        this.category = category;
        AddonSelection stored = AddonSelection.read(heldTool(inventory.player, category));
        this.index = stored == null ? -1 : indexOf(stored.id());
        this.mirror = stored != null && stored.mirror();
        addDataSlots(this.data);
    }

    public SupportAddonMenu(int containerId, Inventory inventory, FriendlyByteBuf buffer) {
        this(containerId, inventory, SupportCategory.values()[buffer.readVarInt()]);
    }

    public SupportCategory category() {
        return this.category;
    }

    public int getIndex() {
        return this.index;
    }

    public boolean isMirror() {
        return this.mirror;
    }

    private int indexOf(String id) {
        if (id == null || id.isEmpty()) {
            return -1;
        }
        List<SupportType> types = SupportRegistry.all(this.category);
        for (int i = 0; i < types.size(); i++) {
            if (types.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /** Currently chosen model id, empty for "none". */
    public String selectedId() {
        SupportType type = SupportRegistry.byIndex(this.category, this.index);
        return type == null ? "" : type.id();
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player.level().isClientSide) {
            return false;
        }
        if (id >= BUTTON_BASE && id < BUTTON_BASE + 1_000) {
            this.index = id - BUTTON_BASE;
        } else if (id == BUTTON_NONE) {
            this.index = -1;
        } else if (id == BUTTON_MIRROR
                && (this.category == SupportCategory.ANCHOR || this.category == SupportCategory.GRID)) {
            this.mirror = !this.mirror;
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
        ItemStack stack = heldTool(player, this.category);
        if (stack.isEmpty()) {
            return;
        }
        new AddonSelection(selectedId(), this.mirror).write(stack);
        if (player instanceof ServerPlayer serverPlayer) {
            serverPlayer.displayClientMessage(
                    Component.translatable("gui.irelectricage.support.saved"), true);
            serverPlayer.closeContainer();
        }
    }

    /** The add-on tool of this category the player is holding. */
    public static ItemStack heldTool(Player player, SupportCategory category) {
        ItemStack main = player.getMainHandItem();
        if (isTool(main, category)) {
            return main;
        }
        ItemStack offhand = player.getOffhandItem();
        if (isTool(offhand, category)) {
            return offhand;
        }
        for (ItemStack stack : player.getInventory().items) {
            if (isTool(stack, category)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private static boolean isTool(ItemStack stack, SupportCategory category) {
        return stack.getItem() instanceof SupportAddonItem item && item.category() == category;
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
