/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import qouteall.imm_ptl.core.compat.access.IPPortalAccessRules;

/**
 * Keeping entities out of portals and dimensions. Decide with {@link PortalAccessQueryEvent} (known ahead, the smooth
 * way) or {@link PortalCrossingEvent} (at the crossing); NeoForge's {@code EntityTravelToDimensionEvent} is posted at our
 * crossings too, so dimension-lock mods work as they are. A closed portal is drawn as an empty frame for the player it is
 * closed for, and they walk through it; other players see it lit.
 */
public final class IPPortalAccessAPI {
    private IPPortalAccessAPI() {
    }

    /** Your own state changed: ask {@link PortalAccessQueryEvent} for {@code player} again now, not at the next poll. */
    public static void refresh(final ServerPlayer player) {
        IPPortalAccessRules.refresh(player);
    }

    /** {@link #refresh} for every online player. */
    public static void refreshAll(final MinecraftServer server) {
        IPPortalAccessRules.refreshAll(server);
    }

    /**
     * @return whether {@code target} is closed for {@code entity}: on the server asked now, on a client what the server
     * last sent for the local player (false for anyone else)
     */
    public static boolean isClosed(final Entity entity, final PortalAccessTarget target) {
        return IPPortalAccessRules.isClosed(entity, target);
    }
}
