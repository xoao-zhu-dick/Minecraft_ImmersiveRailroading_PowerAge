package com.xoao.electricage.registry;

import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.item.CatenaryFrameItem;
import com.xoao.electricage.item.CatenaryPoleItem;
import com.xoao.electricage.item.CatenaryWrenchItem;
import com.xoao.electricage.item.GripItem;
import com.xoao.electricage.item.SupportAddonItem;
import com.xoao.electricage.support.SupportCategory;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(IRElectricAge.MODID);

    public static final DeferredItem<CatenaryWrenchItem> CATENARY_WRENCH = ITEMS.registerItem(
            "catenary_wrench",
            CatenaryWrenchItem::new,
            new Item.Properties().stacksTo(1));

    public static final DeferredItem<CatenaryPoleItem> CATENARY_POLE = ITEMS.registerItem(
            "catenary_pole",
            CatenaryPoleItem::new,
            new Item.Properties().stacksTo(1));

    public static final DeferredItem<SupportAddonItem> HIGH_VOLTAGE_SWITCH = ITEMS.registerItem(
            "high_voltage_switch",
            properties -> new SupportAddonItem(properties, SupportCategory.SWITCH),
            new Item.Properties().stacksTo(1));

    public static final DeferredItem<SupportAddonItem> REGISTRATION_ARM_TOOL = ITEMS.registerItem(
            "registration_arm_tool",
            properties -> new SupportAddonItem(properties, SupportCategory.ROD),
            new Item.Properties().stacksTo(1));

    public static final DeferredItem<SupportAddonItem> FEEDER_TOOL = ITEMS.registerItem(
            "feeder_tool",
            properties -> new SupportAddonItem(properties, SupportCategory.CIRCUIT),
            new Item.Properties().stacksTo(1));

    public static final DeferredItem<SupportAddonItem> ANCHOR_TOOL = ITEMS.registerItem(
            "anchor_tool",
            properties -> new SupportAddonItem(properties, SupportCategory.ANCHOR),
            new Item.Properties().stacksTo(1));

    public static final DeferredItem<GripItem> GRIP_TOOL = ITEMS.registerItem(
            "grip_tool",
            properties -> new GripItem(properties, SupportCategory.GRID),
            new Item.Properties().stacksTo(1));

    public static final DeferredItem<BlockItem> SUPPORT_POLE = ITEMS.registerSimpleBlockItem(
            "support_pole", ModBlocks.SUPPORT_POLE);

    public static final DeferredItem<CatenaryFrameItem> CATENARY_FRAME = ITEMS.registerItem(
            "catenary_frame_tool",
            CatenaryFrameItem::new,
            new Item.Properties().stacksTo(1));

    private ModItems() {
    }
}
