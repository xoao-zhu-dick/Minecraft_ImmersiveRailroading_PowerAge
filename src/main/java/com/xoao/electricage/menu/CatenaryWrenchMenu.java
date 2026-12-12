package com.xoao.electricage.menu;

import java.util.ArrayList;
import java.util.List;

import com.xoao.electricage.catenary.CatenaryComponents;
import com.xoao.electricage.catenary.CatenaryRegistry;
import com.xoao.electricage.catenary.CatenaryType;
import com.xoao.electricage.item.CatenaryWrenchItem;
import com.xoao.electricage.item.WrenchSettings;
import com.xoao.electricage.registry.ModMenus;
import com.xoao.electricage.track.TrackType;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;

/**
 * Server-authoritative configuration menu for the catenary wrench.
 *
 * <p>Button clicks are sent through vanilla {@code ServerboundContainerButtonClickPacket}
 * and the three settings are mirrored to the client with vanilla data slots, so no
 * custom network protocol is introduced.</p>
 */
public final class CatenaryWrenchMenu extends AbstractContainerMenu {
    public static final int BUTTON_CATENARY_BASE = 20_000;
    public static final int BUTTON_SPECIAL_BASE = 30_000;
    public static final int BUTTON_HEIGHT_BASE = 100_000_000;

    private static final int DATA_CATENARY = 0;
    private static final int DATA_HEIGHT = 1;
    private static final int DATA_SPECIALS = 2;

    private final InteractionHand hand;

    /** Kept only so the wrench NBT round-trips; the pole tool owns the gauge. */
    private TrackType trackType = TrackType.STANDARD;
    private int catenaryIndex;
    private String catenaryId = "";
    private int heightMicro = Math.round(WrenchSettings.DEFAULT_HEIGHT * 1_000_000.0F);
    /** Bit mask of the add-on components enabled for the next stamp. */
    private int specialMask;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case DATA_CATENARY -> catenaryIndex;
                case DATA_HEIGHT -> heightMicro;
                case DATA_SPECIALS -> specialMask;
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            switch (index) {
                case DATA_CATENARY -> catenaryIndex = value;
                case DATA_HEIGHT -> heightMicro = value;
                case DATA_SPECIALS -> specialMask = value;
                default -> {
                }
            }
        }

        @Override
        public int getCount() {
            return 3;
        }
    };

    public CatenaryWrenchMenu(int containerId, Inventory inventory, InteractionHand hand, Player player) {
        super(ModMenus.CATENARY_WRENCH.get(), containerId);
        this.hand = hand;

        if (!player.level().isClientSide) {
            ItemStack stack = player.getItemInHand(hand);
            WrenchSettings settings = WrenchSettings.read(stack);
            this.trackType = settings.trackType();
            this.catenaryId = settings.catenaryId();
            int index = CatenaryRegistry.indexOf(settings.catenaryId());
            this.catenaryIndex = Math.max(index, 0);
            this.heightMicro = settings.heightMicro();
            this.specialMask = maskOf(settings.specials());
            // Normalize missing-but-defaulted fields back into the item NBT.
            persist(player);
        }

        addDataSlots(this.data);
    }

    public int getCatenaryIndex() {
        return this.catenaryIndex;
    }

    public CatenaryType getCatenary() {
        return CatenaryRegistry.byIndex(this.catenaryIndex);
    }

    public float getHeight() {
        return WrenchSettings.fromMicro(this.heightMicro);
    }

    /** Enabled add-on components as a bit mask, for the checkbox list. */
    public int getSpecialsMask() {
        return this.specialMask;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player.level().isClientSide) {
            return false;
        }
        if (id >= BUTTON_CATENARY_BASE && id < BUTTON_CATENARY_BASE + 1_000) {
            int index = id - BUTTON_CATENARY_BASE;
            if (index >= 0 && index < CatenaryRegistry.all().size()) {
                CatenaryType catenary = CatenaryRegistry.byIndex(index);
                this.catenaryIndex = index;
                if (catenary != null) {
                    this.catenaryId = catenary.id();
                }
            }
        } else if (id >= BUTTON_SPECIAL_BASE && id < BUTTON_SPECIAL_BASE + 1_000) {
            int index = id - BUTTON_SPECIAL_BASE;
            if (index >= 0 && index < CatenaryComponents.specials().size() && index < 32) {
                this.specialMask ^= 1 << index;
            }
        } else if (id >= BUTTON_HEIGHT_BASE) {
            int micro = id - BUTTON_HEIGHT_BASE;
            this.heightMicro = Math.max(
                    Math.round(WrenchSettings.MIN_HEIGHT * 1_000_000.0F),
                    Math.min(Math.round(WrenchSettings.MAX_HEIGHT * 1_000_000.0F), micro));
        } else {
            return false;
        }

        persist(player);
        broadcastChanges();
        return true;
    }

    @Override
    public void removed(Player player) {
        if (!player.level().isClientSide) {
            persist(player);
        }
        super.removed(player);
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    private void persist(Player player) {
        ItemStack stack = player.getItemInHand(this.hand);
        if (!(stack.getItem() instanceof CatenaryWrenchItem)) {
            return;
        }
        CatenaryType catenary = getCatenary();
        String id = catenary == null ? this.catenaryId : catenary.id();
        WrenchSettings.write(stack,
                new WrenchSettings(this.trackType, id, getHeight(), enabledSpecials()));
    }

    /** Component ids selected by the checkbox mask, in catalogue order. */
    private List<String> enabledSpecials() {
        List<String> ids = new ArrayList<>();
        List<CatenaryComponents.Component> addOns = CatenaryComponents.specials();
        for (int i = 0; i < addOns.size() && i < 32; i++) {
            if ((this.specialMask & (1 << i)) != 0) {
                ids.add(addOns.get(i).id());
            }
        }
        return ids;
    }

    private static int maskOf(List<String> enabled) {
        int mask = 0;
        List<CatenaryComponents.Component> addOns = CatenaryComponents.specials();
        for (int i = 0; i < addOns.size() && i < 32; i++) {
            if (enabled.contains(addOns.get(i).id())) {
                mask |= 1 << i;
            }
        }
        return mask;
    }
}
