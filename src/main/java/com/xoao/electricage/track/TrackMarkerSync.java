package com.xoao.electricage.track;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.xoao.electricage.IRElectricAge;
import com.xoao.electricage.client.ClientTrackMarkerCache;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Server-to-client synchronisation of the authoritative track markers.
 *
 * <p>The saved data on the server is the single source of truth. The client
 * cache is filled with a full snapshot whenever a player joins, changes
 * dimension or respawns, and with one-entry updates whenever the wrench (or a
 * command) changes a marker.</p>
 */
public final class TrackMarkerSync {
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(IRElectricAge.MODID, "track_markers");

    private TrackMarkerSync() {
    }

    /** One marker entry; {@link TrackType#ORIGINAL} means "remove this marker". */
    public record Entry(BlockPos pos, TrackType trackType, String catenaryId, float height) {
        private void write(RegistryFriendlyByteBuf buffer) {
            buffer.writeBlockPos(this.pos);
            buffer.writeUtf(this.trackType.name());
            buffer.writeUtf(this.catenaryId);
            buffer.writeFloat(this.height);
        }

        private static Entry read(RegistryFriendlyByteBuf buffer) {
            BlockPos pos = buffer.readBlockPos();
            TrackType type = TrackType.byName(buffer.readUtf(), TrackType.ORIGINAL);
            return new Entry(pos.immutable(), type, buffer.readUtf(), buffer.readFloat());
        }
    }

    /**
     * {@code replace == true} clears the client cache before applying the
     * entries; a single-entry packet with {@code replace == false} is an
     * incremental update.
     */
    public record Payload(boolean replace, List<Entry> entries) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ID);
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC =
                StreamCodec.of((buffer, payload) -> payload.write(buffer), Payload::read);

        private void write(RegistryFriendlyByteBuf buffer) {
            buffer.writeBoolean(this.replace);
            buffer.writeVarInt(this.entries.size());
            for (Entry entry : this.entries) {
                entry.write(buffer);
            }
        }

        private static Payload read(RegistryFriendlyByteBuf buffer) {
            boolean replace = buffer.readBoolean();
            int count = buffer.readVarInt();
            List<Entry> entries = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                entries.add(Entry.read(buffer));
            }
            return new Payload(replace, List.copyOf(entries));
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Payload.TYPE, Payload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientTrackMarkerCache.accept(payload)));
    }

    /** Sends every marker of the player's current dimension as a full snapshot. */
    public static void sendFull(ServerPlayer player) {
        sendFull(player, player.serverLevel());
    }

    private static void sendFull(ServerPlayer player, ServerLevel level) {
        if (level == null) {
            return;
        }
        Map<BlockPos, TrackMarker> markers = TrackMarkerManager.snapshot(level);
        List<Entry> entries = new ArrayList<>(markers.size());
        for (Map.Entry<BlockPos, TrackMarker> marker : markers.entrySet()) {
            TrackMarker data = marker.getValue();
            entries.add(new Entry(marker.getKey(), data.trackType(), data.catenaryId(), data.height()));
        }
        PacketDistributor.sendToPlayer(player, new Payload(true, List.copyOf(entries)));
    }

    /** Broadcasts one changed marker (or its removal when {@code marker} is null). */
    public static void broadcast(ServerLevel level, BlockPos pos, TrackMarker marker) {
        Entry entry = marker == null
                ? new Entry(pos.immutable(), TrackType.ORIGINAL, "", 0.0F)
                : new Entry(pos.immutable(), marker.trackType(), marker.catenaryId(), marker.height());
        PacketDistributor.sendToPlayersInDimension(level, new Payload(false, List.of(entry)));
    }

    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        Player player = event.getEntity();
        if (player instanceof ServerPlayer serverPlayer) {
            sendFull(serverPlayer);
        }
    }

    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        Player player = event.getEntity();
        if (player instanceof ServerPlayer serverPlayer) {
            sendFull(serverPlayer, serverPlayer.server.getLevel(event.getTo()));
        }
    }

    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        Player player = event.getEntity();
        if (player instanceof ServerPlayer serverPlayer) {
            sendFull(serverPlayer);
        }
    }
}
