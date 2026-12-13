/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.access;

import iprevamped.api.PortalAccessTarget;
import iprevamped.api.PortalCrossingEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.CommonHooks;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.IPModEvents;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;
import qouteall.q_misc_util.api.McRemoteProcedureCall;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Who may cross at our own crossings, asked in order ({@link #refusal}): our {@code PortalAccessQueryEvent} (also
 * known ahead, {@link IPPortalAccessRules}), our {@code PortalCrossingEvent}, and NeoForge's dimension-travel event, so
 * mods that keep players out of a dimension (Nether Remastered, the dimension-lock mods) work at IP portals: vanilla's
 * {@code changeDimension} posts it, and IP's seamless crossings never did. A portal closed by a player's closed set is
 * not crossed, collided with or reached through by them at all.
 * <p>
 * A refused crossing is refused once: the entity is put back (a player by the server's snap-back), told why if it is a
 * player, and the portal stops taking and colliding with that entity until it has been out of the portal's frame for
 * {@link #CLOSED_TICKS}, so it walks out of the back of the frame as out of an unlit one instead of crossing, being
 * snapped back and crossing again every tick. The client is told too, so it stops predicting the crossing. Not at a
 * dimension stack's floor or ceiling: without the portal's collision an entity there falls into the void, so a refused
 * one is held on the floor's plane instead ({@link #floorRefusal}, {@code IPClosedStackFloor}).
 * <p>
 * Within one dimension NeoForge's travel event is not posted (it names only the target dimension); ours are. What a
 * refusal tells is in {@link IPPortalAccessMessages}, who may light a frame in {@link IPPortalCreationAccess}, and the
 * client's side in {@link IPPortalAccessClient}.
 */
public final class IPPortalAccess {
    /** How long an entity refused at a portal must be out of its frame before that portal takes it again. */
    static final int CLOSED_TICKS = 40;

    /**
     * A portal closed for, or asked about for, one entity, and a tick of that entity's {@code tickCount}: what that tick
     * is (when it was last near the portal, last asked, last told) is said by the map that holds it.
     */
    static final class Closed {
        final UUID portal;
        int lastNear;
        /** What it was told (null where nothing was refused: a player aboard a ship let through). */
        @Nullable
        Component message;

        Closed(final UUID portal, final int lastNear) {
            this.portal = portal;
            this.lastNear = lastNear;
        }
    }

    /** Server thread only: the portal that refused each entity, and when the entity was last near it. */
    private static final Map<Entity, Closed> CLOSED = new WeakHashMap<>();
    /** Server thread only: a player aboard a ship the crossing events let through this portal, and when last asked. */
    private static final Map<Entity, Closed> ASKED_ABOARD = new WeakHashMap<>();
    /** Server thread only: the dimension stack floor whose crossing refused an entity, and when it was last asked. */
    private static final Map<Entity, Closed> FLOOR_REFUSED = new WeakHashMap<>();
    /** Server thread only: set while we post the travel event, for {@code VerticalConnectorTravelGuard}. */
    private static boolean postingOurs;

    private IPPortalAccess() {
    }

    /** Whether the travel event being handled is one we posted for a crossing of ours. */
    public static boolean isPostingOurs() {
        return postingOurs;
    }

    /**
     * Posts NeoForge's travel event for {@code entity} going to {@code target} through one of our crossings, when that
     * changes dimension. Only at the moment of crossing: listeners may have side effects.
     *
     * @return whether it may go
     */
    public static boolean mayTravel(final Entity entity, final ResourceKey<Level> target) {
        if (entity.level().dimension() == target) {
            return true;
        }
        postingOurs = true;
        try {
            return CommonHooks.onTravelToDimension(entity, target);
        } finally {
            postingOurs = false;
        }
    }

    /**
     * Whether {@code entity} may cross {@code portal} now: our query ({@code PortalAccessQueryEvent}), then our crossing
     * event, then NeoForge's travel event; when refused, closes the portal for it a while (see the class) and tells it why.
     */
    public static boolean mayCross(final Entity entity, final Portal portal) {
        final ResourceKey<Level> target = portal.getDestDim();
        if (target == null) {
            return true;
        }
        final Component refusal = refusal(entity, portal, target,
            entity instanceof Player ? PortalCrossingEvent.Kind.PLAYER : PortalCrossingEvent.Kind.ENTITY);
        if (refusal == null) {
            return true;
        }
        refused(entity, target, portal, refusal);
        return false;
    }

    /**
     * Asks, in order, our query, our crossing event (with {@code portal} known) and NeoForge's travel event (into another
     * dimension) whether {@code entity} may cross into {@code target} now; the last two only at the actual crossing.
     *
     * @return null when it may, else what to tell it
     */
    @Nullable
    public static Component refusal(final Entity entity, @Nullable final Portal portal, final ResourceKey<Level> target,
                                    final PortalCrossingEvent.Kind kind) {
        final Component closed = IPPortalAccessRules.query(entity,
            portal != null ? PortalAccessTarget.of(portal) : PortalAccessTarget.dimension(target));
        if (closed != null) {
            return closed;
        }
        if (portal != null) {
            final PortalCrossingEvent event = IPModEvents.post(new PortalCrossingEvent(entity, portal, kind));
            if (event != null && event.isCanceled()) {
                return event.message() != null ? event.message() : IPPortalAccessMessages.closedMessage(target);
            }
        }
        return mayTravel(entity, target) ? null : IPPortalAccessMessages.closedMessage(target);
    }

    /**
     * Whether {@code player}, riding a vehicle that is about to take them into {@code target} (a Create train or
     * elevator), or sitting down on a seat in {@code target}, may not go, asked ahead of their own crossing: our rules
     * (about {@code portal}'s kind when the portal is known, else the dimension), then NeoForge's travel event. Our
     * crossing event is not posted: that is for the crossing itself.
     *
     * @return null when they may, else what to tell them
     */
    @Nullable
    public static Component refusalAhead(final ServerPlayer player, @Nullable final Portal portal, final ResourceKey<Level> target) {
        final Component byRules = portal != null && target.equals(portal.getDestDim()) ? rulesRefusal(player, portal)
            : IPPortalAccessRules.query(player, PortalAccessTarget.dimension(target));
        if (byRules != null) {
            return byRules;
        }
        return mayTravel(player, target) ? null : IPPortalAccessMessages.closedMessage(target);
    }

    /**
     * A crossing of {@code entity} to {@code target} was refused: closes {@code portal} for it a while, tells it
     * {@code message}. A dimension stack's floor holds it instead ({@link #floorRefusal}).
     */
    public static void refused(final Entity entity, final ResourceKey<Level> target, @Nullable final Portal portal,
                               final Component message) {
        close(entity, portal, message);
        IPPortalAccessMessages.tell(entity, target, portal, message);
    }

    /** {@link #refused} without telling: the portal closed (or the floor held) for {@code entity}. */
    private static void close(final Entity entity, @Nullable final Portal portal, final Component message) {
        if (portal instanceof VerticalConnectingPortal) {
            // a floor holds the entity on it, a ceiling under it (IPClosedStackFloor), and both ask again
            holdOnFloor(entity, portal, message);
        } else if (portal != null) {
            final Closed closed = new Closed(portal.getUUID(), entity.tickCount);
            closed.message = message;
            CLOSED.put(entity, closed);
            if (entity instanceof ServerPlayer player) {
                McRemoteProcedureCall.tellClientToInvoke(player, IPPortalAccessRules.CLIENT_CALLS + "closedForYou", portal.getUUID());
            }
        }
    }

    /**
     * Why our own rules keep {@code player} out of {@code portal}, or null: our query, then the portals closed for them
     * (a closer or a datapack rule). Side-effect free: no event posted, nobody told. For a ship's crew not aboard
     * ({@code IPShipCrew}), whom the crossing events can't be asked about without a crossing of theirs.
     */
    @Nullable
    public static Component rulesRefusal(final ServerPlayer player, final Portal portal) {
        final Component closed = IPPortalAccessRules.query(player, PortalAccessTarget.of(portal));
        return closed != null ? closed : IPPortalAccessRules.closedBySet(player, portal);
    }

    /**
     * Why {@code player}, aboard a ship at {@code portal}, may not be carried through it beyond our rules (which the
     * caller asks first, {@link #rulesRefusal}), or null when they may: a refusal that holds, then our crossing event
     * and NeoForge's travel event as at their own crossing (kind {@code SHIP_RIDER}). Those two have side effects, so
     * they are posted only once the ship is about to reach the portal ({@code reaching}), and once while it stays there:
     * a yes holds while the player is asked again within {@link #CLOSED_TICKS}, and a no closes the portal for them as a
     * refusal of their own crossing does. Before the ship reaches it, only a refusal that holds answers. Server thread.
     */
    @Nullable
    public static Component eventRefusalAboard(final ServerPlayer player, final Portal portal, final boolean reaching) {
        final ResourceKey<Level> target = portal.getDestDim();
        if (target == null) {
            return null;
        }
        final Closed onFloor = heldOnFloor(player, portal);
        if (onFloor != null && within(player.tickCount - onFloor.lastNear, CLOSED_TICKS)) {
            return onFloor.message;
        }
        final Closed refusedBefore = CLOSED.get(player);
        if (refusedBefore != null && refusedBefore.portal.equals(portal.getUUID())
            && within(player.tickCount - refusedBefore.lastNear, CLOSED_TICKS)) {
            refusedBefore.lastNear = player.tickCount; // aboard the ship at the portal counts as near it
            return refusedBefore.message != null ? refusedBefore.message : IPPortalAccessMessages.closedMessage(target);
        }
        if (!reaching) {
            return null;
        }
        final Closed asked = ASKED_ABOARD.get(player);
        if (asked != null && asked.portal.equals(portal.getUUID()) && within(player.tickCount - asked.lastNear, CLOSED_TICKS)) {
            asked.lastNear = player.tickCount;
            return null;
        }
        Component refusal = null;
        final PortalCrossingEvent event = IPModEvents.post(new PortalCrossingEvent(player, portal, PortalCrossingEvent.Kind.SHIP_RIDER));
        if (event != null && event.isCanceled()) {
            refusal = event.message() != null ? event.message() : IPPortalAccessMessages.closedMessage(target);
        } else if (!mayTravel(player, target)) {
            refusal = IPPortalAccessMessages.closedMessage(target);
        }
        if (refusal == null) {
            ASKED_ABOARD.put(player, new Closed(portal.getUUID(), player.tickCount));
            return null;
        }
        ASKED_ABOARD.remove(player);
        // told by the ship as it reaches the portal (IPPortalAccessMessages.tellAboard), not as it comes near
        close(player, portal, refusal);
        return refusal;
    }

    /**
     * Whether something {@code age} ticks old is at most {@code ticks} old: {@code age} is the difference of two readings
     * of a tick counter, negative once that counter was reset (an entity's {@code tickCount} on respawn, a new world's
     * game time), which counts as long ago.
     */
    public static boolean within(final long age, final long ticks) {
        return age >= 0 && age <= ticks;
    }

    private static void holdOnFloor(final Entity entity, final Portal floor, final Component message) {
        final Closed held = new Closed(floor.getUUID(), entity.tickCount);
        held.message = message;
        FLOOR_REFUSED.put(entity, held);
        if (entity instanceof final ServerPlayer player) {
            McRemoteProcedureCall.tellClientToInvoke(player, IPPortalAccessRules.CLIENT_CALLS + "floorClosedForYou", floor.getUUID());
        }
    }

    /**
     * Why the dimension stack floor {@code floor} (or ceiling: the same, from below) holds {@code entity}, at or past its
     * plane, after its crossing was refused at the crossing itself (our crossing event or NeoForge's travel event, which
     * can't be asked ahead), or null. Without it the floor neither takes nor holds the entity, which would fall into the
     * void. An entity still on the plane {@link #CLOSED_TICKS} after it was refused is trying to cross again, so it is
     * asked again then, not told again: a refusal holds it on, a yes lets it down (and its client is told either way).
     * On the client, whether the server holds the local player there ({@link IPPortalAccessClient#heldOnFloor}).
     */
    @Nullable
    public static Component floorRefusal(final Entity entity, final Portal floor) {
        if (entity.level().isClientSide()) {
            return IPPortalAccessClient.heldOnFloor(entity, floor) ? Component.empty() : null;
        }
        final Closed held = heldOnFloor(entity, floor);
        if (held == null) {
            return null;
        }
        if (within(entity.tickCount - held.lastNear, CLOSED_TICKS)) {
            return held.message;
        }
        final ResourceKey<Level> target = floor.getDestDim();
        final Component refusal = target == null ? null : refusal(entity, floor, target,
            entity instanceof Player ? PortalCrossingEvent.Kind.PLAYER : PortalCrossingEvent.Kind.ENTITY);
        if (refusal != null) {
            holdOnFloor(entity, floor, refusal);
            return refusal;
        }
        FLOOR_REFUSED.remove(entity);
        if (entity instanceof final ServerPlayer player) {
            McRemoteProcedureCall.tellClientToInvoke(player, IPPortalAccessRules.CLIENT_CALLS + "floorOpenForYou", floor.getUUID());
        }
        return null;
    }

    /** The refusal that holds {@code entity} on the floor or ceiling {@code floor}, however old, or null. Server. */
    @Nullable
    private static Closed heldOnFloor(final Entity entity, final Portal floor) {
        final Closed held = FLOOR_REFUSED.isEmpty() ? null : FLOOR_REFUSED.get(entity);
        return held != null && held.portal.equals(floor.getUUID()) ? held : null;
    }

    /** {@code O_O.allowTeleportingEntity}: false while {@code portal} is closed for {@code entity}. */
    public static boolean allows(final Entity entity, final Portal portal) {
        if (portal instanceof VerticalConnectingPortal) {
            final boolean held;
            if (entity.level().isClientSide()) {
                held = IPPortalAccessClient.heldOnFloor(entity, portal);
            } else {
                final Closed refusal = heldOnFloor(entity, portal);
                held = refusal != null && within(entity.tickCount - refusal.lastNear, CLOSED_TICKS);
            }
            if (held) {
                return false;
            }
        }
        final Component closedBySet = IPPortalAccessRules.closedBySet(entity, portal);
        if (closedBySet != null) {
            // a stack floor or ceiling tells as the entity reaches it (IPClosedStackFloor), not every few seconds it stays
            if (!entity.level().isClientSide() && !(portal instanceof VerticalConnectingPortal)
                && portal.getBoundingBox().inflate(0.5).intersects(entity.getBoundingBox())) {
                IPPortalAccessMessages.tell(entity, portal.getDestDim(), portal, closedBySet);
            }
            return false;
        }
        final Closed closed;
        if (entity.level().isClientSide()) {
            closed = IPPortalAccessClient.closedFor(entity);
            if (closed == null) {
                return true;
            }
        } else {
            if (CLOSED.isEmpty()) {
                return true;
            }
            closed = CLOSED.get(entity);
            if (closed == null) {
                return true;
            }
        }
        if (!closed.portal.equals(portal.getUUID())) {
            return true;
        }
        if (portal.getBoundingBox().inflate(0.5).intersects(entity.getBoundingBox())) {
            closed.lastNear = entity.tickCount;
            return false;
        }
        if (within(entity.tickCount - closed.lastNear, CLOSED_TICKS)) {
            return false;
        }
        if (entity.level().isClientSide()) {
            IPPortalAccessClient.reopen();
        } else {
            CLOSED.remove(entity);
        }
        return true;
    }
}
