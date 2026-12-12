package com.xoao.electricage.item;

import java.util.List;

import com.xoao.electricage.Config;
import com.xoao.electricage.menu.SupportAddonMenu;
import com.xoao.electricage.support.AddonSelection;
import com.xoao.electricage.support.SupportCategory;
import com.xoao.electricage.support.SupportPoleBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * Tool that fits one add-on category (registration arm, power circuit, guy
 * anchor or high-voltage switch) onto a placed support column.
 *
 * <p>Like the pole tool: right-clicking air opens the model picker, and later
 * right clicks on a support column apply the saved model directly.</p>
 */
public class SupportAddonItem extends Item {
    private final SupportCategory category;

    public SupportAddonItem(Properties properties, SupportCategory category) {
        super(properties);
        this.category = category;
    }

    public SupportCategory category() {
        return this.category;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!Config.ENABLE_ELECTRIC_SYSTEM.getAsBoolean()) {
            return InteractionResultHolder.pass(stack);
        }
        openMenu(player);
        return InteractionResultHolder.success(stack);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !Config.ENABLE_ELECTRIC_SYSTEM.getAsBoolean()) {
            return InteractionResult.PASS;
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.SUCCESS;
        }
        BlockPos pos = context.getClickedPos();
        if (!(context.getLevel().getBlockEntity(pos) instanceof SupportPoleBlockEntity pole)) {
            return InteractionResult.SUCCESS;
        }
        if (player.isShiftKeyDown()) {
            openMenu(serverPlayer);
            return InteractionResult.SUCCESS;
        }
        if (pole.remote() && this.category != SupportCategory.ANCHOR) {
            serverPlayer.displayClientMessage(
                    Component.translatable("gui.irelectricage.addon.remote_only_anchor"), true);
            return InteractionResult.SUCCESS;
        }
        AddonSelection selection = AddonSelection.read(context.getItemInHand());
        if (selection == null) {
            openMenu(serverPlayer);
            return InteractionResult.SUCCESS;
        }
        apply(pole, selection);
        return InteractionResult.SUCCESS;
    }

    private void apply(SupportPoleBlockEntity pole, AddonSelection selection) {
        String id = selection.id();
        switch (this.category) {
            case ROD -> pole.setRods(id.isEmpty() ? List.of() : List.of(id));
            case CIRCUIT -> pole.setCircuit(id);
            case ANCHOR -> {
                pole.setAnchor(id);
                pole.setAnchorMirror(selection.mirror());
            }
            case SWITCH -> pole.setSwitch(id);
            default -> {
            }
        }
    }

    protected void openMenu(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        serverPlayer.openMenu(
                new SimpleMenuProvider(
                        (containerId, inventory, p) -> new SupportAddonMenu(containerId, inventory, this.category),
                        Component.translatable(titleKey())),
                buffer -> buffer.writeVarInt(this.category.ordinal()));
    }

    private String titleKey() {
        return switch (this.category) {
            case ROD -> "gui.irelectricage.addon.arm";
            case CIRCUIT -> "gui.irelectricage.addon.feeder";
            case ANCHOR -> "gui.irelectricage.addon.anchor";
            case SWITCH -> "gui.irelectricage.addon.switch";
            case GRID -> "gui.irelectricage.addon.grip";
            default -> "gui.irelectricage.support.title";
        };
    }
}
