package com.xoao.electricage.item;

import com.xoao.electricage.Config;
import com.xoao.electricage.support.AddonSelection;
import com.xoao.electricage.support.JumperPlacement;
import com.xoao.electricage.support.JumperTarget;
import com.xoao.electricage.support.SupportCategory;
import com.xoao.electricage.support.SupportPoleBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * Jumper-clamp tool.
 *
 * <p>Right clicking air opens the grid picker. Right clicking a switch (or one
 * of its exposed {@code outN} terminals) pins that terminal on the tool; right
 * clicking a contact wire then installs the clamp and ties its same-numbered
 * {@code inN} to the pinned output. Shift-right-clicking a clamp or its wire
 * removes it.</p>
 */
public final class GripItem extends SupportAddonItem {
    /** How far along the look ray a contact wire can be when placing. */
    private static final double PICK_DISTANCE = 24.0D;

    public GripItem(Properties properties, SupportCategory category) {
        super(properties, category);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!Config.ENABLE_ELECTRIC_SYSTEM.getAsBoolean()) {
            return InteractionResultHolder.pass(stack);
        }
        if (level.isClientSide) {
            return InteractionResultHolder.success(stack);
        }
        handle(level, player, stack, null);
        return InteractionResultHolder.success(stack);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !Config.ENABLE_ELECTRIC_SYSTEM.getAsBoolean()) {
            return InteractionResult.PASS;
        }
        if (!(player instanceof ServerPlayer)) {
            return InteractionResult.SUCCESS;
        }
        handle(context.getLevel(), player, context.getItemInHand(), context.getClickedPos());
        return InteractionResult.SUCCESS;
    }

    private void handle(Level level, Player player, ItemStack stack, BlockPos clicked) {
        JumperPlacement.SwitchTarget switchTarget =
                JumperPlacement.pickSwitch(level, player, PICK_DISTANCE);
        JumperPlacement.Target span = JumperPlacement.pick(level, player, PICK_DISTANCE);
        JumperPlacement.Installed installed =
                JumperPlacement.pickInstalled(level, player, PICK_DISTANCE);

        if (player.isShiftKeyDown()) {
            if (installed != null && JumperPlacement.remove(level, player, installed)) {
                return;
            }
            if (span != null && JumperPlacement.removeNearestOnSpan(level, player, span)) {
                return;
            }
            openMenu(player);
            return;
        }

        // 再次右击同一个网格（已选好开关后）直接取消跳线。
        JumperTarget pinned = JumperTarget.read(stack);
        if (pinned != null && installed != null
                && (span == null || installed.along() < span.along() + 0.1D)
                && (switchTarget == null || installed.along() < switchTarget.along() - 0.1D)) {
            if (JumperPlacement.remove(level, player, installed)) {
                JumperTarget.clear(stack);
                return;
            }
        }

        // 右击开关（或它的 out 标记）先选定端子，不再弹菜单。
        if (switchTarget != null && (span == null || switchTarget.along() < span.along())) {
            JumperPlacement.selectTerminal(player, stack, switchTarget);
            return;
        }
        if (clicked != null
                && level.getBlockEntity(clicked) instanceof SupportPoleBlockEntity pole
                && !pole.switchId().isEmpty()) {
            JumperPlacement.selectSwitch(player, stack, pole);
            return;
        }

        AddonSelection selection = AddonSelection.read(stack);
        if (selection == null || selection.id().isEmpty()) {
            openMenu(player);
            return;
        }
        if (span == null) {
            openMenu(player);
            return;
        }
        JumperTarget forced = JumperTarget.read(stack);
        JumperPlacement.Result result = JumperPlacement.install(level, player, span,
                selection.id(), selection.mirror(), forced);
        if (result == JumperPlacement.Result.INSTALLED
                || result == JumperPlacement.Result.REMOVED) {
            JumperTarget.clear(stack);
        }
    }
}
