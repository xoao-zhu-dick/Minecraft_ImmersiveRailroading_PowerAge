package com.xoao.electricage.frame;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Soft cross-span column. Placed by the frame tool; the whole assembly is drawn
 * from a render-stage event, so the block itself renders nothing.
 */
public class FramePoleBlock extends BaseEntityBlock {
    public static final MapCodec<FramePoleBlock> CODEC = simpleCodec(FramePoleBlock::new);

    public FramePoleBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FramePoleBlockEntity(pos, state);
    }
}
