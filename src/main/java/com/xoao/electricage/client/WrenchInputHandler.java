package com.xoao.electricage.client;

import com.xoao.electricage.Config;
import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.item.CatenaryWrenchItem;
import com.xoao.electricage.item.WrenchActionPayload;
import com.xoao.electricage.support.WireLinks;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;

/**
 * Handles the wrench right click before the block under the crosshair can
 * consume it.
 *
 * <p>Some blocks (notably rails) swallow the use action on the client, so the
 * item's own {@code useOn} never runs there even though the server still
 * receives the interaction. That made the wire nodes unreachable on the client
 * and left the server with nothing to highlight or connect. Resolving the node
 * here, at the key-press stage, keeps both sides in sync: the client selects
 * and highlights immediately and sends the resolved node to the server.</p>
 */
@EventBusSubscriber(modid = IRElectricAge.MODID, value = Dist.CLIENT)
public final class WrenchInputHandler {
    /** Same reach as the rendered node highlight. */
    private static final double PICK_DISTANCE = 8.0D;

    private WrenchInputHandler() {
    }

    @SubscribeEvent
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem() || event.isAttack() || event.isPickBlock()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        Level level = minecraft.level;
        if (player == null || level == null || minecraft.gameMode == null || minecraft.screen != null) {
            return;
        }
        InteractionHand hand = event.getHand();
        if (!(player.getItemInHand(hand).getItem() instanceof CatenaryWrenchItem)) {
            return;
        }
        if (!Config.ENABLE_ELECTRIC_SYSTEM.getAsBoolean()) {
            return;
        }

        WireLinks.Node node = WireLinks.pick(level, player, PICK_DISTANCE);
        if (node != null) {
            WireLinks.click(level, player, node);
            WrenchActionPayload.send(WrenchActionPayload.NODE, node.pos(), node.port().ordinal(), hand,
                    node.track(), node.group());
            event.setSwingHand(true);
            event.setCanceled(true);
            IRElectricAge.LOGGER.info("[wrench] node {} {} hand={}", node.pos(), node.port(), hand);
            return;
        }
        // Nothing under the crosshair: right clicking air opens the menu. A
        // clicked block is left to the server, which stamps track markers.
        if (minecraft.hitResult == null || minecraft.hitResult.getType() == HitResult.Type.MISS) {
            WrenchActionPayload.send(WrenchActionPayload.MENU, BlockPos.ZERO, 0, hand);
            event.setSwingHand(true);
            event.setCanceled(true);
            IRElectricAge.LOGGER.info("[wrench] menu hand={}", hand);
        }
    }
}
