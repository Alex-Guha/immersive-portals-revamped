/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTracking;
import qouteall.imm_ptl.core.network.PacketRedirection;

import java.util.ArrayList;
import java.util.List;

/**
 * Behind {@code iprevamped.api.IPPortalViewersAPI}, and what our own compat uses for packets about a block seen through
 * a portal (rope strands, shield impacts). No promise: the API is the promise.
 */
public final class IPPortalViewersAPIImpl {
    private static final boolean SABLE = ModList.get().isLoaded("sable");

    private IPPortalViewersAPIImpl() {
    }

    /** The players tracking {@code pos}'s chunk, plus those who see it through a portal from another dimension. */
    public static List<ServerPlayer> playersSeeing(final ServerLevel level, final BlockPos pos) {
        final List<ServerPlayer> trackers = level.getChunkSource().chunkMap.getPlayers(new ChunkPos(pos), false);
        return withPortalViewers(level, pos, trackers);
    }

    /**
     * {@code base} plus the players in other dimensions who see {@code pos} through a portal: for a block on a ship, the
     * players the ship is synced to through a portal or near its far half; for a block in the world, those IP's chunk
     * tracking shows its chunk to.
     */
    public static List<ServerPlayer> withPortalViewers(final ServerLevel level, final BlockPos pos, final List<ServerPlayer> base) {
        final List<ServerPlayer> viewers;
        if (IPSableCompatHelper.isPlotSpacePosition(pos.getX(), pos.getZ())) {
            if (!SABLE) {
                return base;
            }
            viewers = IPShipThroughPortalSync.getPortalViewersOfShipAt(level, pos);
        } else {
            viewers = ImmPtlChunkTracking.getPlayersViewingChunk(level.dimension(), pos.getX() >> 4, pos.getZ() >> 4).toList();
        }
        List<ServerPlayer> result = null;
        for (final ServerPlayer viewer : viewers) {
            if (viewer.level() != level && !base.contains(viewer)) {
                if (result == null) {
                    result = new ArrayList<>(base);
                }
                result.add(viewer);
            }
        }
        return result == null ? base : result;
    }

    public static void send(final ServerLevel level, final BlockPos pos, final CustomPacketPayload payload) {
        final Packet<?> packet = new ClientboundCustomPayloadPacket(payload);
        for (final ServerPlayer player : playersSeeing(level, pos)) {
            sendToViewer(player, level.dimension(), packet);
        }
    }

    public static void sendTo(final ServerPlayer player, final ServerLevel level, final CustomPacketPayload payload) {
        sendToViewer(player, level.dimension(), new ClientboundCustomPayloadPacket(payload));
    }

    /**
     * Sends {@code packet} about something in {@code dimension}: as is to a player there, dimension-tagged to one
     * elsewhere, always (also for a {@code sable_} namespace, which IP otherwise sends untagged).
     */
    @SuppressWarnings("unchecked")
    private static void sendToViewer(final ServerPlayer player, final ResourceKey<Level> dimension, final Packet<?> packet) {
        if (player.level().dimension().equals(dimension)) {
            player.connection.send(packet);
            return;
        }
        if (!SABLE) {
            // IPSablePortalSync names Veil's classes, which are not there without Sable (nor its namespace to force)
            PacketRedirection.sendRedirectedMessage(player, dimension, (Packet<ClientGamePacketListener>) packet);
            return;
        }
        IPSablePortalSync.beginForceRedirect();
        try {
            PacketRedirection.sendRedirectedMessage(player, dimension, (Packet<ClientGamePacketListener>) packet);
        } finally {
            IPSablePortalSync.endForceRedirect();
        }
    }
}
