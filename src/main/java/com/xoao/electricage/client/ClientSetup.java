package com.xoao.electricage.client;

import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.catenary.CatenaryComponents;
import com.xoao.electricage.catenary.CatenaryRegistry;
import com.xoao.electricage.registry.ModMenus;
import com.xoao.electricage.support.SupportRegistry;

import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@EventBusSubscriber(modid = IRElectricAge.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {
    private ClientSetup() {
    }

    @SubscribeEvent
    public static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(ModMenus.CATENARY_WRENCH.get(), CatenaryWrenchScreen::new);
        event.register(ModMenus.SUPPORT_POLE.get(), SupportPoleScreen::new);
        event.register(ModMenus.SUPPORT_ADDON.get(), SupportAddonScreen::new);
    }

    @SubscribeEvent
    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(CatenaryRegistry.INSTANCE);
        event.registerReloadListener(CatenaryComponents.INSTANCE);
        event.registerReloadListener(SupportRegistry.INSTANCE);
        event.registerReloadListener(new SimplePreparableReloadListener<Object>() {
            @Override
            protected Object prepare(ResourceManager manager, ProfilerFiller profiler) {
                return null;
            }

            @Override
            protected void apply(Object prepared, ResourceManager manager, ProfilerFiller profiler) {
                ObjModelRenderer.clear();
                BakedModelRenderer.clear();
                Animatrix.clear();
                ReadoutControls.clear();
            }
        });
    }
}
