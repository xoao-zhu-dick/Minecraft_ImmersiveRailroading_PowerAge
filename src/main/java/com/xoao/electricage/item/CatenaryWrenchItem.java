package com.xoao.electricage.item;

import com.xoao.electricage.Config;
import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.catenary.CatenaryRegistry;
import com.xoao.electricage.catenary.CatenaryType;
import com.xoao.electricage.menu.CatenaryWrenchMenu;
import com.xoao.electricage.support.SupportPoleBlockEntity;
import com.xoao.electricage.support.SupportPlacement;
import com.xoao.electricage.support.WireLinks;
import com.xoao.electricage.track.TrackMarker;
import com.xoao.electricage.track.TrackMarkerManager;
import com.xoao.electricage.track.TrackType;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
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
 * Handheld catenary wrench.
 *
 * <p>Wire nodes are resolved on the client (see
 * {@code client.WrenchInputHandler}) and sent to the server as a
 * {@link WrenchActionPayload}, so a highlighted node can never fall through to
 * the menu. Right clicking a track stamps the current wire style on the whole
 * segment (parent rail tile); right clicking anything else opens the
 * configuration menu.</p>
 */
public final class CatenaryWrenchItem extends Item {
    /** How far along the look ray a wire node may be when right-clicking air. */
    private static final double AIR_PICK_DISTANCE = 8.0D;

    public CatenaryWrenchItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!Config.ENABLE_ELECTRIC_SYSTEM.getAsBoolean()) {
            return InteractionResultHolder.pass(stack);
        }
        if (!level.isClientSide) {
            // Nodes come from the client input handler; the server only runs
            // the action packet.
            return InteractionResultHolder.success(stack);
        }
        // Fallback for the rare case the input hook did not intercept the key.
        WireLinks.Node node = WireLinks.pick(level, player, AIR_PICK_DISTANCE);
        if (node != null) {
            WireLinks.click(level, player, node);
            WrenchActionPayload.send(WrenchActionPayload.NODE, node.pos(), node.port().ordinal(), hand,
                    node.track(), node.group());
        } else {
            WrenchActionPayload.send(WrenchActionPayload.MENU, BlockPos.ZERO, 0, hand);
        }
        return InteractionResultHolder.success(stack);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !Config.ENABLE_ELECTRIC_SYSTEM.getAsBoolean()) {
            return InteractionResult.PASS;
        }
        if (!context.getLevel().isClientSide && player instanceof ServerPlayer serverPlayer) {
            handleBlock(serverPlayer, context.getLevel(), context.getClickedPos(), context.getHand());
        }
        return InteractionResult.SUCCESS;
    }

    /** Stamps a track marker, or opens the menu when the block is not a rail. */
    private static void handleBlock(ServerPlayer player, Level level, BlockPos clicked, InteractionHand hand) {
        BlockPos marker = TrackMarkerManager.findRailMarker(level, clicked);
        if (marker == null || !(level instanceof ServerLevel serverLevel)) {
            openMenu(player, hand);
            return;
        }
        stampStyle(player, hand, serverLevel, marker);
    }

    /**
     * Writes the wrench's current wire style to one track segment.
     *
     * @return the catenary id now stored on the segment, or null when there is
     *         no segment to write to
     */
    static String stampStyle(ServerPlayer player, InteractionHand hand, ServerLevel level, BlockPos marker) {
        if (marker == null) {
            return null;
        }
        ItemStack stack = player.getItemInHand(hand);
        WrenchSettings settings = WrenchSettings.read(stack);
        // The gauge always comes from the rail itself; only the wire style is
        // chosen by the player.
        TrackMarker existing = TrackMarkerManager.getMarker(level, marker);
        TrackType trackType = SupportPlacement.trackTypeAt(level, marker);
        float height = existing != null ? existing.height() : settings.height();
        String catenaryId = settings.catenaryId();
        if (catenaryId.isEmpty()) {
            catenaryId = existing != null ? existing.catenaryId() : CatenaryRegistry.defaultId();
        }
        if (TrackMarkerManager.applyMarker(level, marker, trackType, catenaryId, height)) {
            CatenaryType catenary = CatenaryRegistry.get(catenaryId);
            IRElectricAge.LOGGER.info("[wrench] style {} stamped on {}", catenaryId, marker);
            player.displayClientMessage(Component.translatable("gui.irelectricage.catenary_wrench.applied",
                    catenary == null ? catenaryId : catenary.displayName()), true);
        }
        return catenaryId;
    }

    /**
     * Applies the wrench's wire style to the segment a support pole serves.
     *
     * <p>Called whenever a wire node is clicked so the style picked in the menu
     * lands on the segments that are actually being wired. Poles placed before
     * their segment was stored get bound to the nearest track once.</p>
     */
    static void stampPoleStyle(ServerPlayer player, InteractionHand hand, ServerLevel level, SupportPoleBlockEntity pole) {
        BlockPos marker = pole.railPos();
        if (marker == null) {
            marker = TrackMarkerManager.findMarkerAround(level, pole.getBlockPos(), 3);
            if (marker == null) {
                IRElectricAge.LOGGER.info("[wrench] no track found around pole {}", pole.getBlockPos());
                return;
            }
            pole.bindRail(marker);
        }
        String catenaryId = stampStyle(player, hand, level, marker);
        if (catenaryId != null) {
            pole.setCatenary(catenaryId);
        }
    }

    /** Opens the configuration menu; also called from the packet handler. */
    static void openMenu(ServerPlayer player, InteractionHand hand) {
        player.openMenu(
                new SimpleMenuProvider(
                        (containerId, inventory, p) -> new CatenaryWrenchMenu(containerId, inventory, hand, p),
                        Component.translatable("gui.irelectricage.catenary_wrench.title")),
                buffer -> buffer.writeVarInt(hand.ordinal()));
    }
}
