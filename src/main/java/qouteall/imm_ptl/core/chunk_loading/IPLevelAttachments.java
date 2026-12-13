/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.chunk_loading;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.attachment.AttachmentSync;
import qouteall.imm_ptl.core.network.PacketRedirection;

import java.util.ArrayList;
import java.util.List;

/**
 * NeoForge's synced data attachments of a whole world ({@link AttachmentSync}, a level as the holder), for the worlds
 * IP keeps on the client. NeoForge sends all of a world's attachments only in {@code PlayerList.sendLevelInfo} (login,
 * a vanilla dimension change, where the client gets a new world), and each later change only to the players in that
 * world. Under IP a client also holds the worlds seen through portals, and keeps a world across a crossing, which
 * calls neither. So a world's attachments are sent when a player starts seeing it through a portal and when the player
 * crosses into it, and its changes also go to the players seeing it through portals. The packets are redirected to the
 * world's dimension, where {@code MixinNeoForgeClientPayloadHandler_RedirectedAttachments} applies them.
 */
public final class IPLevelAttachments {
    private IPLevelAttachments() {
    }

    /** All of {@code level}'s synced attachments, to {@code player}'s client world of it. */
    public static void sendAll(ServerPlayer player, ServerLevel level) {
        PacketRedirection.withForceRedirect(level, () -> AttachmentSync.syncInitialLevelAttachments(level, player));
    }

    /** The players in {@code level} ({@code inLevel}) and those who see it through a portal. */
    public static List<ServerPlayer> withPortalViewers(ServerLevel level, List<ServerPlayer> inLevel) {
        List<ServerPlayer> result = null;
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.level() != level
                && ImmPtlChunkTracking.getVisibleDimensions(player).contains(level.dimension())) {
                if (result == null) {
                    result = new ArrayList<>(inLevel);
                }
                result.add(player);
            }
        }
        return result == null ? inLevel : result;
    }
}
