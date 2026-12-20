/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.imm_ptl.core.portal.shape.RectangularPortalShape;

import java.util.Collections;
import java.util.List;

/**
 * {@code iprevamped.api.IPGlobalPortalsAPI} on upstream's {@link GlobalPortalStorage}, which is not ours to promise.
 * Its own checks are bare {@code Validate} calls; these say what is wrong, and {@link #remove} leaves a portal that is
 * not in the storage alone (the storage's own would kill it and send its removal anyway).
 */
public final class IPGlobalPortalsAPIImpl {
    private IPGlobalPortalsAPIImpl() {
    }

    public static void add(final Portal portal) {
        final ServerLevel level = serverLevel(portal);
        if (portal.getIsGlobal()) {
            throw new IllegalArgumentException("already a global portal: " + portal);
        }
        if (portal.isAddedToLevel()) {
            throw new IllegalArgumentException("spawned as an entity; make a new portal for the global one: " + portal);
        }
        if (!portal.isPortalValid()) {
            throw new IllegalArgumentException("not a valid portal (destination and size set?): " + portal);
        }
        // tested and used only as rectangles: rims, straddling and the far-away drawing of global portals
        if (!(portal.getPortalShape() instanceof RectangularPortalShape)) {
            throw new IllegalArgumentException("a global portal must be a rectangle: " + portal);
        }
        GlobalPortalStorage.get(level).addPortal(portal);
    }

    public static boolean remove(final Portal portal) {
        final ServerLevel level = serverLevel(portal);
        final GlobalPortalStorage storage = GlobalPortalStorage.get(level);
        if (!storage.data.contains(portal)) {
            return false;
        }
        storage.removePortal(portal);
        return true;
    }

    public static void update(final Portal portal) {
        final ServerLevel level = serverLevel(portal);
        if (!portal.getIsGlobal() || !GlobalPortalStorage.get(level).data.contains(portal)) {
            throw new IllegalArgumentException("not a global portal of " + level.dimension().location() + ": " + portal);
        }
        // a global portal's resync goes to its storage, sent alone at its next tick
        portal.reloadAndSyncToClient();
    }

    public static List<Portal> portals(final Level level) {
        return Collections.unmodifiableList(GlobalPortalStorage.getGlobalPortals(level));
    }

    private static ServerLevel serverLevel(final Portal portal) {
        if (!(portal.level() instanceof final ServerLevel level)) {
            throw new IllegalArgumentException("server side only: " + portal);
        }
        if (!level.getServer().isSameThread()) {
            throw new IllegalStateException("on the server thread only: " + portal);
        }
        return level;
    }
}
