/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import qouteall.imm_ptl.core.compat.sable_integration.IPPortalViewersAPIImpl;

import java.util.List;

/**
 * Sending a mod's own packets about a block to every player who sees it, also through a portal. Server only. Works with
 * or without Sable, for blocks on ships and in the world alike.
 * <p>
 * {@code PacketDistributor.sendToPlayersTrackingChunk} misses players who see a block through a portal from another
 * dimension: they don't track its chunk. Vanilla block entity updates and block changes reach them already; a payload
 * of your own needs {@link #send}. Players in other dimensions get it tagged with the block's dimension, so:
 * <ul>
 * <li>In the client handler, look the block up in {@code Minecraft.getInstance().level} (also inside
 * {@code context.enqueueWork}), never in {@code context.player().level()}: while a tagged packet is handled the former is
 * the block's world, and the player stays in their own. Ship plot coordinates repeat across dimensions, so the player's
 * level can hold another ship's block at the same position.</li>
 * <li>Who sees a ship through a portal is updated every 10 ticks, so a player who has just started seeing it can miss a
 * one-off packet. Keep lasting state in block entity data.</li>
 * </ul>
 */
public final class IPPortalViewersAPI {
    private IPPortalViewersAPI() {
    }

    /**
     * @return the players tracking {@code pos}'s chunk, plus those who see {@code pos} through a portal or near a
     * straddling ship's far half, from other dimensions. {@code pos} is in {@code level}: plot coordinates for a block on
     * a ship
     */
    public static List<ServerPlayer> playersSeeing(final ServerLevel level, final BlockPos pos) {
        return IPPortalViewersAPIImpl.playersSeeing(level, pos);
    }

    /** Sends {@code payload} to {@link #playersSeeing}, dimension-tagged for those in other dimensions. */
    public static void send(final ServerLevel level, final BlockPos pos, final CustomPacketPayload payload) {
        IPPortalViewersAPIImpl.send(level, pos, payload);
    }

    /**
     * Sends {@code payload} about something in {@code level} to one player, dimension-tagged when they are in another
     * dimension: for a mod that keeps its own list of players (from {@link #playersSeeing} or otherwise).
     */
    public static void sendTo(final ServerPlayer player, final ServerLevel level, final CustomPacketPayload payload) {
        IPPortalViewersAPIImpl.sendTo(player, level, payload);
    }
}
