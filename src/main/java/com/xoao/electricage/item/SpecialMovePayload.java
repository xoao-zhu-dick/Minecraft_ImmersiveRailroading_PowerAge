package com.xoao.electricage.item;

import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.support.SupportPoleBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client-to-server position of one manually moved add-on structure.
 *
 * <p>{@code pos} is the pole that owns the span, {@code span} is the other end
 * of that span, and the offset is relative to the point the structure would
 * sit at if it had never been dragged. Storing it per span keeps unrelated
 * spans of the same pole untouched.</p>
 */
public record SpecialMovePayload(BlockPos pos, BlockPos span, String track, String group, String id,
                                 float x, float y, float z)
        implements CustomPacketPayload {
    private static final double MAX_REACH_SQR = 64.0D * 64.0D;
    private static final float MAX_OFFSET = 4.0F;

    public static final Type<SpecialMovePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(IRElectricAge.MODID, "special_move"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SpecialMovePayload> STREAM_CODEC =
            StreamCodec.of((buffer, payload) -> {
                buffer.writeBlockPos(payload.pos());
                buffer.writeBlockPos(payload.span());
                buffer.writeUtf(payload.track());
                buffer.writeUtf(payload.group());
                buffer.writeUtf(payload.id());
                buffer.writeFloat(payload.x());
                buffer.writeFloat(payload.y());
                buffer.writeFloat(payload.z());
            }, buffer -> new SpecialMovePayload(buffer.readBlockPos(), buffer.readBlockPos(),
                    buffer.readUtf(), buffer.readUtf(), buffer.readUtf(),
                    buffer.readFloat(), buffer.readFloat(), buffer.readFloat()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(TYPE, STREAM_CODEC, SpecialMovePayload::handle);
    }

    public static void send(BlockPos pos, BlockPos span, String track, String group,
                            String id, Vec3 offset) {
        PacketDistributor.sendToServer(new SpecialMovePayload(pos.immutable(), span.immutable(),
                track, group, id, (float) offset.x, (float) offset.y, (float) offset.z));
    }

    private static void handle(SpecialMovePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            if (Vec3.atCenterOf(payload.pos()).distanceToSqr(player.getEyePosition()) > MAX_REACH_SQR) {
                return;
            }
            ServerLevel level = player.serverLevel();
            if (!(level.getBlockEntity(payload.pos()) instanceof SupportPoleBlockEntity pole)) {
                return;
            }
            Vec3 offset = new Vec3(payload.x(), payload.y(), payload.z());
            if (offset.lengthSqr() > (double) MAX_OFFSET * MAX_OFFSET) {
                return;
            }
            pole.setSpecialOffset(payload.span(), payload.track(), payload.group(),
                    payload.id(), offset);
        });
    }
}
