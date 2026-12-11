/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import foundry.veil.api.network.VeilPacketManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * Server side of showing Create Aeronautics (Simulated) rope strands through portals.
 * <p>
 * A rope holder sends its strand to {@code chunkMap.getPlayers} of its own chunk, i.e. only to players in its
 * dimension, and sends it raw. Players viewing the holder through a portal are added here: for a holder on a
 * ship, the players {@link IPShipThroughPortalSync} syncs that ship to; for a holder in the world, players in
 * other dimensions that IP's chunk tracking shows the holder's chunk to. Packets to them are dimension-tagged
 * so the client applies them to the right world (see {@link IPRopePacketLevel}).
 */
public final class IPRopePortalSync {
    private IPRopePortalSync() {
    }

    /** {@code base} plus the players in other dimensions that see the rope holder at {@code pos} through a portal. */
    public static List<ServerPlayer> withPortalViewers(ServerLevel level, BlockPos pos, List<ServerPlayer> base) {
        return IPPortalViewersAPIImpl.withPortalViewers(level, pos, base);
    }

    /** A packet sink to one player for something in {@code level}, dimension-tagged when the player is elsewhere. */
    public static VeilPacketManager.PacketSink sinkFor(ServerPlayer player, ServerLevel level) {
        return packet -> IPShipThroughPortalSync.sendToViewer(player, level.dimension(), packet);
    }

    /** A packet sink to several players for something in {@code level}. */
    public static VeilPacketManager.PacketSink sinkFor(List<ServerPlayer> players, ServerLevel level) {
        return packet -> {
            for (ServerPlayer player : players) {
                IPShipThroughPortalSync.sendToViewer(player, level.dimension(), (Packet<?>) packet);
            }
        };
    }
}
