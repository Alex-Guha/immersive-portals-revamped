/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.access;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import qouteall.imm_ptl.core.render.renderer.PortalRenderer;

import java.util.UUID;

/**
 * The client side of {@link IPPortalAccess} and {@link IPPortalAccessRules}: what the server tells this client, and a
 * portal closed for the local player is not drawn (an empty frame, as unlit).
 */
public final class IPPortalAccessClient {
    private IPPortalAccessClient() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> {
            IPPortalAccess.clearOnClient();
            IPPortalAccessRules.clearOnClient();
        });
        NeoForge.EVENT_BUS.addListener(PortalRenderer.PortalRenderingPredicateEvent.class, event -> {
            final LocalPlayer player = Minecraft.getInstance().player;
            if (player != null && event.portal.getDestDim() != null && IPPortalAccessRules.closedBySet(player, event.portal) != null) {
                event.setCanRender(false);
            }
        });
    }

    public static final class RemoteCallables {
        private RemoteCallables() {
        }

        /** The server refused the local player's crossing of {@code portal}: stop predicting it (IPPortalAccess). */
        public static void closedForYou(final UUID portal) {
            final LocalPlayer player = Minecraft.getInstance().player;
            if (player != null) {
                IPPortalAccess.closeOnClient(player, portal);
            }
        }

        /** The server holds the local player on the dimension stack floor {@code floor} (IPPortalAccess.floorRefusal). */
        public static void floorClosedForYou(final UUID floor) {
            final LocalPlayer player = Minecraft.getInstance().player;
            if (player != null) {
                IPPortalAccess.floorOnClient(player, floor, true);
            }
        }

        /** The server lets the local player down through the floor {@code floor} again. */
        public static void floorOpenForYou(final UUID floor) {
            final LocalPlayer player = Minecraft.getInstance().player;
            if (player != null) {
                IPPortalAccess.floorOnClient(player, floor, false);
            }
        }

        /** What is closed for the local player now (IPPortalAccessRules). */
        public static void closedSet(final UUID player, final CompoundTag closed) {
            IPPortalAccessRules.receive(player, closed);
        }
    }
}
