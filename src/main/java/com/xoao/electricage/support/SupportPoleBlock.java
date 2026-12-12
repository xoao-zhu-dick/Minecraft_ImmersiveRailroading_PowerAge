package com.xoao.electricage.support;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Manually placed catenary support pole.
 *
 * <p>Deliberately a real block with a block entity so Immersive Railroading
 * rolling stock can never destroy it while passing.</p>
 */
public class SupportPoleBlock extends BaseEntityBlock {
    public static final MapCodec<SupportPoleBlock> CODEC = simpleCodec(SupportPoleBlock::new);

    public SupportPoleBlock(Properties properties) {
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
        return new SupportPoleBlockEntity(pos, state);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())
                && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof SupportPoleBlockEntity pole) {
            SupportPoleSavedData saved = SupportPoleSavedData.get(serverLevel);
            saved.unbind(pole.node());
            if (pole.hasSecondSide()) {
                saved.unbind(pole.node(1));
            }
            pole.detachLinks();
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
