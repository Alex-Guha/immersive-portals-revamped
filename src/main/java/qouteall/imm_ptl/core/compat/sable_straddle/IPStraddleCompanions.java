/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_straddle;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * Ships drawn as straddling a portal without a session: ships tied to a ship that straddles it (by joints, springs or
 * ropes: {@code IPStraddleController.crossingGroup}) and past its plane with no session of their own, which cross with
 * that ship. Beside the opening: the legs of a walker wider than the portal it walks through, a balloon's envelope over
 * the frame of its hull's portal. Inside it: a ship refused a session, such as a walker's legs whose feet read as pressed
 * into the frame at the opening's bottom edge. Without this nothing of what is past the plane showed on the far side
 * until the group crossed.
 * <p>
 * Only drawn: clients are told of them as of sessions ({@link IPStraddleSync}), so they cut the ship at the plane and
 * draw its far half in the destination; the server gives them no image and no clip regions, so they collide as before,
 * in their own world. Marked every tick by the controller while they qualify; one not marked in a tick is gone.
 */
final class IPStraddleCompanions {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** One ship drawn through one portal; {@code serial} below zero, apart from sessions' (they may share a key). */
    record Companion(IPStraddleSessions.Key key, ServerSubLevel ship, Portal portal, ServerLevel source, ServerLevel dest,
                     IPPortalSimilarity map, Vec3 origin, Vec3 normal, long serial, long tick) {
    }

    private static final Map<IPStraddleSessions.Key, Companion> COMPANIONS = new HashMap<>();
    private static long lastSerial;
    /** The controller's tick now running ({@link #beginTick}). */
    private static long currentTick = Long.MIN_VALUE;

    private IPStraddleCompanions() {
    }

    static void reset() {
        COMPANIONS.clear();
    }

    /** The controller's tick {@code tick} starts: companions not marked in it are gone at the next {@link #current}. */
    static void beginTick(final long tick) {
        currentTick = tick;
    }

    /** {@code ship} is drawn through {@code portal} this tick (normal: the face's source-to-destination normal). */
    static void mark(final ServerSubLevel ship, final Portal portal, final ServerLevel source, final Vec3 normal, final long tick) {
        final ServerLevel dest = source.getServer().getLevel(portal.getDestDim());
        if (dest == null) {
            return;
        }
        final IPStraddleSessions.Key key = new IPStraddleSessions.Key(ship.getUniqueId(), portal.getUUID());
        final Companion old = COMPANIONS.get(key);
        final IPPortalSimilarity map = IPPortalSimilarity.forShips(portal);
        final Vec3 origin = portal.getOriginPos();
        final boolean same = old != null && old.ship() == ship && old.origin().distanceToSqr(origin) < 1.0e-10
                && old.normal().distanceToSqr(normal) < 1.0e-10 && old.map().sameAs(map);
        if (old == null) {
            LOGGER.info("[IPStraddle] ship {} is past portal {} without a session of its own, tied to a ship straddling it: drawn as straddling it",
                ship.getUniqueId(), portal.getUUID());
        }
        COMPANIONS.put(key, new Companion(key, ship, portal, source, dest, map, origin, normal, same ? old.serial() : --lastSerial, tick));
    }

    /** Drops the companions not marked in the current tick; returns the rest. */
    static List<Companion> current() {
        COMPANIONS.values().removeIf(companion -> {
            if (companion.tick() == currentTick) {
                return false;
            }
            LOGGER.info("[IPStraddle] ship {} is no longer drawn as straddling portal {}", companion.key().ship(), companion.key().portal());
            return true;
        });
        return new ArrayList<>(COMPANIONS.values());
    }
}
