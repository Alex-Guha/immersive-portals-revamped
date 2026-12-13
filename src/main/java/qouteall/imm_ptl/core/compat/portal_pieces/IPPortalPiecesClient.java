/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.portal_pieces;

import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import qouteall.imm_ptl.core.IPGlobal;

/** The client side of {@link IPPortalPiecesSync}: holds the server's value while connected. */
public final class IPPortalPiecesClient {
    private IPPortalPiecesClient() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> IPGlobal.serverHoppersThroughPortals = null);
    }

    public static final class RemoteCallables {
        private RemoteCallables() {
        }

        /** The server's {@code hoppersThroughPortals}, at login and when its config changes. */
        public static void hoppersThroughPortals(final boolean on) {
            IPGlobal.serverHoppersThroughPortals = on;
        }
    }
}
