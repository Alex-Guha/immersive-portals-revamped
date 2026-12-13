/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.portal_pieces;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.q_misc_util.api.McRemoteProcedureCall;

/**
 * Sends the server's {@code hoppersThroughPortals} to its players, at login and when the server's config changes: the
 * server decides whether hoppers and droppers connect through portals, and the client draws their look and aims at
 * portal blocks by the same answer ({@link IPGlobal#hoppersThroughPortals(boolean)}). In singleplayer both sides read
 * one value already.
 */
public final class IPPortalPiecesSync {
    private static final String CLIENT_CALLS = "qouteall.imm_ptl.core.compat.portal_pieces.IPPortalPiecesClient.RemoteCallables.";

    private IPPortalPiecesSync() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, e -> {
            if (e.getEntity() instanceof final ServerPlayer player) {
                send(player);
            }
        });
    }

    /** After the config is applied: tells every player of a running server. */
    public static void onConfigChanged() {
        final MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isDedicatedServer()) {
            return;
        }
        server.execute(() -> server.getPlayerList().getPlayers().forEach(IPPortalPiecesSync::send));
    }

    private static void send(final ServerPlayer player) {
        McRemoteProcedureCall.tellClientToInvoke(player, CLIENT_CALLS + "hoppersThroughPortals", IPGlobal.hoppersThroughPortals);
    }
}
