package com.xoao.electricage.datagen;

import java.util.concurrent.CompletableFuture;

import com.xoao.electricage.IRElectricAge;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.DataGenerator;
import net.minecraft.data.PackOutput;
import net.minecraft.data.recipes.RecipeOutput;
import net.minecraft.data.recipes.RecipeProvider;
import net.minecraft.data.recipes.ShapedRecipeBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.data.recipes.RecipeCategory;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.data.event.GatherDataEvent;

/**
 * Datagen entry point: recipes plus en_us / zh_cn language files.
 */
@EventBusSubscriber(modid = IRElectricAge.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class ElectricAgeDataGen {
    private ElectricAgeDataGen() {
    }

    @SubscribeEvent
    public static void gatherData(GatherDataEvent event) {
        DataGenerator generator = event.getGenerator();
        PackOutput output = generator.getPackOutput();

        generator.addProvider(event.includeServer(), new Recipes(output, event.getLookupProvider()));
        generator.addProvider(event.includeClient(), new EnglishLanguage(output));
        generator.addProvider(event.includeClient(), new ChineseLanguage(output));
    }

    private static final class Recipes extends RecipeProvider {
        private Recipes(PackOutput output, CompletableFuture<HolderLookup.Provider> registries) {
            super(output, registries);
        }

        @Override
        protected void buildRecipes(RecipeOutput output) {
            Item plate = irItem("item_plate", Items.IRON_INGOT);
            Item castRail = irItem("item_cast_rail", Items.RAIL);

            ShapedRecipeBuilder.shaped(RecipeCategory.TRANSPORTATION, castRail)
                    .pattern("P")
                    .pattern("C")
                    .pattern("P")
                    .define('P', plate)
                    .define('C', Items.COPPER_INGOT)
                    .unlockedBy("has_plate", has(plate))
                    .save(output, ResourceLocation.fromNamespaceAndPath(IRElectricAge.MODID, "cast_rail_from_plates"));

            Item largeWrench = irItem("item_large_wrench", Items.IRON_INGOT);
            ShapedRecipeBuilder.shaped(RecipeCategory.TRANSPORTATION,
                            com.xoao.electricage.registry.ModItems.CATENARY_WRENCH.get())
                    .pattern(" P ")
                    .pattern(" W ")
                    .pattern(" P ")
                    .define('P', plate)
                    .define('W', largeWrench)
                    .unlockedBy("has_plate", has(plate))
                    .save(output, ResourceLocation.fromNamespaceAndPath(IRElectricAge.MODID, "catenary_wrench"));

            ShapedRecipeBuilder.shaped(RecipeCategory.TRANSPORTATION,
                            com.xoao.electricage.registry.ModItems.CATENARY_POLE.get())
                    .pattern("P")
                    .pattern("I")
                    .pattern("P")
                    .define('P', plate)
                    .define('I', Items.IRON_INGOT)
                    .unlockedBy("has_plate", has(plate))
                    .save(output, ResourceLocation.fromNamespaceAndPath(IRElectricAge.MODID, "catenary_pole"));

            ShapedRecipeBuilder.shaped(RecipeCategory.TRANSPORTATION,
                            com.xoao.electricage.registry.ModItems.SUPPORT_POLE.get())
                    .pattern("I I")
                    .pattern("III")
                    .pattern(" I ")
                    .define('I', Items.IRON_INGOT)
                    .unlockedBy("has_iron", has(Items.IRON_INGOT))
                    .save(output, ResourceLocation.fromNamespaceAndPath(IRElectricAge.MODID, "support_pole"));
        }

        private static Item irItem(String path, Item fallback) {
            Item item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("immersiverailroading", path));
            return item == Items.AIR ? fallback : item;
        }
    }

    private static final class EnglishLanguage extends net.neoforged.neoforge.common.data.LanguageProvider {
        private EnglishLanguage(PackOutput output) {
            super(output, IRElectricAge.MODID, "en_us");
        }

        @Override
        protected void addTranslations() {
            add("item.irelectricage.catenary_wrench", "Wiring Tool");
            add("item.irelectricage.catenary_pole", "Catenary Pole Tool");
            add("item.irelectricage.high_voltage_switch", "High-Voltage Switch");
            add("item.irelectricage.registration_arm_tool", "Registration Arm Tool");
            add("item.irelectricage.feeder_tool", "Feeder Bracket Tool");
            add("item.irelectricage.anchor_tool", "Anchor Wheel Tool");
            add("item.irelectricage.grip_tool", "Jumper Clamp Tool");
            add("block.irelectricage.support_pole", "Catenary Support Pole");
            add("block.irelectricage.frame_pole", "Soft Cross-span Column");
            add("item.irelectricage.catenary_frame_tool", "Frame Tool");
            add("gui.irelectricage.frame.success", "Cross-span placed.");
            add("gui.irelectricage.frame.marked", "Left column marked. Right click to place the right column.");
            add("gui.irelectricage.frame.fail.occupied", "The target position is occupied.");
            add("gui.irelectricage.frame.fail.span", "The span must be between 2 and 64 blocks.");
            add("gui.irelectricage.frame.fail.pending", "The marked left-column position is now occupied.");
            add("gui.irelectricage.frame.table.title", "Cross-span Data");
            add("gui.irelectricage.frame.table.column", "Column type");
            add("gui.irelectricage.frame.table.length", "Measured span length");
            add("gui.irelectricage.frame.table.upper", "Upper fixed rope height");
            add("gui.irelectricage.frame.table.lower", "Lower fixed rope height");
            add("gui.irelectricage.frame.table.shortest", "Shortest dropper (m)");
            add("gui.irelectricage.frame.table.more", "Double messenger above");
            add("gui.irelectricage.frame.table.messenger", "Messenger: %s");
            add("gui.irelectricage.frame.table.double", "double");
            add("gui.irelectricage.frame.table.single", "single");
            add("gui.irelectricage.frame.table.typep", "typeP count: %s (reserved)");
            add("gui.irelectricage.frame.table.reserved", "Track table not connected yet");
            add("gui.irelectricage.frame.table.hint", "Changes are saved when the screen closes");
            add("itemGroup.irelectricage.electric", "Immersive Railroading | Electric");

            add("gui.irelectricage.catenary_wrench.title", "Wiring Tool");
            add("gui.irelectricage.addon.arm", "Registration Arm");
            add("gui.irelectricage.addon.feeder", "Feeder Bracket");
            add("gui.irelectricage.addon.anchor", "Anchor Wheel");
            add("gui.irelectricage.addon.none", "None");
            add("gui.irelectricage.addon.pick", "Choose a model");
            add("gui.irelectricage.addon.switch", "High-Voltage Switch");
            add("gui.irelectricage.addon.grip", "Jumper Clamp");
            add("gui.irelectricage.grid.direction_forward", "Direction: forward");
            add("gui.irelectricage.grid.direction_reverse", "Direction: reverse");
            add("gui.irelectricage.addon.remote_only_anchor", "Line-end columns only accept an anchor wheel.");
            add("gui.irelectricage.catenary_wrench.applied", "Wire style: %s");
            add("gui.irelectricage.track_type", "Track type");
            add("gui.irelectricage.catenary", "Catenary");
            add("gui.irelectricage.height", "Height");
            add("gui.irelectricage.track_type.button", "Track type: %s");
            add("gui.irelectricage.catenary.button", "Catenary: %s");
            add("gui.irelectricage.no_catenary", "No catenary available");
            add("track_type.irelectricage.original", "None");
            add("track_type.irelectricage.brunel", "Brunel");
            add("track_type.irelectricage.standard", "Standard");
            add("track_type.irelectricage.narrow", "Narrow");
            add("track_type.irelectricage.minecraft", "Minecraft");
            add("track_type.irelectricage.model", "Model");

            add("gui.irelectricage.support.title", "Catenary Support Pole");
            add("gui.irelectricage.switch.title", "High-Voltage Switch");
            add("gui.irelectricage.switch.switch_type", "Switch type");
            add("gui.irelectricage.switch.success", "High-voltage switch placed.");
            add("gui.irelectricage.switch.saved", "Selection saved. Right click to place.");
            add("gui.irelectricage.switch.fail.no_selection", "Select a column and a switch.");
            add("gui.irelectricage.support.pole_type", "Pole type");
            add("gui.irelectricage.support.rod_type", "Registration arm");
            add("gui.irelectricage.support.circuit_type", "Power circuit");
            add("gui.irelectricage.support.anchor_type", "Anchor compensation");
            add("gui.irelectricage.support.mirror_on", "Side: right");
            add("gui.irelectricage.support.mirror_off", "Side: left");
            add("gui.irelectricage.support.section", "Section mode");
            add("gui.irelectricage.support.node_label", "Wire node (manual)");
            add("gui.irelectricage.support.node", "Node %s/%s (%s, %s, %s)");
            add("gui.irelectricage.support.no_nodes", "No wire node nearby");
            add("gui.irelectricage.support.side_single", "Registration arms: single side");
            add("gui.irelectricage.support.side_double", "Registration arms: both sides");
            add("gui.irelectricage.support.side_missing",
                    "No second track on the other side; placed single sided.");
            add("gui.irelectricage.support.confirm", "Place");
            add("gui.irelectricage.support.cancel", "Cancel");
            add("gui.irelectricage.support.back", "Back");
            add("gui.irelectricage.support.preview", "Preview");
            add("gui.irelectricage.support.remote_far", "That rail is more than 50 blocks away.");
            add("gui.irelectricage.support.remote_pick",
                    "Direction chosen. Right click a block within 50 blocks to place the line-end column.");
            add("gui.irelectricage.support.remote_success",
                    "Line-end column placed; only an anchor wheel may be fitted.");
            add("gui.irelectricage.support.hint", "Save, then right click to place");
            add("gui.irelectricage.support.saved", "Selection saved. Right click to place.");
            add("gui.irelectricage.support.empty", "No types available");
            add("gui.irelectricage.support.success", "Support pole placed.");
            add("gui.irelectricage.support.fail.no_selection", "Select a column type.");
            add("gui.irelectricage.support.fail.no_track", "No Immersive Railroading track nearby.");
            add("gui.irelectricage.support.fail.no_node", "No catenary node found.");
            add("gui.irelectricage.support.fail.node_too_far", "The selected catenary node is too far.");
            add("gui.irelectricage.support.fail.node_bound", "That catenary node is already bound.");
            add("gui.irelectricage.support.fail.occupied", "Blocked by a track, pole or existing block.");

            add("irelectricage.configuration.enable_electric_system", "Enable Electric System");
            add("irelectricage.configuration.cc_max_capacity", "CC Supercapacitor Capacity");
            add("irelectricage.configuration.cc_base_charge_per_tick", "CC Base Charge Per Tick");
            add("irelectricage.configuration.global_power_draw_multiplier", "Global Power Draw Multiplier");
            add("irelectricage.configuration.global_charge_multiplier", "Global Charge Multiplier");
            add("irelectricage.configuration.catenary_render_masts", "Render Catenary Masts");
            add("irelectricage.configuration.catenary_wire_extension", "Catenary Wire End Extension");

            add("commands.irelectricage.no_track", "No Immersive Railroading track was found at your position.");
            add("commands.irelectricage.electrified", "Marked track segment at %s %s %s as electrified.");
            add("commands.irelectricage.unelectrified", "Removed the electrified marker from track segment at %s %s %s.");
            add("commands.irelectricage.status.electrified", "The track segment at %s %s %s is electrified.");
            add("commands.irelectricage.status.unelectrified", "The track segment at %s %s %s is not electrified.");
        }
    }

    private static final class ChineseLanguage extends net.neoforged.neoforge.common.data.LanguageProvider {
        private ChineseLanguage(PackOutput output) {
            super(output, IRElectricAge.MODID, "zh_cn");
        }

        @Override
        protected void addTranslations() {
            add("item.irelectricage.catenary_wrench", "架线工具");
            add("item.irelectricage.catenary_pole", "接触网支柱工具");
            add("item.irelectricage.high_voltage_switch", "高压开关");
            add("item.irelectricage.registration_arm_tool", "架线杆工具");
            add("item.irelectricage.feeder_tool", "馈线架工具");
            add("item.irelectricage.anchor_tool", "堕轮工具");
            add("item.irelectricage.grip_tool", "跳线工具");
            add("block.irelectricage.support_pole", "接触网支柱");
            add("block.irelectricage.frame_pole", "软横跨柱");
            add("item.irelectricage.catenary_frame_tool", "软横跨工具");
            add("gui.irelectricage.frame.success", "软横跨已放置。");
            add("gui.irelectricage.frame.marked", "已标记左柱，右键选择右柱位置。");
            add("gui.irelectricage.frame.fail.occupied", "目标位置被占用。");
            add("gui.irelectricage.frame.fail.span", "跨距需在 2~64 格之间。");
            add("gui.irelectricage.frame.fail.pending", "左柱位置已被占用，请重新标记。");
            add("gui.irelectricage.frame.table.title", "软横跨数据");
            add("gui.irelectricage.frame.table.column", "杆型");
            add("gui.irelectricage.frame.table.length", "测量跨度总长度");
            add("gui.irelectricage.frame.table.upper", "上部固定绳高度");
            add("gui.irelectricage.frame.table.lower", "下部固定绳高度");
            add("gui.irelectricage.frame.table.shortest", "最短直吊弦（米）");
            add("gui.irelectricage.frame.table.more", "最少几支为双横承力索");
            add("gui.irelectricage.frame.table.messenger", "承力索：%s");
            add("gui.irelectricage.frame.table.double", "双横承力索");
            add("gui.irelectricage.frame.table.single", "单横承力索");
            add("gui.irelectricage.frame.table.typep", "typeP 数量：%s（预留）");
            add("gui.irelectricage.frame.table.reserved", "股道表待接入");
            add("gui.irelectricage.frame.table.hint", "关闭界面自动保存");
            add("itemGroup.irelectricage.electric", "沉浸铁路 | 电力");

            add("gui.irelectricage.catenary_wrench.title", "架线工具");
            add("gui.irelectricage.addon.arm", "架线杆");
            add("gui.irelectricage.addon.feeder", "馈线架");
            add("gui.irelectricage.addon.anchor", "堕轮");
            add("gui.irelectricage.addon.none", "无");
            add("gui.irelectricage.addon.pick", "选择模型");
            add("gui.irelectricage.addon.switch", "高压开关");
            add("gui.irelectricage.addon.grip", "跳线网格");
            add("gui.irelectricage.grid.direction_forward", "方向：正向");
            add("gui.irelectricage.grid.direction_reverse", "方向：反向");
            add("gui.irelectricage.addon.remote_only_anchor", "端头支柱只能安装堕轮。");
            add("gui.irelectricage.catenary_wrench.applied", "线网类型：%s");
            add("gui.irelectricage.track_type", "轨道类型");
            add("gui.irelectricage.catenary", "线网类型");
            add("gui.irelectricage.height", "高度");
            add("gui.irelectricage.track_type.button", "轨道类型：%s");
            add("gui.irelectricage.catenary.button", "线网类型：%s");
            add("gui.irelectricage.no_catenary", "无可用线网");
            add("track_type.irelectricage.original", "无");
            add("track_type.irelectricage.brunel", "布鲁内尔轨");
            add("track_type.irelectricage.standard", "标准轨");
            add("track_type.irelectricage.narrow", "窄轨");
            add("track_type.irelectricage.minecraft", "Minecraft轨");
            add("track_type.irelectricage.model", "模型轨");

            add("gui.irelectricage.support.title", "接触网支柱");
            add("gui.irelectricage.switch.title", "高压开关");
            add("gui.irelectricage.switch.switch_type", "开关类型");
            add("gui.irelectricage.switch.success", "高压开关已放置。");
            add("gui.irelectricage.switch.saved", "配置已保存。右键放置。");
            add("gui.irelectricage.switch.fail.no_selection", "请选择支柱类型和开关类型。");
            add("gui.irelectricage.support.pole_type", "支柱类型");
            add("gui.irelectricage.support.rod_type", "定位杆类型");
            add("gui.irelectricage.support.circuit_type", "供电回路");
            add("gui.irelectricage.support.anchor_type", "下锚补偿");
            add("gui.irelectricage.support.mirror_on", "左右：右");
            add("gui.irelectricage.support.mirror_off", "左右：左");
            add("gui.irelectricage.support.section", "特殊区段");
            add("gui.irelectricage.support.node_label", "接触网节点（手动选择）");
            add("gui.irelectricage.support.node", "节点 %s/%s（%s, %s, %s）");
            add("gui.irelectricage.support.no_nodes", "附近无接触网节点");
            add("gui.irelectricage.support.side_single", "架线杆数量：单侧");
            add("gui.irelectricage.support.side_double", "架线杆数量：双侧");
            add("gui.irelectricage.support.side_missing", "另一侧没有找到第二条轨道，已按单侧放置。");
            add("gui.irelectricage.support.confirm", "放置");
            add("gui.irelectricage.support.cancel", "取消");
            add("gui.irelectricage.support.back", "返回");
            add("gui.irelectricage.support.preview", "预览");
            add("gui.irelectricage.support.remote_far", "距离所选轨道超过 50 格。");
            add("gui.irelectricage.support.remote_pick",
                    "已选定朝向，右击 50 格内的方块放置端头支柱。");
            add("gui.irelectricage.support.remote_success", "端头支柱已放置，仅可安装堕轮。");
            add("gui.irelectricage.support.hint", "保存后右键放置");
            add("gui.irelectricage.support.saved", "配置已保存。右键放置。");
            add("gui.irelectricage.support.empty", "无可用类型");
            add("gui.irelectricage.support.success", "支柱已放置。");
            add("gui.irelectricage.support.fail.no_selection", "请选择支柱类型。");
            add("gui.irelectricage.support.fail.no_track", "附近没有沉浸铁路轨道。");
            add("gui.irelectricage.support.fail.no_node", "找不到接触网节点。");
            add("gui.irelectricage.support.fail.node_too_far", "所选接触网节点距离过远。");
            add("gui.irelectricage.support.fail.node_bound", "该接触网节点已被其他支柱绑定。");
            add("gui.irelectricage.support.fail.occupied", "位置与轨道、支柱或方块重叠。");

            add("irelectricage.configuration.enable_electric_system", "启用电力系统");
            add("irelectricage.configuration.cc_max_capacity", "CC 超级电容最大电量");
            add("irelectricage.configuration.cc_base_charge_per_tick", "CC 每 tick 基础充电量");
            add("irelectricage.configuration.global_power_draw_multiplier", "全局耗电倍率");
            add("irelectricage.configuration.global_charge_multiplier", "全局充电倍率");
            add("irelectricage.configuration.catenary_render_masts", "渲染接触网架线柱");
            add("irelectricage.configuration.catenary_wire_extension", "接触网导线端点延长");

            add("commands.irelectricage.no_track", "当前位置附近未找到沉浸铁路轨道。");
            add("commands.irelectricage.electrified", "已将 %s %s %s 处的轨道段标记为供电。");
            add("commands.irelectricage.unelectrified", "已移除 %s %s %s 处轨道段的供电标记。");
            add("commands.irelectricage.status.electrified", "%s %s %s 处的轨道段已供电。");
            add("commands.irelectricage.status.unelectrified", "%s %s %s 处的轨道段未供电。");
        }
    }
}
