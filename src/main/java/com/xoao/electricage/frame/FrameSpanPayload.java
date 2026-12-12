package com.xoao.electricage.frame;

import java.util.ArrayList;
import java.util.List;

import com.xoao.electricage.IRElectricAge;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Writes the span table values back to both columns.
 *
 * <p>The screen edits values that both ends of the span share plus the
 * auto-recognised track columns, so the server resolves the mate itself and
 * applies the same values to it.</p>
 */
public record FrameSpanPayload(BlockPos pos, float upper, float lower, float shortest,
                               int more, int typeP, List<FrameTrackData> tracks,
                               String leftType, String rightType)
        implements CustomPacketPayload {
    /** Upper bound against a malformed client packet. */
    private static final int MAX_TRACKS = 64;

    public static final Type<FrameSpanPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(IRElectricAge.MODID, "frame_span"));

    public static final StreamCodec<RegistryFriendlyByteBuf, FrameSpanPayload> STREAM_CODEC =
            StreamCodec.of((buffer, payload) -> {
                buffer.writeBlockPos(payload.pos());
                buffer.writeFloat(payload.upper());
                buffer.writeFloat(payload.lower());
                buffer.writeFloat(payload.shortest());
                buffer.writeVarInt(payload.more());
                buffer.writeVarInt(payload.typeP());
                buffer.writeVarInt(payload.tracks().size());
                for (FrameTrackData track : payload.tracks()) {
                    track.write(buffer);
                }
                buffer.writeUtf(payload.leftType() == null ? "" : payload.leftType(), 64);
                buffer.writeUtf(payload.rightType() == null ? "" : payload.rightType(), 64);
            }, buffer -> {
                BlockPos pos = buffer.readBlockPos();
                float upper = buffer.readFloat();
                float lower = buffer.readFloat();
                float shortest = buffer.readFloat();
                int more = buffer.readVarInt();
                int typeP = buffer.readVarInt();
                int count = Math.min(buffer.readVarInt(), MAX_TRACKS);
                List<FrameTrackData> tracks = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    tracks.add(FrameTrackData.read(buffer));
                }
                String leftType = buffer.readUtf(64);
                String rightType = buffer.readUtf(64);
                return new FrameSpanPayload(pos, upper, lower, shortest, more, typeP, tracks,
                        leftType, rightType);
            });

    public FrameSpanPayload {
        tracks = tracks == null ? List.of() : List.copyOf(tracks);
        leftType = leftType == null ? "" : leftType;
        rightType = rightType == null ? "" : rightType;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(TYPE, STREAM_CODEC, FrameSpanPayload::handle);
    }

    private static void handle(FrameSpanPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            var level = player.serverLevel();
            if (!(level.getBlockEntity(payload.pos()) instanceof FramePoleBlockEntity column)) {
                return;
            }
            column.configureSpan(payload.upper(), payload.lower(), payload.shortest(),
                    payload.more(), payload.typeP(), payload.tracks(),
                    payload.leftType(), payload.rightType());
            BlockPos matePos = column.mate();
            if (matePos != null && level.getBlockEntity(matePos) instanceof FramePoleBlockEntity mate) {
                mate.configureSpan(payload.upper(), payload.lower(), payload.shortest(),
                        payload.more(), payload.typeP(), payload.tracks(),
                        payload.leftType(), payload.rightType());
            }
        });
    }
}
