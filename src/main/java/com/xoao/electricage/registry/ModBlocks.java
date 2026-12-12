package com.xoao.electricage.registry;

import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.frame.FramePoleBlock;
import com.xoao.electricage.frame.FramePoleBlockEntity;
import com.xoao.electricage.support.SupportPoleBlock;
import com.xoao.electricage.support.SupportPoleBlockEntity;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(IRElectricAge.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, IRElectricAge.MODID);

    public static final DeferredBlock<SupportPoleBlock> SUPPORT_POLE = BLOCKS.registerBlock(
            "support_pole",
            SupportPoleBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion());

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SupportPoleBlockEntity>> SUPPORT_POLE_ENTITY =
            BLOCK_ENTITIES.register("support_pole",
                    () -> BlockEntityType.Builder.of(SupportPoleBlockEntity::new, SUPPORT_POLE.get()).build(null));

    public static final DeferredBlock<FramePoleBlock> FRAME_POLE = BLOCKS.registerBlock(
            "frame_pole",
            FramePoleBlock::new,
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.0F)
                    .sound(SoundType.METAL)
                    .noOcclusion());

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FramePoleBlockEntity>> FRAME_POLE_ENTITY =
            BLOCK_ENTITIES.register("frame_pole",
                    () -> BlockEntityType.Builder.of(FramePoleBlockEntity::new, FRAME_POLE.get()).build(null));

    private ModBlocks() {
    }
}
