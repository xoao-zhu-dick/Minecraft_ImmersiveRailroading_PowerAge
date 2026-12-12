package com.xoao.electricage.registry;

import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.menu.CatenaryWrenchMenu;
import com.xoao.electricage.menu.SupportAddonMenu;
import com.xoao.electricage.menu.SupportPoleMenu;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModMenus {
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, IRElectricAge.MODID);

    public static final DeferredHolder<MenuType<?>, MenuType<CatenaryWrenchMenu>> CATENARY_WRENCH =
            MENUS.register("catenary_wrench", () -> IMenuTypeExtension.create(
                    (id, inventory, buffer) -> new CatenaryWrenchMenu(
                            id, inventory, InteractionHand.values()[buffer.readVarInt()], inventory.player)));

    public static final DeferredHolder<MenuType<?>, MenuType<SupportPoleMenu>> SUPPORT_POLE =
            MENUS.register("support_pole", () -> IMenuTypeExtension.create(
                    (id, inventory, buffer) -> new SupportPoleMenu(id, inventory, buffer)));

    public static final DeferredHolder<MenuType<?>, MenuType<SupportAddonMenu>> SUPPORT_ADDON =
            MENUS.register("support_addon", () -> IMenuTypeExtension.create(
                    (id, inventory, buffer) -> new SupportAddonMenu(id, inventory, buffer)));

    private ModMenus() {
    }
}
