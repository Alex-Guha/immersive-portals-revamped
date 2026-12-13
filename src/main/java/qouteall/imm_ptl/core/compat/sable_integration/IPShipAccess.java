/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3dc;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.IPRevampedIds;
import qouteall.imm_ptl.core.compat.access.IPPortalAccess;
import qouteall.imm_ptl.core.compat.access.IPPortalAccessMessages;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Access rules for ships ({@link IPShipPortalRules#decide}): a ship uses a portal only if every player aboard may go
 * through it: our rules ({@link IPPortalAccess#rulesRefusal}), then, once the hull is about to reach the portal, our
 * crossing event and NeoForge's travel event ({@link IPPortalAccess#eventRefusalAboard}), so a dimension-lock mod keeps a
 * ship out as it keeps out a player on foot, and a ship that only passes near a portal posts nothing. A ship refused for
 * one of them ignores the portal: no session, it flies through the frame in its own world, as the refused player would walk through it (their
 * client hides the portal). A session already running is kept ({@code IPStraddleController.nearbyPortals} keeps its
 * portal), so a player who boards a ship halfway through is carried. Aboard: seated on the ship (their vehicle in its
 * plot), or standing in or on its hull, up to a jump above it; a player aboard within {@link #STILL_ABOARD_TICKS} stays
 * aboard while near the hull, so jumping or stumbling on deck never lets the ship go without them. With nobody
 * aboard, its crew, the players last aboard, decide ({@link IPShipCrew}).
 */
final class IPShipAccess {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Above the hull [blocks] a player still counts as on it: a jump (1.25) and some. */
    private static final double JUMP_HEIGHT = 2.0;
    /** How long [ticks] a player who was aboard stays aboard while within {@link #NEAR} of the hull. */
    private static final int STILL_ABOARD_TICKS = 40;
    private static final double NEAR = 3.0;
    /** How close [blocks] a hull must come to a portal it is kept out of before those aboard are told. */
    private static final double TOUCH_MARGIN = 0.25;
    /** A ship kept from a portal is logged again after this long [game ticks]. */
    private static final long LOG_AGAIN_TICKS = 100;

    /** A ship a player was last aboard, and when. */
    private record Aboard(UUID ship, int tick) {
    }

    /** Server thread only. */
    private static final Map<ServerPlayer, Aboard> LAST_ABOARD = new WeakHashMap<>();
    /** Server thread only: when each ship refused at a portal was last logged. */
    private static final Map<UUID, Long> LOGGED = new HashMap<>();
    /**
     * Headless test switch ({@code -Dimmersive_portals_revamped.debug.shipsRefusedInto=<dimension>}): every ship is
     * refused at portals into that dimension, as if a player aboard were, since a headless server has no players.
     */
    @Nullable
    private static final String TEST_REFUSED_INTO = IPRevampedIds.property("debug.shipsRefusedInto");

    private IPShipAccess() {
    }

    /**
     * @return whether a player aboard {@code ship} may not go through {@code portal} (and they have been told), or, with
     * nobody aboard, one of its crew ({@link IPShipCrew})
     */
    static boolean refusedAboard(final ServerSubLevel ship, final Portal portal) {
        if (portal.getDestDim() == null || !(ship.getLevel() instanceof final ServerLevel level)) {
            return false;
        }
        if (TEST_REFUSED_INTO != null && TEST_REFUSED_INTO.equals(portal.getDestDim().location().toString())) {
            return true;
        }
        final List<ServerPlayer> aboard = level.players().isEmpty() ? List.of() : aboard(ship, level);
        if (aboard.isEmpty()) {
            return IPShipCrew.keepsOut(ship, portal, level);
        }
        IPShipCrew.boarded(ship, aboard);
        final boolean reaching = reaches(ship, portal);
        for (final ServerPlayer player : aboard) {
            final Component byRules = IPPortalAccess.rulesRefusal(player, portal);
            final Component closed = byRules != null ? byRules : IPPortalAccess.eventRefusalAboard(player, portal, reaching);
            IPShipCrew.asked(ship, player, portal, closed != null, byRules != null);
            if (closed != null) {
                if (reaching) {
                    IPPortalAccessMessages.tellAboard(player, aboard, portal, closed);
                    final long now = level.getGameTime();
                    final Long logged = LOGGED.put(ship.getUniqueId(), now);
                    if (logged == null || !IPPortalAccess.within(now - logged, LOG_AGAIN_TICKS)) {
                        LOGGER.info("[IPAccess] ship {} kept from portal {} into {}: {} aboard may not go ({})", ship.getUniqueId(),
                            portal.getUUID(), portal.getDestDim().location(), player.getName().getString(), closed.getString());
                    }
                }
                return true;
            }
        }
        return false;
    }

    /**
     * Whether {@code ship}'s hull is about to reach {@code portal}: it touches it, or would within the next two ticks at
     * the speed it moved over the last one. The ship is asked about every portal near it (a stack floor's plane spans the
     * world, a few blocks under a superflat world's ground); those aboard are told, and the crossing events posted, only
     * as it gets there, yet before a fast ship has started through.
     */
    private static boolean reaches(final ServerSubLevel ship, final Portal portal) {
        final Vector3dc now = ship.logicalPose().position();
        final Vector3dc before = ship.lastPose().position();
        final AABB hull = IPSableBridge.worldAabb(ship).expandTowards(2.0 * (now.x() - before.x()), 2.0 * (now.y() - before.y()),
            2.0 * (now.z() - before.z()));
        return portal.getBoundingBox().inflate(TOUCH_MARGIN).intersects(hull);
    }

    /** The players aboard {@code ship} now (see the class). */
    static List<ServerPlayer> aboard(final ServerSubLevel ship, final ServerLevel level) {
        final AABB bounds = IPSableBridge.worldAabb(ship);
        final AABB hull = bounds.inflate(1.0).expandTowards(0.0, JUMP_HEIGHT - 1.0, 0.0);
        final AABB near = bounds.inflate(NEAR).expandTowards(0.0, JUMP_HEIGHT, 0.0);
        final SubLevelContainer container = SubLevelContainer.getContainer(level);
        final List<ServerPlayer> aboard = new ArrayList<>(1);
        for (final ServerPlayer player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }
            final Entity vehicle = player.getVehicle();
            if (vehicle != null && isOnShip(container, ship, vehicle) || hull.contains(player.position())) {
                LAST_ABOARD.put(player, new Aboard(ship.getUniqueId(), player.tickCount));
                aboard.add(player);
                continue;
            }
            final Aboard last = LAST_ABOARD.get(player);
            if (last != null && last.ship().equals(ship.getUniqueId())
                && IPPortalAccess.within(player.tickCount - last.tick(), STILL_ABOARD_TICKS) && near.contains(player.position())) {
                aboard.add(player);
            }
        }
        return aboard;
    }

    private static boolean isOnShip(@Nullable final SubLevelContainer container, final ServerSubLevel ship, final Entity vehicle) {
        if (container == null || !IPSableCompatHelper.isPlotSpaceChunk(vehicle.chunkPosition())) {
            return false;
        }
        try {
            return container.getPlot(vehicle.chunkPosition()) == ship.getPlot();
        } catch (final RuntimeException e) {
            return false;
        }
    }
}
