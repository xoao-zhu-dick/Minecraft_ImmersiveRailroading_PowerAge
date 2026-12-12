package com.xoao.electricage.item;

import java.util.List;

import com.xoao.electricage.Config;
import com.xoao.electricage.menu.SupportPoleMenu;
import com.xoao.electricage.support.RemoteTarget;
import com.xoao.electricage.support.SupportPlacement;
import com.xoao.electricage.support.SupportPoleBlockEntity;
import com.xoao.electricage.support.SupportSelection;
import com.xoao.electricage.support.SupportType;
import com.xoao.electricage.track.TrackMarkerManager;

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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Handheld support-pole placement tool.
 *
 * <p>The first right click opens the configuration screen. Pressing save stores
 * the selection on this item; afterwards a plain right click places the
 * assembly at the aimed block, while sneaking and right clicking reopens the
 * screen. A translucent preview is drawn in the world while the tool is held.</p>
 */
public final class CatenaryPoleItem extends Item {
    public static final double REACH = 6.0D;

    public CatenaryPoleItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!Config.ENABLE_ELECTRIC_SYSTEM.getAsBoolean()) {
            return InteractionResultHolder.pass(stack);
        }
        if (player.isShiftKeyDown()) {
            openMenu(player, menuAnchor(player));
            return InteractionResultHolder.success(stack);
        }
        SupportSelection selection = SupportSelection.read(stack);
        if (!selection.isComplete()) {
            openMenu(player, menuAnchor(player));
            return InteractionResultHolder.success(stack);
        }
        BlockPos anchor = aimedAnchor(player);
        if (anchor == null) {
            // Aiming at the sky: open the tool instead of doing nothing.
            openMenu(player, menuAnchor(player));
            return InteractionResultHolder.success(stack);
        }
        place(player, anchor, selection);
        return InteractionResultHolder.success(stack);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !Config.ENABLE_ELECTRIC_SYSTEM.getAsBoolean()) {
            return InteractionResult.PASS;
        }
        if (player.isShiftKeyDown()) {
            BlockPos anchor = aimedAnchor(player);
            if (anchor == null) {
                anchor = context.getClickedPos().relative(context.getClickedFace());
            }
            openMenu(player, anchor);
            return InteractionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.SUCCESS;
        }
        Level level = context.getLevel();
        ItemStack stack = context.getItemInHand();
        // A rail click only stores the facing direction: the next click on a
        // free block within 50 blocks places a line-end column away from track.
        if (TrackMarkerManager.findRailMarker(level, context.getClickedPos()) != null) {
            RemoteTarget.write(stack, context.getClickedPos());
            serverPlayer.displayClientMessage(
                    Component.translatable("gui.irelectricage.support.remote_pick"), true);
            return InteractionResult.SUCCESS;
        }
        SupportSelection selection = SupportSelection.read(stack);
        BlockPos anchor = aimedAnchor(player);
        if (anchor == null) {
            anchor = context.getClickedPos().relative(context.getClickedFace());
        }
        if (!selection.isComplete()) {
            openMenu(serverPlayer, anchor);
            return InteractionResult.SUCCESS;
        }
        RemoteTarget remote = RemoteTarget.read(stack);
        if (remote != null) {
            if (anchor.distSqr(remote.rail()) > 50.0D * 50.0D) {
                serverPlayer.displayClientMessage(
                        Component.translatable("gui.irelectricage.support.remote_far"), true);
                return InteractionResult.SUCCESS;
            }
            if (SupportPlacement.placeRemote(serverPlayer, anchor, remote.rail(), selection.pole(),
                    selection.height()) == SupportPlacement.Result.SUCCESS) {
                RemoteTarget.clear(stack);
                serverPlayer.displayClientMessage(
                        Component.translatable("gui.irelectricage.support.remote_success"), true);
            }
            return InteractionResult.SUCCESS;
        }
        place(player, anchor, selection);
        return InteractionResult.SUCCESS;
    }

    /** Anchor a normal block would occupy; {@code null} when nothing is in reach. */
    public static BlockPos aimedAnchor(Player player) {
        HitResult hit = player.pick(REACH, 1.0F, false);
        if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
            return blockHit.getBlockPos().relative(blockHit.getDirection());
        }
        return null;
    }

    /**
     * Like {@link #aimedAnchor(Player)} but never null, so right clicking the sky
     * still opens the configuration screen.
     */
    private static BlockPos menuAnchor(Player player) {
        BlockPos anchor = aimedAnchor(player);
        return anchor != null ? anchor : BlockPos.containing(player.position());
    }

    private static void openMenu(Player player, BlockPos anchor) {
        if (!(player instanceof ServerPlayer serverPlayer) || anchor == null) {
            return;
        }
        // Placement no longer depends on pre-existing wire nodes; the arm aims
        // at the nearest track and wires are connected by hand afterwards.
        serverPlayer.openMenu(
                new SimpleMenuProvider(
                        (containerId, inventory, p) -> new SupportPoleMenu(containerId, inventory, anchor, List.of()),
                        Component.translatable("gui.irelectricage.support.title")),
                buffer -> {
                    buffer.writeBlockPos(anchor);
                    buffer.writeVarInt(0);
                });
    }

    private static void place(Player player, BlockPos anchor, SupportSelection selection) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        SupportType pole = selection.pole();
        List<SupportType> rods = selection.rods();
        SupportType circuit = selection.circuit();
        if (pole == null) {
            serverPlayer.displayClientMessage(
                    Component.translatable("gui.irelectricage.support.fail.no_selection"), true);
            return;
        }
        // The arm always faces the nearest track (a switch reports every
        // branch), never a wire node left over from another line.
        SupportPlacement.Result result = SupportPlacement.place(
                serverPlayer, anchor, null, pole, rods, circuit, selection.doubleSide(),
                selection.height(), selection.anchorId(), selection.anchorMirror());
        if (result != SupportPlacement.Result.SUCCESS) {
            // Only reopen the tool when this spot genuinely cannot take a pole.
            // A transient mismatch used to hijack a clearly valid (green)
            // preview and open the menu instead of placing.
            if (!SupportPlacement.canPlace(serverPlayer.serverLevel(), anchor, selection.height())) {
                openMenu(serverPlayer, anchor);
            }
            return;
        }
        boolean bothSides = !selection.doubleSide()
                || (serverPlayer.serverLevel().getBlockEntity(anchor) instanceof SupportPoleBlockEntity placed
                && placed.hasSecondSide());
        serverPlayer.displayClientMessage(
                Component.translatable(bothSides
                        ? "gui.irelectricage.support.success"
                        : "gui.irelectricage.support.side_missing"), true);
    }
}
