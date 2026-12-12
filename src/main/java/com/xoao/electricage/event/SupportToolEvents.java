package com.xoao.electricage.event;

import com.xoao.electricage.Config;
import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.item.CatenaryFrameItem;
import com.xoao.electricage.item.CatenaryPoleItem;
import com.xoao.electricage.item.SupportAddonItem;

import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Makes the pole tool own right clicks on blocks.
 *
 * <p>Without this a block that consumes the interaction (for example an
 * Immersive Railroading rail) would swallow the click before
 * {@link CatenaryPoleItem#useOn} runs, so the screen would never open.</p>
 */
@EventBusSubscriber(modid = IRElectricAge.MODID)
public final class SupportToolEvents {
    private SupportToolEvents() {
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        ItemStack stack = event.getItemStack();
        boolean tool = stack.getItem() instanceof CatenaryPoleItem
                || stack.getItem() instanceof SupportAddonItem
                || stack.getItem() instanceof CatenaryFrameItem;
        if (!tool || !Config.ENABLE_ELECTRIC_SYSTEM.getAsBoolean()) {
            return;
        }
        event.setUseBlock(TriState.FALSE);
        event.setUseItem(TriState.TRUE);
    }
}
