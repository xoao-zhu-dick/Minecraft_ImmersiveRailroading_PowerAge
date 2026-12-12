package com.xoao.electricage.item;

import com.xoao.electricage.Config;
import com.xoao.electricage.client.FrameSpanScreen;
import com.xoao.electricage.frame.FramePlacement;
import com.xoao.electricage.frame.FramePoleBlockEntity;
import com.xoao.electricage.frame.FrameSelection;
import com.xoao.electricage.registry.ModBlocks;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * Handheld soft cross-span tool.
 *
 * <p>The first right click only marks the left column (drawn as a pulsing green
 * preview). The second right click places both columns and links them, so the
 * span between them can be computed and drawn.</p>
 */
public final class CatenaryFrameItem extends Item {
    public CatenaryFrameItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        Level level = context.getLevel();
        if (player == null || !Config.ENABLE_ELECTRIC_SYSTEM.getAsBoolean()) {
            return InteractionResult.PASS;
        }
        ItemStack stack = context.getItemInHand();
        // Right clicking a placed column reopens its span table.
        if (level.getBlockEntity(context.getClickedPos()) instanceof FramePoleBlockEntity column
                && column.mate() != null) {
            if (level.isClientSide) {
                openTable(level, column.getBlockPos(), column.mate());
            }
            return InteractionResult.SUCCESS;
        }
        if (level.isClientSide) {
            // The server owns the marked position and the placement itself, but
            // the table opens as soon as the second position is chosen.
            openAfterSecondClick(context, player, stack);
            return InteractionResult.SUCCESS;
        }
        BlockPos anchor = CatenaryPoleItem.aimedAnchor(player);
        if (anchor == null) {
            anchor = context.getClickedPos().relative(context.getClickedFace());
        }
        if (!placeable(level, anchor)) {
            message(player, "gui.irelectricage.frame.fail.occupied");
            return InteractionResult.SUCCESS;
        }
        BlockPos pending = FrameSelection.pending(stack);
        if (pending == null) {
            // First click: mark only, do not place yet.
            FrameSelection.setPending(stack, anchor);
            message(player, "gui.irelectricage.frame.marked");
            return InteractionResult.SUCCESS;
        }
        if (!FramePlacement.spanInRange(pending, anchor)) {
            message(player, "gui.irelectricage.frame.fail.span");
            return InteractionResult.SUCCESS;
        }
        if (!placeable(level, pending)) {
            FrameSelection.clear(stack);
            message(player, "gui.irelectricage.frame.fail.pending");
            return InteractionResult.SUCCESS;
        }
        if (level instanceof ServerLevel serverLevel) {
            placeColumn(serverLevel, pending, FramePlacement.yawBetween(pending, anchor),
                    false, anchor);
            placeColumn(serverLevel, anchor, FramePlacement.yawBetween(anchor, pending),
                    true, pending);
        }
        FrameSelection.clear(stack);
        message(player, "gui.irelectricage.frame.success");
        return InteractionResult.SUCCESS;
    }

    /** Second click on the client: the span table opens at once. */
    private static void openAfterSecondClick(UseOnContext context, Player player, ItemStack stack) {
        BlockPos pending = FrameSelection.pending(stack);
        if (pending == null) {
            return;
        }
        Level level = context.getLevel();
        BlockPos anchor = CatenaryPoleItem.aimedAnchor(player);
        if (anchor == null) {
            anchor = context.getClickedPos().relative(context.getClickedFace());
        }
        if (anchor.equals(pending) || !FramePlacement.spanInRange(pending, anchor)
                || !placeable(level, anchor) || !placeable(level, pending)) {
            return;
        }
        openTable(level, pending, anchor);
    }

    private static void openTable(Level level, BlockPos column, BlockPos mate) {
        FramePoleBlockEntity be = level.getBlockEntity(column) instanceof FramePoleBlockEntity found
                ? found : null;
        float upper = be != null ? be.upperHeight() : FramePoleBlockEntity.DEFAULT_UPPER;
        float lower = be != null ? be.lowerHeight() : FramePoleBlockEntity.DEFAULT_LOWER;
        float shortest = be != null ? be.shortestDropper() : FramePoleBlockEntity.DEFAULT_SHORTEST;
        int more = be != null ? be.moreTracks() : FramePoleBlockEntity.DEFAULT_MORE;
        double length = mate == null ? 0.0D : Math.sqrt(column.distSqr(mate));
        // The table always lists tracks from the actual left column to the right
        // one; the first placed column is the left one, as in the spreadsheet.
        BlockPos left = be != null && be.right() && mate != null ? mate : column;
        BlockPos right = be != null && be.right() && mate != null ? column : (mate == null ? column : mate);
        FrameSpanScreen.open(left, right, length, upper, lower, shortest, more,
                be != null ? be.tracks() : java.util.List.of(),
                be != null ? be.leftColumnType() : "",
                be != null ? be.rightColumnType() : "");
    }

    private static boolean placeable(Level level, BlockPos pos) {
        return level.getBlockState(pos).canBeReplaced() && level.getBlockEntity(pos) == null;
    }

    private static void placeColumn(ServerLevel level, BlockPos pos, float yaw,
                                    boolean right, BlockPos mate) {
        level.setBlock(pos, ModBlocks.FRAME_POLE.get().defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof FramePoleBlockEntity column) {
            column.configure(yaw, right, mate);
        }
    }

    private static void message(Player player, String key) {
        player.displayClientMessage(Component.translatable(key), true);
    }
}
