/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.collision;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.ducks.IEEntity;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The portals a move goes into, worked out from the move itself when it is collided, for every entity on both sides.
 * IP's list of the portals an entity touches ({@link PortalCollisionHandler}) is rebuilt once a tick after the entities
 * moved, from their boxes stretched by their speed, and drops a portal once the eye is past its plane: a fast entity
 * reached the blocks behind a portal before the list had it (a mob arriving on a ship's deck, a player's step on the
 * server in a falling loop, the server's check of a player's moves). docs/lessons/worlds/portal-crossings.md.
 */
public final class IPMovePortals {
    /**
     * How long [the entity's ticks] a portal the entity was at keeps counting once it is past its plane: a fast fall
     * reaches a server as moves wholly behind the plane before the client's crossing does (2 to 4 blocks a tick).
     */
    public static final int RECENT_TICKS = 10;

    private IPMovePortals() {
    }

    /**
     * The portals {@code entity}'s coming move {@code move} goes into, put on its collision list so that every reader
     * of the list in this move and tick has them.
     */
    public static List<Portal> forMove(final Entity entity, final Vec3 move) {
        final AABB box = entity.getBoundingBox();
        final AABB swept = box.expandTowards(move);
        if (!mayMeetAny(entity, entity.level(), swept)) {
            return List.of();
        }
        final List<Portal> found = find(entity, entity.level(), entity.getEyePosition(), swept, move);
        for (final Portal portal : found) {
            final PortalCollisionHandler collisions = ((IEEntity) entity).ip_getPortalCollisionHandler();
            if (collisions == null || !collisions.getCollidingPortals().contains(portal)) {
                ((IEEntity) entity).ip_notifyCollidingWithPortal(portal);
            }
        }
        return found;
    }

    /**
     * Whether the search may find anything: a portal on the entity's list or in its memory, or a portal whose box meets
     * the move's. Most moves meet none, and this costs them a few lookups (a level with a dimension stack has global
     * portals everywhere, but their boxes are planes).
     */
    private static boolean mayMeetAny(final Entity entity, final Level level, final AABB swept) {
        final PortalCollisionHandler collisions = ((IEEntity) entity).ip_getPortalCollisionHandler();
        if (collisions != null && (collisions.hasCollisionEntry() || collisions.hasRecentPortals())) {
            return true;
        }
        final AABB reach = swept.inflate(0.5);
        for (final Portal global : IPPortalIndex.globals(level)) {
            if (global.getBoundingBox().intersects(reach)) {
                return true;
            }
        }
        return IPPortalIndex.anyTouching(level, reach);
    }

    /**
     * The portals a move of {@code entity} from {@code oldBox} to {@code newBox} goes into, its eye where it is now (the
     * server's check of a player's move), without changing its list.
     */
    public static List<Portal> forMoveBetween(final Entity entity, final AABB oldBox, final AABB newBox) {
        return find(entity, entity.level(), entity.getEyePosition(), oldBox.minmax(newBox),
            newBox.getCenter().subtract(oldBox.getCenter()));
    }

    /**
     * Of the portals whose box meets the swept box, those the entity can collide with and is in front of; and those it
     * was at in the last {@value #RECENT_TICKS} ticks while the move goes on deeper behind them, within their opening.
     * The direction test leaves out a floor portal's reverse face met below the floor once the entity is back at the top
     * of a loop moving down onto it (its other side collided: the entity stopped in mid-air). The portals on the list
     * and those found count as met now.
     */
    private static List<Portal> find(final Entity entity, final Level level, final Vec3 eye, final AABB swept, final Vec3 move) {
        final PortalCollisionHandler collisions = ((IEEntity) entity).ip_getPortalCollisionHandler();
        final Set<Portal> recent = collisions == null ? Set.of() : collisions.recentPortals(entity, RECENT_TICKS);
        final Search search = new Search(entity, eye, swept, move, recent);
        IPPortalIndex.forEachCandidate(level, search.reach, search);
        for (final Portal global : IPPortalIndex.globals(level)) {
            search.accept(global);
        }
        for (final Portal portal : recent) {
            if (portal.level() == level && !portal.isRemoved()) {
                search.considerRecent(portal);
            }
        }
        if (collisions != null && collisions.hasCollisionEntry()) {
            for (final Portal portal : collisions.getCollidingPortals()) {
                collisions.noteAt(entity, portal);
            }
        }
        if (search.found == null) {
            return List.of();
        }
        final PortalCollisionHandler notes = collisions != null ? collisions : ((IEEntity) entity).ip_getOrCreatePortalCollisionHandler();
        for (final Portal portal : search.found) {
            notes.noteAt(entity, portal);
        }
        return search.found;
    }

    /** One search: candidates from the index and the global portals, then the recent ones. */
    private static final class Search implements java.util.function.Consumer<Portal> {
        private final Entity entity;
        private final Vec3 eye;
        private final AABB swept;
        private final AABB reach;
        private final Vec3 move;
        private final Set<Portal> recent;
        /** Null until one is found: most moves meet no portal. */
        @Nullable
        private List<Portal> found;

        Search(final Entity entity, final Vec3 eye, final AABB swept, final Vec3 move, final Set<Portal> recent) {
            this.entity = entity;
            this.eye = eye;
            this.swept = swept;
            this.reach = swept.inflate(0.5);
            this.move = move;
            this.recent = recent;
        }

        /** A candidate: counts if its box meets the move's. */
        @Override
        public void accept(final Portal portal) {
            if (!portal.isRemoved() && portal.getBoundingBox().intersects(reach)) {
                consider(portal);
            }
        }

        void consider(final Portal portal) {
            if (mayEnter(entity, portal, eye, swept, move, recent)) {
                add(portal);
            }
        }

        /**
         * A portal met lately whose box the move may not meet: as a candidate if it does, else only while the move goes
         * on deeper behind it. Tested like a candidate whatever its distance, it counted for an entity anywhere in front
         * of it, which kept it on the entity's list and in its memory for good: a mob falling away from the top of a
         * dimension stack's level it came in through kept that portal as the one it touched, and the level's floor
         * portal under it was never tried.
         */
        void considerRecent(final Portal portal) {
            if (portal.getBoundingBox().intersects(reach) ? mayEnter(entity, portal, eye, swept, move, recent)
                : goesDeeper(entity, portal, swept, move)) {
                add(portal);
            }
        }

        private void add(final Portal portal) {
            if (found == null) {
                found = new ArrayList<>(2);
            }
            if (!found.contains(portal)) {
                found.add(portal);
            }
        }
    }

    private static boolean mayEnter(final Entity entity, final Portal portal, final Vec3 eye, final AABB swept,
                                    final Vec3 move, final Set<Portal> recent) {
        if (CollisionHelper.mayEntityCollideWithPortal(entity, portal, eye, swept)) {
            return true;
        }
        return recent.contains(portal) && goesDeeper(entity, portal, swept, move);
    }

    /** Whether the move goes on deeper behind {@code portal}, within its opening. */
    private static boolean goesDeeper(final Entity entity, final Portal portal, final AABB swept, final Vec3 move) {
        return move.dot(portal.getNormal()) < 0 && portal.canCollideWithEntity(entity)
            && portal.getPortalShape().isBoxInPortalProjection(portal.getThisSideState(), swept);
    }
}
