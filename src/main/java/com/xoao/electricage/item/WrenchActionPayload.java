package com.xoao.electricage.item;

import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.support.SupportPoleBlockEntity;
import com.xoao.electricage.support.WireLinks;
import com.xoao.electricage.support.WirePort;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client-to-server wrench action.
 *
 * <p>The node under the crosshair is resolved on the client, which is the only
 * side that knows exactly what the player is aiming at; the server then applies
 * the gesture without repeating the geometry test. Before this split the
 * server resolved nodes itself, and whenever its model/registry state differed
 * from the client's a right click on a highlighted node fell through to the
 * menu instead of wiring it.</p>
 *
 * <p>Nothing but a block position and a port index crosses the wire, so the
 * server still owns every mutation.</p>
 */
public record WrenchActionPayload(int action, BlockPos pos, int port, int hand, String track,
                                  String group)
        implements CustomPacketPayload {
    /** Select/connect the wire node at {@link #pos()}. */
    public static final int NODE = 0;
    /** Open the wrench configuration menu. */
    public static final int MENU = 1;
    /** Set an IR control group; {@link #port()} is its value times 100. */
    public static final int CONTROL = 2;

    /** Ignore forged node clicks that point further away than this. */
    private static final double MAX_REACH_SQR = 64.0D * 64.0D;

    public static final Type<WrenchActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(IRElectricAge.MODID, "wrench_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WrenchActionPayload> STREAM_CODEC =
            StreamCodec.of((buffer, payload) -> {
                buffer.writeVarInt(payload.action());
                buffer.writeBlockPos(payload.pos());
                buffer.writeVarInt(payload.port());
                buffer.writeVarInt(payload.hand());
                buffer.writeUtf(payload.track());
                buffer.writeUtf(payload.group());
            }, buffer -> new WrenchActionPayload(buffer.readVarInt(), buffer.readBlockPos(),
                    buffer.readVarInt(), buffer.readVarInt(), buffer.readUtf(), buffer.readUtf()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(TYPE, STREAM_CODEC, WrenchActionPayload::handle);
    }

    /** Sends one action to the server; only meaningful on the client. */
    public static void send(int action, BlockPos pos, int port, InteractionHand hand) {
        send(action, pos, port, hand, "", "");
    }

    /** Same, carrying the soft cross-span track of a frame node click. */
    public static void send(int action, BlockPos pos, int port, InteractionHand hand, String track) {
        send(action, pos, port, hand, track, "");
    }

    /** Same, carrying the exposed model group ({@code pose}, {@code pose1}, ...). */
    public static void send(int action, BlockPos pos, int port, InteractionHand hand,
                            String track, String group) {
        PacketDistributor.sendToServer(
                new WrenchActionPayload(action, pos.immutable(), port, hand.ordinal(),
                        track == null ? "" : track, group == null ? "" : group));
    }

    private static void handle(WrenchActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            InteractionHand hand = payload.hand() == InteractionHand.OFF_HAND.ordinal()
                    ? InteractionHand.OFF_HAND
                    : InteractionHand.MAIN_HAND;
            if (payload.action() == CONTROL) {
                if (Vec3.atCenterOf(payload.pos()).distanceToSqr(player.getEyePosition()) > MAX_REACH_SQR) {
                    return;
                }
                // Door/control dragging is deliberately bare-hand capable.
                if (payload.port() < 0 || payload.port() > 100
                        || payload.group().isBlank() || payload.group().length() > 64) {
                    return;
                }
                if (player.serverLevel().getBlockEntity(payload.pos()) instanceof SupportPoleBlockEntity pole
                        && !pole.switchId().isEmpty()) {
                    pole.setControlPosition(payload.group(), payload.port() / 100.0F);
                }
                return;
            }
            if (!(player.getItemInHand(hand).getItem() instanceof CatenaryWrenchItem)) {
                return;
            }
            if (payload.action() == MENU) {
                CatenaryWrenchItem.openMenu(player, hand);
                return;
            }
            if (payload.action() != NODE) {
                return;
            }
            if (Vec3.atCenterOf(payload.pos()).distanceToSqr(player.getEyePosition()) > MAX_REACH_SQR) {
                return;
            }
            ServerLevel level = player.serverLevel();
            WirePort[] ports = WirePort.values();
            WirePort chosen = payload.port() >= 0 && payload.port() < ports.length
                    ? ports[payload.port()]
                    : WirePort.ARM;
            WireLinks.click(level, player,
                    new WireLinks.Node(payload.pos(), chosen, payload.track(), payload.group()));
        });
    }
}
