package com.xoao.electricage;

import com.mojang.logging.LogUtils;
import com.xoao.electricage.catenary.CatenaryComponents;
import com.xoao.electricage.catenary.CatenaryRegistry;
import com.xoao.electricage.command.ElectricAgeCommand;
import com.xoao.electricage.event.ElectricLocomotiveHandler;
import com.xoao.electricage.frame.FrameSpanPayload;
import com.xoao.electricage.item.SpecialMovePayload;
import com.xoao.electricage.item.WrenchActionPayload;
import com.xoao.electricage.registry.ModBlocks;
import com.xoao.electricage.registry.ModCreativeTabs;
import com.xoao.electricage.registry.ModItems;
import com.xoao.electricage.registry.ModMenus;
import com.xoao.electricage.support.SupportRegistry;
import com.xoao.electricage.track.TrackMarkerManager;
import com.xoao.electricage.track.TrackMarkerSync;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import org.slf4j.Logger;

/**
 * IR_ElectricAge - electric traction layer for Immersive Railroading.
 */
@Mod(IRElectricAge.MODID)
public final class IRElectricAge {
    public static final String MODID = "irelectricage";
    public static final Logger LOGGER = LogUtils.getLogger();

    public IRElectricAge(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC, "irelectricage.toml");

        ModItems.ITEMS.register(modEventBus);
        ModBlocks.BLOCKS.register(modEventBus);
        ModBlocks.BLOCK_ENTITIES.register(modEventBus);
        ModMenus.MENUS.register(modEventBus);
        ModCreativeTabs.TABS.register(modEventBus);

        modEventBus.addListener(TrackMarkerSync::registerPayloads);
        modEventBus.addListener(WrenchActionPayload::register);
        modEventBus.addListener(SpecialMovePayload::register);
        modEventBus.addListener(FrameSpanPayload::register);
        NeoForge.EVENT_BUS.addListener(TrackMarkerSync::onPlayerLogin);
        NeoForge.EVENT_BUS.addListener(TrackMarkerSync::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(TrackMarkerSync::onPlayerRespawn);

        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
        // Server-side catenary catalogue (client reloads its own copy).
        NeoForge.EVENT_BUS.addListener((AddReloadListenerEvent event) -> event.addListener(CatenaryRegistry.INSTANCE));
        NeoForge.EVENT_BUS.addListener((AddReloadListenerEvent event) -> event.addListener(CatenaryComponents.INSTANCE));
        NeoForge.EVENT_BUS.addListener((AddReloadListenerEvent event) -> event.addListener(SupportRegistry.INSTANCE));

        // IR-native world lifecycle and tick hooks (no custom networking involved).
        cam72cam.mod.event.CommonEvents.World.LOAD.subscribe(TrackMarkerManager::onWorldLoad);
        cam72cam.mod.event.CommonEvents.World.SAVE.subscribe(TrackMarkerManager::onWorldSave);
        cam72cam.mod.world.World.onTick(ElectricLocomotiveHandler::onWorldTick);

        LOGGER.info("IR_ElectricAge initialized");
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        ElectricAgeCommand.register(event.getDispatcher());
    }
}
