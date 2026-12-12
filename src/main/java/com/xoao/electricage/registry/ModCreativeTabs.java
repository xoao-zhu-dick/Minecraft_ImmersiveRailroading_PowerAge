package com.xoao.electricage.registry;

import com.xoao.electricage.IRElectricAge;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, IRElectricAge.MODID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> ELECTRIC = TABS.register(
            "electric",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.irelectricage.electric"))
                    .icon(() -> new ItemStack(ModItems.CATENARY_WRENCH.get()))
                    .displayItems((parameters, output) -> {
                        output.accept(ModItems.CATENARY_WRENCH.get());
                        output.accept(ModItems.CATENARY_POLE.get());
                        output.accept(ModItems.HIGH_VOLTAGE_SWITCH.get());
                        output.accept(ModItems.REGISTRATION_ARM_TOOL.get());
                        output.accept(ModItems.FEEDER_TOOL.get());
                        output.accept(ModItems.ANCHOR_TOOL.get());
                        output.accept(ModItems.GRIP_TOOL.get());
                        output.accept(ModItems.CATENARY_FRAME.get());
                    })
                    .build());

    private ModCreativeTabs() {
    }
}
