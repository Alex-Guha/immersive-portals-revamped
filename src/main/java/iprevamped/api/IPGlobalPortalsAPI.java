/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.minecraft.world.level.Level;
import qouteall.imm_ptl.core.compat.IPGlobalPortalsAPIImpl;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.List;

/**
 * Global portals: portals that are not entities, kept per dimension and saved with it, sent to every player in the
 * dimension and found by their nearest point rather than their centre. For portals too big to be entities (an entity
 * portal reaches only the players near its centre, and only its centre is looked for when something crosses or collides
 * with it): the faces of a planet thousands of blocks wide. Everything else works as with entity portals: crossing,
 * ships resting half through and straddling, rims ({@link IPPortalSettingsAPI}), animation drivers, rendering past the
 * render distance with LODs. Every entity's collision and every frame look at all of a dimension's global portals, so
 * keep them to tens per dimension: add a portal near the players who need it and remove it when they leave.
 * <p>
 * Make the portal as any portal ({@code Portal.ENTITY_TYPE.create(level)} or your own portal type, then its setters),
 * but add it here instead of spawning it. Server side, on the server thread, except {@link #portals} and
 * {@link #isGlobal}.
 */
public final class IPGlobalPortalsAPI {
    private IPGlobalPortalsAPI() {
    }

    /**
     * Adds {@code portal} to the global portals of its own level ({@code portal.level()}), saved with it and sent to its
     * players at the next tick.
     *
     * @throws IllegalArgumentException if {@code portal} is on a client, already global, spawned as an entity, not valid
     * (no destination or size), or not a rectangle
     */
    public static void add(final Portal portal) {
        IPGlobalPortalsAPIImpl.add(portal);
    }

    /**
     * Removes {@code portal} from its level's global portals, for its players too at the next tick. A ship resting half
     * through it finishes its crossing if most of it is past, and otherwise stays in its own world, as when an entity
     * portal is removed.
     *
     * @return false if it was not one of them
     */
    public static boolean remove(final Portal portal) {
        return IPGlobalPortalsAPIImpl.remove(portal);
    }

    /**
     * Sends {@code portal}'s new state to its players at the next tick, after you change it with its setters (place,
     * size, turn, destination, scale) or its settings. Not needed for an animation driver's motion, which the server and
     * every client work out from the game time.
     *
     * @throws IllegalArgumentException if {@code portal} is not a global portal of a server level
     */
    public static void update(final Portal portal) {
        IPGlobalPortalsAPIImpl.update(portal);
    }

    /** @return {@code level}'s global portals, read-only; on a client, those its server sent (server and client) */
    public static List<Portal> portals(final Level level) {
        return IPGlobalPortalsAPIImpl.portals(level);
    }

    /** @return whether {@code portal} is a global portal (server and client) */
    public static boolean isGlobal(final Portal portal) {
        return portal.getIsGlobal();
    }
}
