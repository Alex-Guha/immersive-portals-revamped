/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.access;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.CommonHooks;
import iprevamped.api.PortalAccessTarget;
import iprevamped.api.PortalCreationEvent;
import iprevamped.api.PortalCrossingEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.IPModEvents;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;
import qouteall.q_misc_util.api.McRemoteProcedureCall;

import java.util.List;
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
 * Within one dimension there is no event to post (NeoForge's names only the target dimension).
 */
public final class IPPortalAccess {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** How long an entity refused at a portal must be out of its frame before that portal takes it again. */
    static final int CLOSED_TICKS = 40;
    /** At most one message and one log line per entity in this many ticks. */
    private static final int TELL_INTERVAL_TICKS = 60;
    private static final String CLIENT = "qouteall.imm_ptl.core.compat.access.IPPortalAccessClient.RemoteCallables.";

    /** A portal closed for one entity: since when it was last near it (a floor: since it was last asked). */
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

    /** How long the client holds the local player on a refused floor without hearing from the server again. */
    private static final int CLIENT_FLOOR_TICKS = 200;

    /** Server thread only. */
    private static final Map<Entity, Closed> CLOSED = new WeakHashMap<>();
    /** Server thread only. */
    private static final Map<Entity, Integer> LAST_TOLD = new WeakHashMap<>();
    /** Server thread only: a player aboard a ship the crossing events let through this portal, and when last asked. */
    private static final Map<Entity, Closed> ASKED_ABOARD = new WeakHashMap<>();
    /** Server thread only: the dimension stack floor whose crossing refused an entity, and when it was last asked. */
    private static final Map<Entity, Closed> FLOOR_REFUSED = new WeakHashMap<>();
    /** Server thread only: the portal a player aboard a refused ship was last told about, and when last refused. */
    private static final Map<Entity, Closed> TOLD_ABOARD = new WeakHashMap<>();
    /** Server thread only: non-player entity types whose refusal has been logged once. */
    private static final java.util.Set<net.minecraft.world.entity.EntityType<?>> FIRST_LOGGED = new java.util.HashSet<>();
    /** Server thread only: set while we post the travel event, for {@code VerticalConnectorTravelGuard}. */
    private static boolean postingOurs;

    /** Client thread only: the portal closed for the local player, and which player that is. */
    @Nullable
    private static Closed clientClosed;
    /** Client thread only: the floor that holds the local player, since when the server last said so. */
    @Nullable
    private static Closed clientFloorClosed;
    @Nullable
    private static UUID clientPlayer;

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
                return event.message() != null ? event.message() : closedMessage(target);
            }
        }
        return mayTravel(entity, target) ? null : closedMessage(target);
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
        return mayTravel(player, target) ? null : closedMessage(target);
    }

    /**
     * A crossing of {@code entity} to {@code target} was refused: closes {@code portal} for it a while, tells it
     * {@code message}. A dimension stack's floor holds it instead ({@link #floorRefusal}).
     */
    public static void refused(final Entity entity, final ResourceKey<Level> target, @Nullable final Portal portal,
                               final Component message) {
        close(entity, portal, message);
        tell(entity, target, portal, message);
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
                McRemoteProcedureCall.tellClientToInvoke(player, CLIENT + "closedForYou", portal.getUUID());
            }
        }
    }

    /** Tells {@code entity} (a player, on the action bar) and the log why, at most once in {@link #TELL_INTERVAL_TICKS}. */
    private static void tell(final Entity entity, final ResourceKey<Level> target, @Nullable final Portal portal, final Component message) {
        final Integer told = LAST_TOLD.get(entity);
        if (told != null && entity.tickCount - told >= 0 && entity.tickCount - told < TELL_INTERVAL_TICKS) {
            return;
        }
        LAST_TOLD.put(entity, entity.tickCount);
        // players at info; a mob at a closed stack floor would otherwise log a line every few seconds for good
        if (entity instanceof ServerPlayer || LOGGER.isDebugEnabled() || FIRST_LOGGED.add(entity.getType())) {
            LOGGER.info("[IPAccess] {} may not go from {} to {}{}: {}", entity.getName().getString(), entity.level().dimension().location(),
                target.location(), portal == null ? "" : " through portal " + portal.getUUID(), message.getString());
        }
        if (entity instanceof ServerPlayer player) {
            player.displayClientMessage(message, true);
        }
    }

    /** How far [blocks] from a frame lit by no player the nearest player is looked for, to judge the lighting by. */
    private static final double CREATION_JUDGE_RANGE = 16.0;

    /**
     * Whether a frame matched by {@code generation} may light into a portal from {@code from} to {@code to}
     * ({@code PortalCreationEvent}); when not, tells the player it is judged by. Called once the frame matched and before
     * anything in the world changes.
     */
    public static boolean mayCreate(final ServerLevel from, final BlockPos pos, final ServerLevel to, @Nullable final Entity igniter,
                                    @Nullable final ResourceLocation generation) {
        ServerPlayer judged = igniter instanceof final ServerPlayer player ? player
            : igniter instanceof final net.minecraft.world.entity.TraceableEntity traced && traced.getOwner() instanceof final ServerPlayer owner ? owner
            : null;
        if (judged == null) {
            final Player nearest = from.getNearestPlayer(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, CREATION_JUDGE_RANGE,
                entity -> entity instanceof final Player p && !p.isCreative() && !p.isSpectator());
            judged = nearest instanceof final ServerPlayer player ? player : null;
        }
        final PortalCreationEvent event = IPModEvents.post(new PortalCreationEvent(from, pos, igniter, judged, generation, to.dimension()));
        if (event == null || !event.isCanceled()) {
            return true;
        }
        final Component message = event.message() != null ? event.message() : closedMessage(to.dimension());
        LOGGER.info("[IPAccess] a {} frame at {} in {} stays unlit{}: {}", generation == null ? "portal" : generation, pos.toShortString(),
            from.dimension().location(), judged == null ? "" : " (judged for " + judged.getName().getString() + ")", message.getString());
        if (judged != null) {
            judged.displayClientMessage(message, true);
        }
        return false;
    }

    /** Tells {@code entity} why {@code portal} is closed for it, rate-limited (a closed stack floor it stands on). */
    public static void tellAt(final Entity entity, final Portal portal, final Component message) {
        // players only: a mob or item resting on a closed floor would log a line every few seconds for good
        if (entity instanceof ServerPlayer) {
            tell(entity, portal.getDestDim(), portal, message);
        }
    }

    /**
     * A ship with {@code refused} aboard is kept from {@code portal}: tells them {@code message}, and the others aboard
     * whom it is that keeps the ship on this side, once as the ship reaches the portal (its caller tells only while the
     * hull touches the portal, not while the ship is merely near it). A ship at the portal is asked about it every tick,
     * so a player is told again only once the ship has been away from it for {@link #CLOSED_TICKS}.
     */
    public static void tellAboard(final ServerPlayer refused, final List<ServerPlayer> aboard, final Portal portal, final Component message) {
        if (firstRefusalAboard(refused, portal)) {
            tell(refused, portal.getDestDim(), portal, message);
        }
        final Component others = Component.translatable("immersive_portals_revamped.access.ship_refused", refused.getDisplayName(),
            dimensionName(portal.getDestDim()));
        for (final ServerPlayer player : aboard) {
            if (player != refused && firstRefusalAboard(player, portal)) {
                tell(player, portal.getDestDim(), portal, others);
            }
        }
    }

    private static boolean firstRefusalAboard(final ServerPlayer player, final Portal portal) {
        final Closed told = TOLD_ABOARD.get(player);
        if (told != null && told.portal.equals(portal.getUUID()) && within(player.tickCount - told.lastNear, CLOSED_TICKS)) {
            told.lastNear = player.tickCount;
            return false;
        }
        TOLD_ABOARD.put(player, new Closed(portal.getUUID(), player.tickCount));
        return true;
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
     * A vehicle (a Create elevator) with {@code refused} aboard stays where it is: tells them {@code message}, and the
     * others aboard whom it is that keeps it there ({@code othersKey}: the refused player's name, then the dimension).
     */
    public static void tellVehicleRefused(final ServerPlayer refused, final List<ServerPlayer> aboard, final ResourceKey<Level> target,
                                          final Component message, final String othersKey) {
        tell(refused, target, null, message);
        final Component others = Component.translatable(othersKey, refused.getDisplayName(), dimensionName(target));
        for (final ServerPlayer player : aboard) {
            if (player != refused) {
                tell(player, target, null, others);
            }
        }
    }

    /** What a refusal says when nobody gave a message of its own. */
    public static Component closedMessage(final ResourceKey<Level> target) {
        return Component.translatable("immersive_portals_revamped.access.closed", dimensionName(target));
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
        final Closed heldOnFloor = FLOOR_REFUSED.get(player);
        if (heldOnFloor != null && heldOnFloor.portal.equals(portal.getUUID()) && within(player.tickCount - heldOnFloor.lastNear, CLOSED_TICKS)) {
            return heldOnFloor.message;
        }
        final Closed refusedBefore = CLOSED.get(player);
        if (refusedBefore != null && refusedBefore.portal.equals(portal.getUUID()) && within(player.tickCount - refusedBefore.lastNear, CLOSED_TICKS)) {
            refusedBefore.lastNear = player.tickCount; // aboard the ship at the portal counts as near it
            return refusedBefore.message != null ? refusedBefore.message : closedMessage(target);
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
            refusal = event.message() != null ? event.message() : closedMessage(target);
        } else if (!mayTravel(player, target)) {
            refusal = closedMessage(target);
        }
        if (refusal == null) {
            ASKED_ABOARD.put(player, new Closed(portal.getUUID(), player.tickCount));
            return null;
        }
        ASKED_ABOARD.remove(player);
        // told by the ship as it reaches the portal (tellAboard), not as it comes near
        close(player, portal, refusal);
        return refusal;
    }

    static boolean within(final int age, final int ticks) {
        return age >= 0 && age <= ticks;
    }

    private static void holdOnFloor(final Entity entity, final Portal floor, final Component message) {
        final Closed held = new Closed(floor.getUUID(), entity.tickCount);
        held.message = message;
        FLOOR_REFUSED.put(entity, held);
        if (entity instanceof final ServerPlayer player) {
            McRemoteProcedureCall.tellClientToInvoke(player, CLIENT + "floorClosedForYou", floor.getUUID());
        }
    }

    /**
     * Why the dimension stack floor {@code floor} (or ceiling: the same, from below) holds {@code entity}, at or past its
     * plane, after its crossing was
     * refused at the crossing itself (our crossing event or NeoForge's travel event, which can't be asked ahead), or
     * null. Without it the floor neither takes nor holds the entity, which would fall into the void. An entity still
     * on the plane {@link #CLOSED_TICKS} after it was refused is trying to cross again, so it is asked again then, not
     * told again: a refusal holds it on, a yes lets it down (and its client is told either way). The client holds the
     * local player while the server said so within {@link #CLIENT_FLOOR_TICKS}.
     */
    @Nullable
    public static Component floorRefusal(final Entity entity, final Portal floor) {
        if (entity.level().isClientSide()) {
            final Closed held = clientFloorClosed;
            return held != null && entity.getUUID().equals(clientPlayer) && held.portal.equals(floor.getUUID())
                && within(entity.tickCount - held.lastNear, CLIENT_FLOOR_TICKS) ? Component.empty() : null;
        }
        if (FLOOR_REFUSED.isEmpty()) {
            return null;
        }
        final Closed held = FLOOR_REFUSED.get(entity);
        if (held == null || !held.portal.equals(floor.getUUID())) {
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
            McRemoteProcedureCall.tellClientToInvoke(player, CLIENT + "floorOpenForYou", floor.getUUID());
        }
        return null;
    }

    /** {@code O_O.allowTeleportingEntity}: false while {@code portal} is closed for {@code entity}. */
    public static boolean allows(final Entity entity, final Portal portal) {
        if (portal instanceof VerticalConnectingPortal) {
            final Closed held = entity.level().isClientSide() ? clientFloorClosed : FLOOR_REFUSED.isEmpty() ? null : FLOOR_REFUSED.get(entity);
            if (held != null && held.portal.equals(portal.getUUID()) && (entity.level().isClientSide()
                ? entity.getUUID().equals(clientPlayer) && within(entity.tickCount - held.lastNear, CLIENT_FLOOR_TICKS)
                : within(entity.tickCount - held.lastNear, CLOSED_TICKS))) {
                return false;
            }
        }
        final Component closedBySet = IPPortalAccessRules.closedBySet(entity, portal);
        if (closedBySet != null) {
            // a stack floor or ceiling tells as the entity reaches it (IPClosedStackFloor), not every few seconds it stays
            if (!entity.level().isClientSide() && !(portal instanceof VerticalConnectingPortal)
                && portal.getBoundingBox().inflate(0.5).intersects(entity.getBoundingBox())) {
                tell(entity, portal.getDestDim(), portal, closedBySet);
            }
            return false;
        }
        final Closed closed;
        if (entity.level().isClientSide()) {
            closed = clientClosed;
            if (closed == null || !entity.getUUID().equals(clientPlayer)) {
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
        final int away = entity.tickCount - closed.lastNear;
        if (away >= 0 && away <= CLOSED_TICKS) {
            return false;
        }
        if (entity.level().isClientSide()) {
            clientClosed = null;
        } else {
            CLOSED.remove(entity);
        }
        return true;
    }

    /** Client: leaving a server or world, whose refusals end with it. */
    static void clearOnClient() {
        clientClosed = null;
        clientFloorClosed = null;
        clientPlayer = null;
    }

    /** Client: the server refused the local player's crossing of {@code portal}. */
    static void closeOnClient(final Entity player, final UUID portal) {
        clientPlayer = player.getUUID();
        clientClosed = new Closed(portal, player.tickCount);
    }

    /** Client: the server holds the local player on the floor {@code floor} (open: lets them down). */
    static void floorOnClient(final Entity player, final UUID floor, final boolean closed) {
        clientPlayer = player.getUUID();
        clientFloorClosed = closed ? new Closed(floor, player.tickCount) : null;
    }

    private static Component dimensionName(final ResourceKey<Level> dimension) {
        final ResourceLocation id = dimension.location();
        return Component.translatableWithFallback("immersive_portals_revamped.dimension." + id.getNamespace() + "." + id.getPath(),
            id.toString());
    }
}
