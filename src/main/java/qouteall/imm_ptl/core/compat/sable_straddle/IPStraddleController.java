/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 * The per-portal decisions follow IPSable 0.5.0's SableTransitController by r2smith141 (Apache License 2.0).
 */
package qouteall.imm_ptl.core.compat.sable_straddle;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import iprevamped.api.ShipUse;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.IPPortalLookup;
import qouteall.imm_ptl.core.compat.IPRevampedIds;
import qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortalAnchors;
import qouteall.imm_ptl.core.compat.sable_integration.IPClosedFloorSea;
import qouteall.imm_ptl.core.compat.sable_integration.IPPhysicsStaffHooks;
import qouteall.imm_ptl.core.compat.sable_integration.IPPortalOpening;
import qouteall.imm_ptl.core.compat.sable_integration.IPPymCompat;
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipCrossingHooks;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipJoints;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipPortalRules;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipRagdollGuard;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipRopeCompat;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipThroughPortalSync;
import qouteall.imm_ptl.core.compat.sable_straddle.IPShipCrossingDetector.Direction;
import qouteall.imm_ptl.core.compat.sable_straddle.IPShipCrossingDetector.Phase;
import qouteall.imm_ptl.core.compat.sable_straddle.IPShipCrossingDetector.State;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalExtension;
import qouteall.imm_ptl.core.portal.nether_portal.BreakablePortalEntity;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Runs once per server tick, after every level ticked (the physics of this tick is done: {@code lastPose ->
 * logicalPose} is its segment). For every ship near a teleportable unscaled portal it decides, per portal face:
 * <ul>
 *     <li>STRADDLING (and entered through this face) or about to enter within one segment: open or keep the session;</li>
 *     <li>CROSSED, moving on through the face it entered: hand the ship off to the destination level, at exactly its
 *     pose mapped through the portal and with its velocity mapped too (today's whole-ship move, without arrival
 *     placement: the ship already sits in the destination world physically);</li>
 *     <li>otherwise (backed out, slid out sideways): close the session.</li>
 * </ul>
 * Sessions not confirmed in a tick (portal gone, ship gone or unloaded) are closed at its end.
 */
final class IPStraddleController {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** How far around a ship's swept bounds portals are considered. */
    private static final double PORTAL_QUERY_INFLATION = 4.0;
    /** Physics segments of lookahead for opening a session before first contact. */
    private static final double EARLY_OPEN_SEGMENTS = 1.0;
    /** Ships whose swept bounds are larger than this (in blocks^3) are left alone, as by the one-step crossing. */
    private static final double MAX_SUBLEVEL_VOLUME = 2000000.0;
    /** A session stays open while its ship is less than this far before the plane (opening needs 0.1). */
    private static final double KEEP_DISTANCE = 0.5;
    /** A session stays open at least this many ticks. */
    private static final long MIN_SESSION_TICKS = 10;
    /** After a hand-off failed while loading the ship in the destination, no new attempt for this many ticks. */
    private static final long FAILED_HANDOFF_RETRY_TICKS = 100;
    /** Hand-offs of one ship in one tick after its first, for a ship arriving wholly past the next portal. */
    private static final int MAX_CHAINED_HANDOFFS = 3;
    /** Speed [m/s] a ship whose hand-off was refused is given back towards the plane. */
    private static final double REFUSED_PUSH_BACK_SPEED = 1.0;
    /** How far [blocks] before the plane a ship refused at a scaled portal is held ({@link #holdBeforePlane}). */
    private static final double HOLD_MARGIN = 0.01;
    /**
     * Growth of the portal's opening on each side when deciding whether a ship goes through it: none. A block centre in
     * the frame (a ship pressed against the obsidian, e.g. by the physics staff) must not count as entering; a ship
     * really going through has its block centres at least half a block inside the opening. The clip regions keep their
     * {@link IPStraddleSessions#APERTURE_MARGIN}.
     */
    static final double DETECTION_MARGIN = 0.0;
    /**
     * A ship block pushed this far [blocks] into the portal's frame was driven into it (a hard hit: the physics staff, a
     * fast impact); resting or sliding contact stays far below.
     */
    private static final double FRAME_PRESSED = 0.1;
    /** How far [blocks] a portal must move in a tick before it may have jumped away from a ship ({@link #jumpedAway}). */
    private static final double JUMP_MIN = 0.5;
    /** How far [blocks] around a moved portal's box a ship still counts as meeting it ({@link #jumpedAway}). */
    private static final double JUMP_REACH = 0.5;
    /** A ship block this close [blocks] to the portal's frame touches it. */
    private static final double FRAME_TOUCHING = 0.05;
    /**
     * A ship pressed into the frame has nothing really through the opening while no block reaches this far [blocks] past
     * the plane: the frame's own half before the plane is that deep, so a hit can push blocks no further.
     */
    private static final double FRAME_HELD_DEPTH = 0.5;
    /**
     * A ship whose blocks are this far [blocks] inside the portal's frame for {@value #FRAME_STUCK_TICKS} ticks is stuck
     * in it (a hard hit or a physics staff pull tunnelled a frame block into the hull: every contact then pushes another
     * way and nothing gets it out). It is let through those frame blocks until it is free of them.
     */
    private static final double FRAME_STUCK_DEPTH = 0.25;
    private static final long FRAME_STUCK_TICKS = 10;
    /** Ships deep in a frame, with the tick they got there. */
    private static final Map<UUID, Long> STUCK_SINCE = new HashMap<>();
    /** Ships let through frame blocks, with those blocks (as last sent). */
    private static final Map<UUID, Set<BlockPos>> LET_THROUGH = new HashMap<>();
    /** How far [blocks] around a doorway a rope partner counts as being at it ({@link #partnerPastFace}). */
    private static final double PARTNER_REACH = 32.0;
    /** Diagnostics: last tick a "declined" line was logged per ship and portal. */
    private static final Map<String, Long> DECLINED_LOGGED = new HashMap<>();
    /**
     * How long [ticks] a ship wholly through a portal waits for the ships roped to it before crossing alone. Ships tied
     * only by joints or springs wait as long as those hold.
     */
    private static final long GROUP_WAIT_TICKS = 100;
    /** Extra clip depth [blocks] for a ship waiting for the ships tied to it. */
    private static final double WAITING_EXTRA_DEPTH = 16.0;
    /** Test switch: {@code -Dimmersive_portals_revamped.debug.refuseHandoff=true} refuses every straddle hand-off. */
    private static final boolean DEBUG_REFUSE_HANDOFF = IPRevampedIds.flag("debug.refuseHandoff");

    /**
     * @param dest the destination, or null for the portal's: a session whose portal is gone is handed off by its own
     *             ({@link #portalGone})
     * @param map  the map into it, or null for the portal's
     */
    private record Handoff(ServerSubLevel ship, ServerLevel level, Portal portal, @Nullable ServerLevel dest,
                           @Nullable IPPortalSimilarity map) {
        Handoff(final ServerSubLevel ship, final ServerLevel level, final Portal portal) {
            this(ship, level, portal, null, null);
        }

        /** The level the ship is handed off to: {@link #dest}, else the portal's destination (null when not loaded). */
        @Nullable
        ServerLevel destLevel(final MinecraftServer server) {
            return dest != null ? dest : server.getLevel(portal.getDestDim());
        }
    }

    /** A ship handed off this tick, as its new sub-level in the destination. */
    private record Arrival(ServerLevel level, ServerSubLevel ship) {
    }

    /** The last refused or failed hand-off of a ship: through which portal, why, and the first tick to try again. */
    private record Refusal(UUID portal, String reason, long retryTick) {
    }

    private static final Map<UUID, Refusal> REFUSALS = new HashMap<>();
    /** Ships wholly through a portal waiting for the ships tied to them, with the tick they started waiting. */
    private static final Map<UUID, Long> WAITING_SINCE = new HashMap<>();

    private IPStraddleController() {
    }

    /** A server starts: refusals hold its tick counts. */
    static void reset() {
        REFUSALS.clear();
        DECLINED_LOGGED.clear();
        WAITING_SINCE.clear();
        STUCK_SINCE.clear();
        LET_THROUGH.clear();
        SAVED_PORTAL_MISSING_SINCE.clear();
        IPStraddleLoadHold.reset();
    }

    /** Straddling switched off: ships let through frame blocks collide with them again. */
    static void releaseFrames(final MinecraftServer server) {
        for (final ServerLevel level : server.getAllLevels()) {
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            for (final ServerSubLevel ship : container.getAllSubLevels()) {
                if (LET_THROUGH.remove(ship.getUniqueId()) != null) {
                    IPStraddleSessions.setGhosts(ship, level, List.of());
                    IPPortalRims.setLetThrough(ship, false);
                }
            }
        }
        LET_THROUGH.clear();
        STUCK_SINCE.clear();
    }

    static void tick(final MinecraftServer server, final long tick) {
        IPStraddleCompanions.beginTick(tick);
        GONE_THIS_TICK.clear();
        final Set<IPStraddleSessions.Key> seen = new HashSet<>();
        final Set<UUID> live = new HashSet<>();
        final List<Handoff> handoffs = new ArrayList<>();

        // every ship's segment first: a ship is judged against a portal mounted on another ship relative to that
        // carrier's segment of the same tick (IPShipCrossingDetector)
        for (final ServerLevel level : server.getAllLevels()) {
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container != null) {
                for (final ServerSubLevel ship : container.getAllSubLevels()) {
                    if (!ship.isRemoved()) {
                        IPShipCrossingDetector.capture(ship);
                    }
                }
            }
        }
        // sessions whose portal was removed, turned off or sent elsewhere: settled before the ships are looked at. A ship
        // that finishes its crossing through such a portal is not looked at again this tick (its other sessions stay
        // until its hand-off closes them); one that stays is, as any ship, but without that portal, so its sessions at
        // other portals go on
        final Set<UUID> handedOff = new HashSet<>();
        final List<IPStraddleSessions.Session> sessions = new ArrayList<>();
        IPStraddleSessions.forEach(sessions::add);
        for (final IPStraddleSessions.Session session : sessions) {
            IPStraddleSessions.followPortal(session);
            final String gone = goneReason(session);
            if (gone != null && !session.ship.isRemoved()) {
                if (portalGone(session, gone, handoffs)) {
                    handedOff.add(session.ship.getUniqueId());
                } else {
                    GONE_THIS_TICK.computeIfAbsent(session.ship.getUniqueId(), id -> new HashSet<>()).add(session.portal.getUUID());
                }
            }
        }
        if (!handedOff.isEmpty()) {
            IPStraddleSessions.forEach(session -> {
                if (handedOff.contains(session.ship.getUniqueId())) {
                    seen.add(session.key);
                }
            });
        }
        for (final ServerLevel level : server.getAllLevels()) {
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            for (final ServerSubLevel ship : List.copyOf(container.getAllSubLevels())) {
                if (ship.isRemoved()) {
                    continue;
                }
                live.add(ship.getUniqueId());
                if (handedOff.contains(ship.getUniqueId())) {
                    continue;
                }
                try {
                    considerShip(level, ship, tick, seen, handoffs, 0);
                } catch (final Throwable e) {
                    LOGGER.warn("[IPStraddle] ship {} failed", ship.getUniqueId(), e);
                }
            }
        }
        GONE_THIS_TICK.clear();

        IPStraddleLoadHold.tick(server, tick);
        for (final IPStraddleSessions.Key key : IPStraddleSessions.keys()) {
            if (!seen.contains(key)) {
                IPStraddleSessions.close(key, live.contains(key.ship()) ? "away from the portal" : IPStraddleSessions.SHIP_GONE);
            }
        }
        IPShipCrossingDetector.retain(live);
        REFUSALS.keySet().retainAll(live);
        STUCK_SINCE.keySet().retainAll(live);
        LET_THROUGH.keySet().retainAll(live);
        IPStraddleSessions.retainGhosts(live);
        IPPortalRims.retainLetThrough(live);
        IPPortalRims.tick(tick);

        WAITING_SINCE.keySet().retainAll(handoffs.stream().map(h -> h.ship().getUniqueId()).collect(Collectors.toSet()));
        List<Arrival> arrivals = handOffAll(server, handoffs, tick);
        // A ship just handed off takes its first physics step in the destination before the next detection. A fast one
        // reaches the next portal in that step (portals stacked a few blocks apart, a loop) and, with no session for it
        // yet, hits what is behind that portal and stops dead. Judged now, it meets that portal with its session open;
        // one that arrived wholly past it already (a tick's travel longer than the gap) is handed on through it now, as
        // its image would otherwise hit what is behind the portal after that one.
        for (int hop = 1; !arrivals.isEmpty(); hop++) {
            final List<Handoff> chained = new ArrayList<>();
            for (final Arrival arrival : arrivals) {
                if (arrival.ship().isRemoved()) {
                    continue;
                }
                try {
                    considerShip(arrival.level(), arrival.ship(), tick, new HashSet<>(), chained, hop);
                } catch (final Throwable e) {
                    LOGGER.warn("[IPStraddle] ship {} failed on arrival", arrival.ship().getUniqueId(), e);
                }
            }
            arrivals = chained.isEmpty() ? List.of() : handOffAll(server, chained, tick);
        }
    }

    /**
     * Hands off the ships wholly through a portal this tick. Ships tied together by ropes, joints or springs ({@link
     * #crossingGroup}) cross as a group, in the same tick, with their ropes; their joints' owners rebuild the joints in
     * the destination. A ship whose group is not all through the same portal yet waits in its session (physically in
     * the destination already). In a group with ropes it waits up to {@value #GROUP_WAIT_TICKS} ticks, then crosses alone,
     * its ropes and springs to the others broken (a roped ship can drift a rope's length past the plane, beyond its
     * session's reach). A ship tied only by joints or springs waits as long as they hold: its partners keep it within
     * reach of the plane, and the group sits in the portal like one straddling ship. Joints to the ship carrying the portal
     * do not count ({@link #crossingGroup}): it never goes through its own portal.
     */
    private static List<Arrival> handOffAll(final MinecraftServer server, final List<Handoff> handoffs, final long tick) {
        final List<Arrival> arrivals = new ArrayList<>();
        final Map<UUID, Handoff> ready = new HashMap<>();
        for (final Handoff handoff : handoffs) {
            ready.put(handoff.ship().getUniqueId(), handoff);
        }
        final Set<UUID> done = new HashSet<>();
        for (final Handoff handoff : handoffs) {
            final UUID shipId = handoff.ship().getUniqueId();
            if (done.contains(shipId)) {
                continue;
            }
            final boolean[] roped = {false};
            Set<UUID> group = crossingGroup(handoff.level(), handoff.ship(), handoff.portal(), roped);
            Map<UUID, Handoff> members = group.size() > 1 ? groupHandoffs(group, handoff, ready, tick) : Map.of(shipId, handoff);
            if (members == null) {
                final long since = WAITING_SINCE.computeIfAbsent(shipId, id -> tick);
                if (!roped[0] || tick - since < GROUP_WAIT_TICKS) {
                    if (since == tick) {
                        LOGGER.info("[IPStraddle] ship {} is through portal {}; waiting for the {} other ship(s) tied to it ({})",
                                shipId, handoff.portal().getUUID(), group.size() - 1,
                                roped[0] ? "roped: up to " + GROUP_WAIT_TICKS + " ticks" : "jointed: while the joints hold");
                    }
                    waitForGroup(handoff, group, tick);
                    done.add(shipId);
                    continue;
                }
                LOGGER.info("[IPStraddle] ship {} waited {} ticks for the ships tied to it; crossing alone (its ropes and springs to them break, its joints to them come apart)",
                        shipId, tick - since);
                group = Set.of(shipId);
                members = Map.of(shipId, handoff);
            }
            final Map<UUID, BlockPos> shifts = new HashMap<>();
            ServerLevel dest = null;
            // a ragdolled player rides a seat in the torso's plot: off it while the parts move, back on it after
            final List<IPShipRagdollGuard.Seated> ragdollRiders = IPShipRagdollGuard.unseatForHandoff(handoff.level(), group);
            for (final UUID member : group) {
                final Handoff memberHandoff = members.get(member);
                done.add(member);
                WAITING_SINCE.remove(member);
                try {
                    final IPSableBridge.Moved moved = handOff(server, memberHandoff, group);
                    if (moved != null) {
                        shifts.put(member, moved.shift());
                        dest = moved.sub().getLevel();
                        arrivals.add(new Arrival(dest, moved.sub()));
                    }
                } catch (final Throwable e) {
                    LOGGER.error("[IPStraddle] hand-off of ship {} failed", member, e);
                }
            }
            if (dest != null) {
                IPShipJoints.shiftLoadedJoints(dest, shifts);
            }
            IPShipRagdollGuard.afterHandoff(handoff.level(), dest, shifts.keySet(), ragdollRiders, handoff.portal());
            if (group.size() > 1 && dest != null) {
                IPShipRopeCompat.shiftLoadedAnchors(dest, shifts);
                LOGGER.info("[IPStraddle] {} ships tied together crossed as one group", shifts.size());
            }
            // other mods' hook once per crossing, after our own fixes, failed members included
            final ServerLevel to = dest != null ? dest : handoff.destLevel(server);
            if (to != null) {
                IPShipCrossingHooks.afterMoved(handoff.level(), to, shifts, group);
            }
        }
        return arrivals;
    }

    /**
     * @return the ships of {@code level} that cross {@code portal} together with {@code ship}: tied to it by ropes, by
     * joints between ships (swivel bearings, docking connectors) or by anything else Sable counts as connecting them
     * (springs), directly or through other ships, including {@code ship}. A joint or connection to a ship carrying
     * {@code portal}, at either end, does not count, and a carrier's own ties are not followed: a carrier never goes
     * through its own portal, so a ship joined to it would wait for it for good. A joint that can hold a ship wholly past
     * its carrier's portal moves with it (a train's bogie on the track's image there), and its owner rebuilds it on the
     * far side. Ropes count as before (a rope group is taken whole, a carrier in it too): a ship roped to a carrier waits
     * its {@value #GROUP_WAIT_TICKS} ticks, and keeps the rope if it swings back out.
     */
    static Set<UUID> crossingGroup(final ServerLevel level, final ServerSubLevel ship, final Portal portal) {
        return crossingGroup(level, ship, portal, null);
    }

    /** @param roped if not null, its element is set when ships of the group are tied by a rope */
    private static Set<UUID> crossingGroup(final ServerLevel level, final ServerSubLevel ship, final Portal portal,
                                           @Nullable final boolean[] roped) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        final Set<UUID> carriers = IPShipPortalAnchors.carriersOf(portal);
        final Set<UUID> group = new HashSet<>();
        final Set<UUID> inRopeGroup = new HashSet<>();
        final Deque<ServerSubLevel> queue = new ArrayDeque<>();
        group.add(ship.getUniqueId());
        queue.add(ship);
        while (!queue.isEmpty()) {
            final ServerSubLevel member = queue.poll();
            final Set<UUID> tied = new HashSet<>(IPShipJoints.partners(member));
            final Set<UUID> connected = IPShipJoints.connected(member);
            tied.removeAll(carriers);
            connected.removeAll(carriers);
            if (!inRopeGroup.contains(member.getUniqueId())) {
                // a rope group is closed: its other members need no lookup of their own
                final Set<UUID> ropeGroup = IPShipRopeCompat.ropeGroup(level, member);
                inRopeGroup.addAll(ropeGroup);
                tied.addAll(ropeGroup);
                if (roped != null && ropeGroup.size() > 1) {
                    roped[0] = true;
                }
            }
            tied.addAll(connected);
            for (final UUID id : tied) {
                if (group.add(id) && !carriers.contains(id) && container != null
                        && container.getSubLevel(id) instanceof final ServerSubLevel next && !next.isRemoved()) {
                    queue.add(next);
                }
            }
        }
        return group;
    }

    /**
     * Diagnostics (debug level, at most once a second per ship and portal): a ship near a portal is not considered.
     */
    private static void skipped(final ServerSubLevel ship, final Portal portal, final String reason) {
        declined(ship, portal, IPShipCrossingDetector.State.EMPTY, reason);
    }

    /**
     * Diagnostics (debug level, at most once a second per ship and portal): why a ship at a portal plane does not start
     * or continue crossing it.
     */
    private static void declined(final ServerSubLevel ship, final Portal portal, final State state, final String reason) {
        if (!LOGGER.isDebugEnabled()) {
            return;
        }
        final long now = System.currentTimeMillis();
        final String key = ship.getUniqueId() + " " + portal.getUUID();
        final Long last = DECLINED_LOGGED.get(key);
        if (last != null && now - last < 1000L) {
            return;
        }
        DECLINED_LOGGED.put(key, now);
        if (DECLINED_LOGGED.size() > 1024) {
            DECLINED_LOGGED.clear();
        }
        LOGGER.debug("[IPStraddle] ship {} at portal {} (facing {}) not crossing: {} [phase {}, swept through opening {}, entry {}, moving {}, nearest-to-far distance {}]",
                ship.getUniqueId(), portal.getUUID(), portal.getNormal(), reason, state.phase(), state.sweptThroughAperture(),
                state.sweptDirection(), state.currentDirection(), String.format("%.2f", state.maxDistance()));
    }

    /**
     * Whether a ship tied to {@code ship} is already on the far side of {@code portal}'s plane (its centre past it)
     * without crossing through that face itself: then {@code ship} must not start crossing it, it would be taken away
     * from it (a partner that went through the face first, and waits or straddles there, does not count). This happens
     * when a ship passed
     * the plane outside the opening (a balloon over the frame of the portal its hull goes through) and is pulled back:
     * its edge sweeps through the opening's margin the other way, which reads as entering the opposite face.
     * <p>
     * A partner straddling this face inside the opening without a session does not count either: it is passing through
     * this doorway ahead of {@code ship}, refused a session of its own (a walker's leading legs, their feet's cells in
     * the floor at the opening's bottom edge, read as pressed into the frame). Counting it kept the walker's body from
     * ever entering: it walked through the doorway in its own world.
     *
     * @param normal the face's source-to-destination normal
     */
    private static boolean partnerPastFace(final ServerLevel level, final ServerSubLevel ship, final Portal portal, final Vec3 normal,
                                           final long tick) {
        final Set<UUID> group = crossingGroup(level, ship, portal);
        if (group.size() < 2) {
            return false;
        }
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return false;
        }
        final Vec3 origin = portal.getOriginPos();
        for (final UUID member : group) {
            if (member.equals(ship.getUniqueId()) || !(container.getSubLevel(member) instanceof final ServerSubLevel partner)) {
                continue;
            }
            final Vector3dc position = partner.logicalPose().position();
            final Vec3 offset = new Vec3(position.x(), position.y(), position.z()).subtract(origin);
            final double depth = offset.dot(normal);
            // only past the doorway itself (behind the opening, within reach of a rope), not anywhere past its infinite plane
            if (depth > 0.0 && depth <= PARTNER_REACH
                    && Math.abs(offset.dot(portal.getAxisW())) <= portal.getWidth() * 0.5 + PARTNER_REACH
                    && Math.abs(offset.dot(portal.getAxisH())) <= portal.getHeight() * 0.5 + PARTNER_REACH
                    && !crossingThrough(member, portal) && !inDoorway(partner, portal, normal, tick)) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code ship} straddles {@code portal}'s plane inside its opening now (blocks on both sides of it). */
    private static boolean inDoorway(final ServerSubLevel ship, final Portal portal, final Vec3 normal, final long tick) {
        final List<BlockPos> blocks = IPShipCrossingDetector.blocks(ship, tick);
        return IPShipCrossingDetector.evaluate(ship, blocks, portal, normal, DETECTION_MARGIN).phase() == Phase.STRADDLING
                && IPShipCrossingDetector.straddlesInsideAperture(ship, blocks, portal, normal, DETECTION_MARGIN, false);
    }

    /**
     * Whether a ship tied to {@code ship} has a session on another face of {@code portal}'s doorway (the opposite face):
     * a group crosses one doorway one way. A ship that went past the plane outside the opening (over the frame) and
     * swings back through the opening's edge would otherwise enter the opposite face while its partner crosses this one.
     */
    private static boolean partnerCrossesOtherFace(final ServerLevel level, final ServerSubLevel ship, final Portal portal) {
        final Set<UUID> group = crossingGroup(level, ship, portal);
        if (group.size() < 2) {
            return false;
        }
        final boolean[] found = {false};
        IPStraddleSessions.forEach(session -> {
            if (!session.key.ship().equals(ship.getUniqueId()) && group.contains(session.key.ship())
                    && session.portal.getOriginPos().distanceToSqr(portal.getOriginPos()) < 1.0e-6
                    && session.portal.getNormal().dot(portal.getNormal()) < -0.999) {
                found[0] = true;
            }
        });
        return found[0];
    }

    /**
     * Whether a ship tied to {@code ship} straddles {@code portal} (has a session on its passage), {@code ship}'s centre
     * is past the plane or within {@value #PARTNER_REACH} of it, beside the opening within that reach, and the portal
     * is not mounted on a ship: {@code ship} then crosses with it, and is drawn as straddling meanwhile
     * ({@link IPStraddleCompanions}).
     *
     * @param normal the face's source-to-destination normal
     */
    private static boolean tiedToShipThrough(final ServerLevel level, final ServerSubLevel ship, final Portal portal, final Vec3 normal) {
        if (IPShipPortalAnchors.mountFor(portal) != null) {
            return false;
        }
        final Vector3dc position = ship.logicalPose().position();
        final Vec3 offset = new Vec3(position.x(), position.y(), position.z()).subtract(portal.getOriginPos());
        if (offset.dot(normal) < -PARTNER_REACH
                || Math.abs(offset.dot(portal.getAxisW())) > portal.getWidth() * 0.5 + PARTNER_REACH
                || Math.abs(offset.dot(portal.getAxisH())) > portal.getHeight() * 0.5 + PARTNER_REACH) {
            return false;
        }
        final Set<UUID> group = crossingGroup(level, ship, portal);
        for (final UUID member : group) {
            if (!member.equals(ship.getUniqueId()) && crossingThrough(member, portal)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Draws {@code ship}, which has no session on {@code portal}, as straddling it ({@link IPStraddleCompanions}) when it
     * is past the plane and tied to a ship crossing it ({@link #tiedToShipThrough}): beside the opening, or inside it but
     * refused a session (a walker's legs whose feet read as pressed into the frame at the opening's bottom edge).
     *
     * @return whether it is drawn so
     */
    private static boolean drawnAlong(final ServerLevel level, final ServerSubLevel ship, final Portal portal, final Vec3 normal,
                                      final State state, final long tick) {
        if ((state.phase() != Phase.STRADDLING && state.phase() != Phase.CROSSED) || !tiedToShipThrough(level, ship, portal, normal)) {
            return false;
        }
        IPStraddleCompanions.mark(ship, portal, level, normal, tick);
        return true;
    }

    /** Whether ship {@code shipId} has a session on {@code portal} or another entity of the same passage. */
    private static boolean crossingThrough(final UUID shipId, final Portal portal) {
        final boolean[] found = {false};
        IPStraddleSessions.forEach(session -> {
            if (session.key.ship().equals(shipId) && samePassage(session.portal, portal)) {
                found[0] = true;
            }
        });
        return found[0];
    }

    /**
     * The hand-offs of every ship of {@code group} through {@code leader}'s portal, or null when the group is not ready:
     * each member must be wholly through the same passage this tick, or wholly past its plane (a balloon that went over
     * the frame of the portal its hull went through: it crosses with the group, keeping its place relative to the
     * portal, instead of breaking its ropes), and movable to the destination.
     */
    private static @Nullable Map<UUID, Handoff> groupHandoffs(final Set<UUID> group, final Handoff leader,
                                                             final Map<UUID, Handoff> ready, final long tick) {
        final ServerLevel dest = leader.level().getServer().getLevel(leader.portal().getDestDim());
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(leader.level());
        if (dest == null || container == null) {
            return null;
        }
        final Map<UUID, Handoff> members = new HashMap<>();
        for (final UUID member : group) {
            Handoff memberHandoff = ready.get(member);
            if (memberHandoff == null || !samePassage(memberHandoff.portal(), leader.portal())) {
                if (!(container.getSubLevel(member) instanceof final ServerSubLevel ship) || ship.isRemoved()) {
                    return null;
                }
                final State state = IPShipCrossingDetector.evaluate(ship, IPShipCrossingDetector.blocks(ship, tick), leader.portal(),
                        leader.portal().getNormal().scale(-1.0), DETECTION_MARGIN);
                if (state.phase() != Phase.CROSSED) {
                    return null;
                }
                memberHandoff = new Handoff(ship, leader.level(), leader.portal());
                LOGGER.info("[IPStraddle] ship {} is past portal {} outside its opening; it crosses with the ships tied to it",
                        member, leader.portal().getUUID());
            }
            if (IPSableBridge.whyNotMovable(memberHandoff.ship(), memberHandoff.level(), dest) != null) {
                return null;
            }
            members.put(member, memberHandoff);
        }
        return members;
    }

    /**
     * Whether two portals take ships to the same place the same way: the same portal, or another entity of the same
     * doorway face (IP may create several) with the same destination and map.
     */
    private static boolean samePassage(final Portal a, final Portal b) {
        return a.getUUID().equals(b.getUUID())
                || (a.getDestDim().equals(b.getDestDim()) && IPPortalSimilarity.forShips(a).sameAs(IPPortalSimilarity.forShips(b))
                && a.getNormal().dot(b.getNormal()) > 0.999 && a.getOriginPos().distanceToSqr(b.getOriginPos()) < 1.0e-6);
    }

    /**
     * A ship waiting for the ships tied to it keeps its session, with clip regions reaching further past the plane: as
     * far as the rest of its group can push it, the other members' sizes plus how far their ties reach (a mod's
     * {@code tieReach}), so a long coupled train whose front waits through the portal never meets what is behind it in
     * its own world; at least {@value #WAITING_EXTRA_DEPTH} blocks, or a spring's snapping distance.
     */
    private static void waitForGroup(final Handoff handoff, final Set<UUID> group, final long tick) {
        final Vec3 normal = handoff.portal().getNormal().scale(-1.0);
        if (IPStraddleSessions.openOrRefresh(handoff.ship(), handoff.portal(), handoff.level(), normal, tick)) {
            IPStraddleSessions.setExtraDepth(new IPStraddleSessions.Key(handoff.ship().getUniqueId(), handoff.portal().getUUID()),
                    Math.max(Math.max(WAITING_EXTRA_DEPTH, IPShipJoints.springReach(handoff.ship())), groupReach(handoff, group)));
        }
    }

    /** How far [blocks] the other ships of {@code group} reach: their plot diagonals and tie reaches, summed. */
    private static double groupReach(final Handoff handoff, final Set<UUID> group) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(handoff.level());
        if (container == null) {
            return 0.0;
        }
        double reach = 0.0;
        for (final UUID member : group) {
            if (member.equals(handoff.ship().getUniqueId()) || !(container.getSubLevel(member) instanceof final ServerSubLevel ship)) {
                continue;
            }
            reach += IPStraddleSessions.worldDiagonal(ship) + IPShipCrossingHooks.tieReach(ship);
        }
        return reach;
    }

    /** A ship Pym is resizing: no sessions, no frame let through (it may be resized mid-straddle). */
    private static void leaveResizing(final ServerLevel level, final ServerSubLevel ship) {
        for (final IPStraddleSessions.Key key : IPStraddleSessions.keys()) {
            if (key.ship().equals(ship.getUniqueId())) {
                IPStraddleSessions.close(key, "being resized by Pym, crosses in one step");
            }
        }
        if (LET_THROUGH.remove(ship.getUniqueId()) != null) {
            IPStraddleSessions.setGhosts(ship, level, List.of());
            IPPortalRims.setLetThrough(ship, false);
        }
        STUCK_SINCE.remove(ship.getUniqueId());
    }

    private static void holdWhileResizing(final ServerLevel level, final ServerSubLevel ship, final long tick,
                                          final Set<IPStraddleSessions.Key> seen) {
        for (final IPStraddleSessions.Key key : IPStraddleSessions.keys()) {
            if (!key.ship().equals(ship.getUniqueId())) {
                continue;
            }
            final IPStraddleSessions.Session session = IPStraddleSessions.get(key);
            if (session != null && !session.portal.isRemoved()
                    && IPStraddleSessions.openOrRefresh(ship, session.portal, level, session.portal.getNormal().scale(-1.0), tick)) {
                seen.add(key);
            }
        }
    }

    /**
     * @param arrivalHop 0, or how many times the ship was handed off this tick (it is judged at its arrival pose,
     *                   before its first step there). It may arrive just short of another plane, within the touching
     *                   band, where no look-ahead of an approach saw it coming: it is predicted from there too. Handed
     *                   off more than {@value #MAX_CHAINED_HANDOFFS} times, a ship wholly through a portal gets a session
     *                   there instead of another hand-off (the next tick hands it off).
     */
    private static void considerShip(final ServerLevel level, final ServerSubLevel ship, final long tick,
                                     final Set<IPStraddleSessions.Key> seen, final List<Handoff> handoffs,
                                     final int arrivalHop) {
        final boolean openOnly = arrivalHop > MAX_CHAINED_HANDOFFS;
        if (ship.getPlot().getBoundingBox() == BoundingBox3i.EMPTY || IPShipPortalRules.ignoresEveryPortal(ship)) {
            // a worn Pocket hat's body is pinned under the world, a detached build has none: neither can straddle
            return;
        }
        if (IPPymCompat.isResizing(ship)) {
            if (IPStraddleSessions.anyOfShip(ship.getUniqueId())) {
                // resized while straddling: the sessions follow it (the image reads the ship's cells by its id and takes
                // its bounds, update_collider_aabb; the far half is drawn at the pose's scale), and it is handed off
                // only once the size has settled, so no resize at the hand-off runs over Pym's. Closing them left the
                // ship in its own world across the portal, never to straddle again without leaving it
                holdWhileResizing(level, ship, tick, seen);
                return;
            }
            // not straddling: kept out of portals until it settles, crossing in one step (IPShipPortalTraversalImpl)
            leaveResizing(level, ship);
            return;
        }
        final AABB swept = IPShipCrossingDetector.sweptBounds(ship);
        if (swept == null) {
            return;
        }
        // for opening only: a big ship tilting mid-crossing must not lose the sessions it has
        final boolean tooLarge = swept.getXsize() * swept.getYsize() * swept.getZsize() > MAX_SUBLEVEL_VOLUME
                && !IPStraddleSessions.anyOfShip(ship.getUniqueId());

        final List<Portal> nearby = nearbyPortals(level, ship, swept.inflate(PORTAL_QUERY_INFLATION));
        if (!tooLarge && (!nearby.isEmpty() || LET_THROUGH.containsKey(ship.getUniqueId()))) {
            letThroughFrameIfStuck(level, ship, IPShipCrossingDetector.blocks(ship, tick), nearby, tick);
        }
        final IPStraddleSavedSessions saved = IPStraddleSavedSessions.of(level.getServer());
        forgetSavedPortalsAway(saved, ship.getUniqueId(), nearby, tick);
        if (nearby.isEmpty()) {
            return;
        }
        for (final Portal portal : nearby) {
            IPPortalRims.need(level, portal, tick);
        }
        if (tooLarge) {
            skipped(ship, nearby.get(0), "its swept bounds are larger than " + (long) MAX_SUBLEVEL_VOLUME + " blocks^3 (" + swept + ")");
            return;
        }
        final List<BlockPos> blocks = IPShipCrossingDetector.blocks(ship, tick);
        if (blocks.isEmpty()) {
            skipped(ship, nearby.get(0), "no blocks were read from its plot (" + ship.getPlot().getLoadedChunks().size() + " loaded plot chunks, bounds "
                    + ship.getPlot().getBoundingBox() + ")");
        }

        for (final Portal portal : nearby) {
            if (!isCanonicalFace(portal, nearby)) {
                skipped(ship, portal, "this portal entity duplicates another one of the same face (the other is used)");
                continue;
            }
            final IPStraddleSessions.Key key = new IPStraddleSessions.Key(ship.getUniqueId(), portal.getUUID());
            final boolean haveSession = IPStraddleSessions.has(key);
            final Vec3 normal = portal.getNormal().scale(-1.0);
            final State state = IPShipCrossingDetector.evaluate(ship, blocks, portal, normal, DETECTION_MARGIN);
            // the face this ship straddled when it was saved or unloaded: its session comes back on that face, with no
            // direction needed (a ship that just loaded has none), and the doorway's other face does not get one
            boolean restored = !haveSession && saved.has(ship.getUniqueId(), portal.getUUID());
            if (restored && (state.phase() != Phase.STRADDLING
                    || !IPShipCrossingDetector.straddlesInsideAperture(ship, blocks, portal, normal, DETECTION_MARGIN, false))) {
                saved.remove(ship.getUniqueId(), portal.getUUID());
                restored = false;
            }
            if (!haveSession && !restored) {
                final Portal savedTwin = oppositeFace(portal, nearby);
                if (savedTwin != null && saved.has(ship.getUniqueId(), savedTwin.getUUID()) && !hasSession(ship, savedTwin)) {
                    declined(ship, portal, state, "the opposite face had its session when it was saved");
                    continue;
                }
            }

            // Opening one segment early is neutral for a ship still in front of the plane (the clip regions only
            // remove contacts past it) and lets a fast ship meet an already open doorway: also within 0.1 of the plane
            // (STRADDLING) while no block is past it yet. There a doorway with two faces would otherwise wait for a block
            // centre to sweep through before giving it this face, one tick after a fast ship has met what lies behind
            // the plane (a floor under a floor portal stopped it dead).
            // Not for a ship about to hit the frame: a ship wider than the opening (its middle headed into it) would open
            // a session that its rest against the frame keeps for good.
            final boolean predicted = !haveSession && (state.phase() == Phase.APPROACHING
                    || (state.phase() == Phase.STRADDLING && state.maxDistance() < 0.0))
                    && IPShipCrossingDetector.willEnter(ship, blocks, portal, normal, DETECTION_MARGIN, EARLY_OPEN_SEGMENTS)
                    && IPShipCrossingDetector.frameContactAhead(level, ship, blocks, portal, normal, EARLY_OPEN_SEGMENTS) < -FRAME_TOUCHING;
            // a ship held at a closed stack floor or ceiling sits partly past its plane: let go, it goes on (IPClosedFloorSea)
            final boolean heldAtFloor = !haveSession && state.phase() == Phase.STRADDLING
                    && IPClosedFloorSea.wasHeld(level, ship, portal);
            // a session that is open, restored or let go at a floor is kept by the usual tests; a new one opens for a ship
            // swept into the opening, at a round opening only for one with a block that fits the circle whole
            // (straddlesInsideAperture)
            final boolean kept = haveSession || restored || heldAtFloor;
            final boolean straddling = (state.phase() == Phase.STRADDLING && (kept || (state.sweptThroughAperture()
                    && (IPPortalOpening.of(portal).isRectangle()
                    || IPShipCrossingDetector.straddlesInsideAperture(ship, blocks, portal, normal, DETECTION_MARGIN, true)))))
                    || predicted;

            if (haveSession && state.phase() == Phase.STRADDLING
                    && !IPShipCrossingDetector.straddlesInsideAperture(ship, blocks, portal, normal, DETECTION_MARGIN, false)) {
                // it slid along the plane out of the opening: the part past the plane is beside the portal, in its own world
                IPStraddleSessions.close(key, "left the opening");
                IPShipCrossingDetector.forget(ship.getUniqueId());
                continue;
            }
            if (state.phase() == Phase.STRADDLING && (haveSession ? state.maxDistance() < FRAME_HELD_DEPTH : straddling)
                    && !LET_THROUGH.containsKey(ship.getUniqueId())
                    && IPShipCrossingDetector.frameContact(level, ship, blocks, portal, normal) >= FRAME_PRESSED) {
                // A hard hit on the frame pushed blocks in front of the opening up to the plane: the frame holds the ship,
                // nothing is through (not while it is let through the frame: then the frame holds nothing). With a
                // session the clip regions would leave the frame's inner half past the plane without collision, and the
                // ship drawn cut at the plane.
                if (haveSession) {
                    IPStraddleSessions.close(key, "held by the portal's frame");
                    IPShipCrossingDetector.forget(ship.getUniqueId());
                } else {
                    declined(ship, portal, state, "it is pressed into the portal's frame");
                    drawnAlong(level, ship, portal, normal, state, tick);
                }
                continue;
            }
            if (!haveSession && !straddling && !state.sweptThroughAperture() && drawnAlong(level, ship, portal, normal, state, tick)) {
                // past the plane beside the opening (legs of a walker wider than the portal)
                continue;
            }
            if (!haveSession && state.phase() == Phase.STRADDLING && !straddling) {
                declined(ship, portal, state, "no block centre has moved through the opening yet");
            }
            if (straddling) {
                final Portal twin = oppositeFace(portal, nearby);
                if (!ownsFace(twin, state, haveSession || restored, predicted)) {
                    declined(ship, portal, state, "the opposite face owns the doorway (entry direction " + state.sweptDirection() + ")");
                    drawnAlong(level, ship, portal, normal, state, tick);
                    continue;
                }
                if (!haveSession && partnerPastFace(level, ship, portal, normal, tick)) {
                    declined(ship, portal, state, "a ship tied to it is already past this face without crossing it");
                    drawnAlong(level, ship, portal, normal, state, tick);
                    continue;
                }
                if (!haveSession && partnerCrossesOtherFace(level, ship, portal)) {
                    declined(ship, portal, state, "a ship tied to it crosses the opposite face of this doorway");
                    drawnAlong(level, ship, portal, normal, state, tick);
                    continue;
                }
                final String scaledRefusal = haveSession ? null : whyNotThroughScaled(level, ship, portal);
                if (scaledRefusal != null) {
                    // it would come out another size: held before the plane before anything of it is drawn resized past it
                    refusedScaled(ship, portal, scaledRefusal);
                    holdBeforePlane(ship, portal, normal, state.maxDistance());
                    continue;
                }
                final boolean twinHasSession = twin != null && hasSession(ship, twin);
                if (twinHasSession) {
                    declined(ship, portal, state, "it has a session on the opposite face");
                    if (haveSession) {
                        // one session per doorway; cannot normally happen
                        IPStraddleSessions.close(key, "the opposite face of the doorway has a session");
                    }
                    continue;
                }
                if (restored) {
                    LOGGER.info("[IPStraddle] ship {} loaded through portal {}: reopening the session it had", ship.getUniqueId(), portal.getUUID());
                    IPStraddleLoadHold.hold(ship, tick);
                }
                if (IPStraddleSessions.openOrRefresh(ship, portal, level, normal, tick)) {
                    seen.add(key);
                }
                continue;
            }

            final boolean throughOwnedFace = haveSession
                    ? state.currentDirection() != Direction.TOWARD_SOURCE
                    : state.startedBeforePlane() && state.sweptThroughAperture() && state.sweptDirection() == Direction.TOWARD_DESTINATION;
            if (state.phase() == Phase.CROSSED && throughOwnedFace) {
                final Portal twin = oppositeFace(portal, nearby);
                if (!haveSession && twin != null && hasSession(ship, twin)) {
                    // backing out through the other face, which owns the doorway
                    continue;
                }
                if (!ownsFace(twin, state, haveSession, false)) {
                    declined(ship, portal, state, "wholly past the plane, but the opposite face owns the doorway");
                    drawnAlong(level, ship, portal, normal, state, tick);
                    continue;
                }
                if (!haveSession && (partnerPastFace(level, ship, portal, normal, tick) || partnerCrossesOtherFace(level, ship, portal))) {
                    declined(ship, portal, state, "wholly past the plane, but the ships tied to it are on another passage");
                    drawnAlong(level, ship, portal, normal, state, tick);
                    continue;
                }
                final String scaledRefusal = haveSession ? null : whyNotThroughScaled(level, ship, portal);
                if (scaledRefusal != null) {
                    // through in one step: back before the plane, without the session refuse() keeps (that session let
                    // it straddle at its own size and leave through the far side of the doorway in its own world)
                    refusedScaled(ship, portal, scaledRefusal);
                    holdBeforePlane(ship, portal, normal, state.maxDistance());
                    return;
                }
                if (openOnly) {
                    if (IPStraddleSessions.openOrRefresh(ship, portal, level, normal, tick)) {
                        seen.add(key);
                    }
                    continue;
                }
                final String refusal = refusalReason(ship, level, portal, tick);
                if (refusal != null) {
                    if (refuse(ship, level, portal, normal, tick, refusal)) {
                        seen.add(key);
                    }
                    return;
                }
                if (haveSession) {
                    seen.add(key);
                }
                handoffs.add(new Handoff(ship, level, portal));
                return;
            }

            if (!haveSession && state.phase() == Phase.CROSSED && !throughOwnedFace && state.currentDirection() != Direction.NONE) {
                declined(ship, portal, state, "wholly past the plane without having entered through the opening (started before the plane: "
                        + state.startedBeforePlane() + ")");
                drawnAlong(level, ship, portal, normal, state, tick);
            }

            if (haveSession && state.phase() == Phase.CROSSED && state.currentDirection() == Direction.TOWARD_SOURCE) {
                // pulled back while wholly past the plane: keep the face until it reaches the source side
                seen.add(key);
                IPStraddleSessions.openOrRefresh(ship, portal, level, normal, tick);
                continue;
            }

            if (haveSession && state.phase() == Phase.APPROACHING && keepsOpen(key, state, tick)
                    && IPShipCrossingDetector.frameContact(level, ship, blocks, portal, normal) < -FRAME_TOUCHING) {
                // hysteresis: a ship hovering at the plane (or opened early by the lookahead) keeps its session
                seen.add(key);
                IPStraddleSessions.openOrRefresh(ship, portal, level, normal, tick);
                continue;
            }

            if (haveSession) {
                IPStraddleSessions.close(key, state.phase() != Phase.APPROACHING ? "left the aperture"
                        : keepsOpen(key, state, tick) ? "resting against the portal's frame" : "backed out");
                // The segment just unwound must not be read as an entry through the opposite face.
                IPShipCrossingDetector.forget(ship.getUniqueId());
                return;
            }
        }
    }

    /**
     * Lets a ship stuck in a portal's frame through the frame blocks it is inside ({@value #FRAME_STUCK_DEPTH} deep for
     * {@value #FRAME_STUCK_TICKS} ticks), on both sides of the portal, until it overlaps none of them: it can then be
     * flown or dragged out, and collides with the frame again as soon as it is clear. Frame blocks it moves into
     * meanwhile are let through too.
     */
    private static void letThroughFrameIfStuck(final ServerLevel level, final ServerSubLevel ship, final List<BlockPos> blocks,
                                               final List<Portal> nearby, final long tick) {
        final UUID id = ship.getUniqueId();
        final Map<BlockPos, Double> overlapping = new HashMap<>();
        double deepest = Double.NEGATIVE_INFINITY;
        Portal deepestPortal = null;
        for (final Portal portal : nearby) {
            if (!isCanonicalFace(portal, nearby) || blocks.isEmpty()) {
                continue;
            }
            final double depth = IPShipCrossingDetector.frameOverlaps(level, ship, blocks, portal, portal.getNormal().scale(-1.0),
                    0.0, overlapping);
            if (depth > deepest) {
                deepest = depth;
                deepestPortal = portal;
            }
        }
        final Set<BlockPos> current = LET_THROUGH.get(id);
        if (current != null) {
            if (overlapping.isEmpty()) {
                LET_THROUGH.remove(id);
                IPStraddleSessions.setGhosts(ship, level, List.of());
                IPPortalRims.setLetThrough(ship, false);
                LOGGER.info("[IPStraddle] ship {} is free of the portal frame: it collides with the frame again", id);
            } else if (!current.equals(overlapping.keySet())) {
                LET_THROUGH.put(id, new HashSet<>(overlapping.keySet()));
                IPStraddleSessions.setGhosts(ship, level, new ArrayList<>(overlapping.keySet()));
            }
            return;
        }
        if (deepest < FRAME_STUCK_DEPTH) {
            STUCK_SINCE.remove(id);
            return;
        }
        final long since = STUCK_SINCE.computeIfAbsent(id, key -> tick);
        if (tick - since < FRAME_STUCK_TICKS) {
            return;
        }
        STUCK_SINCE.remove(id);
        LET_THROUGH.put(id, new HashSet<>(overlapping.keySet()));
        IPStraddleSessions.setGhosts(ship, level, new ArrayList<>(overlapping.keySet()));
        IPPortalRims.setLetThrough(ship, true);
        LOGGER.info("[IPStraddle] ship {} is stuck {} blocks deep in the frame of portal {}: letting it through {} frame block(s) until it is free",
                id, String.format("%.2f", deepest), deepestPortal.getUUID(), overlapping.size());
    }

    /**
     * Whether a session whose ship is back before the plane stays open: while the ship is within
     * {@value #KEEP_DISTANCE} of the plane, or for {@value #MIN_SESSION_TICKS} ticks after it opened. Without this a
     * ship resting at the plane, or opened one segment early and then slowed down, opened and closed its session (and
     * its physics image) every few ticks. The caller closes it anyway while the ship touches the portal's frame: a ship
     * resting against a nether portal's frame is exactly {@value #KEEP_DISTANCE} before the plane.
     */
    private static boolean keepsOpen(final IPStraddleSessions.Key key, final State state, final long tick) {
        final IPStraddleSessions.Session session = IPStraddleSessions.get(key);
        return state.maxDistance() >= -KEEP_DISTANCE || (session != null && tick - session.openedTick < MIN_SESSION_TICKS);
    }

    /**
     * Why {@code ship} cannot go through {@code portal}, a portal that changes size, or null when it can (or the portal
     * keeps sizes): Pym must be able to make it its scale times the portal's at the hand-off, and
     * ships tied to others do not straddle such portals yet (docs/lessons/scaled-ships.md).
     */
    @Nullable
    private static String whyNotThroughScaled(final ServerLevel level, final ServerSubLevel ship, final Portal portal) {
        final IPPortalSimilarity map = IPPortalSimilarity.forShips(portal);
        if (!map.isScaled() || IPStraddle.SCALED_IMAGES_TEST) {
            return null;
        }
        if (crossingGroup(level, ship, portal).size() > 1) {
            return "ships tied to other ships do not go through portals that change size yet";
        }
        final double toScale = IPShipScale.of(ship.logicalPose()) * map.scale();
        final String refusal = IPPymCompat.whyNotResizable(ship, toScale);
        return refusal == null ? null : "it cannot become scale " + String.format("%.3f", toScale) + " (" + refusal + ")";
    }

    /** Logs a refusal at a scaled portal once per ship, portal and reason. */
    private static void refusedScaled(final ServerSubLevel ship, final Portal portal, final String reason) {
        final Refusal last = REFUSALS.get(ship.getUniqueId());
        if (last == null || !last.portal().equals(portal.getUUID()) || !last.reason().equals(reason)) {
            LOGGER.info("[IPStraddle] ship {} does not go through portal {} (scale {}): {}; pushed back",
                    ship.getUniqueId(), portal.getUUID(), String.format("%.3f", portal.getScale()), reason);
            REFUSALS.put(ship.getUniqueId(), new Refusal(portal.getUUID(), reason, 0L));
        }
    }

    /**
     * Keeps a ship refused at a scaled portal on its own side of the plane, as against a pane of glass: whatever of it
     * is past the plane ({@code depth} along {@code normal}, into the portal) is moved straight back to
     * {@value #HOLD_MARGIN} before it, and it is pushed back out. The push alone gave way to a ship forced on (the
     * physics staff, engines), which then went on through the opening in its own world, at its own size.
     */
    private static void holdBeforePlane(final ServerSubLevel ship, final Portal portal, final Vec3 normal, final double depth) {
        if (depth > -HOLD_MARGIN) {
            final RigidBodyHandle body = RigidBodyHandle.of(ship);
            if (body != null) {
                final Vector3dc position = ship.logicalPose().position();
                final double back = depth + HOLD_MARGIN;
                body.teleport(new Vector3d(position.x() - normal.x * back, position.y() - normal.y * back, position.z() - normal.z * back),
                        new Quaterniond(ship.logicalPose().orientation()));
            }
        }
        IPSableBridge.pushBackOutOfPortal(ship, portal.getNormal(), REFUSED_PUSH_BACK_SPEED);
    }

    /**
     * Why {@code ship}, wholly through {@code portal}, cannot be handed off now, or null when it can: the destination
     * level is missing, the move would fail ({@link IPSableBridge#whyNotMovable}), or a hand-off through this portal
     * failed less than {@value #FAILED_HANDOFF_RETRY_TICKS} ticks ago.
     */
    @Nullable
    private static String refusalReason(final ServerSubLevel ship, final ServerLevel level, final Portal portal, final long tick) {
        final ServerLevel dest = level.getServer().getLevel(portal.getDestDim());
        if (dest == null) {
            return "its destination " + portal.getDestDim().location() + " is not loaded";
        }
        if (DEBUG_REFUSE_HANDOFF) {
            return "hand-offs are switched off for testing (-Dimmersive_portals_revamped.debug.refuseHandoff)";
        }
        if (IPShipPortalRules.decide(ship, portal) == ShipUse.REFUSE) {
            return "the portal does not let it through";
        }
        final Refusal last = REFUSALS.get(ship.getUniqueId());
        if (last != null && last.portal().equals(portal.getUUID()) && tick < last.retryTick()) {
            return last.reason();
        }
        final String scaled = whyNotThroughScaled(level, ship, portal);
        return scaled != null ? scaled : IPSableBridge.whyNotMovable(ship, level, dest);
    }

    /**
     * A ship wholly through a portal that cannot be handed off keeps its session, so it stays physically in the
     * destination (its image) and nothing behind the portal in its own world touches it, and is pushed back towards
     * the plane: the straddle path's replacement for the one-step crossing's refusal push and stuck-ship shove. Logged
     * once per refusal reason and portal.
     *
     * @return whether the session is open
     */
    private static boolean refuse(final ServerSubLevel ship, final ServerLevel level, final Portal portal, final Vec3 normal,
                                  final long tick, final String reason) {
        final Refusal last = REFUSALS.get(ship.getUniqueId());
        if (last == null || !last.portal().equals(portal.getUUID()) || !last.reason().equals(reason)) {
            LOGGER.info("[IPStraddle] ship {} is through portal {} but cannot be handed off: {}; pushed back",
                    ship.getUniqueId(), portal.getUUID(), reason);
        }
        final long retryTick = last != null && last.portal().equals(portal.getUUID()) ? last.retryTick() : tick;
        REFUSALS.put(ship.getUniqueId(), new Refusal(portal.getUUID(), reason, retryTick));
        final boolean open = IPStraddleSessions.openOrRefresh(ship, portal, level, normal, tick);
        IPSableBridge.pushBackOutOfPortal(ship, normal.scale(-1.0), REFUSED_PUSH_BACK_SPEED);
        return open;
    }

    /**
     * Teleportable unscaled portals around the ship, plus the portals of its sessions (an oblique ship can straddle a
     * plane after its box has moved past the query area). Sorted by UUID for a stable face order. Breakable portals
     * whose blocks are gone are broken instead, as by the one-step crossing.
     */
    /**
     * Server thread only, within one {@link #tick}: the portals each ship stays in its own world at because they went
     * ({@link #portalGone}), left out of its {@link #nearbyPortals} for that tick, so no new session opens at once at a
     * portal that has just let it go.
     */
    private static final Map<UUID, Set<UUID>> GONE_THIS_TICK = new HashMap<>();

    private static List<Portal> nearbyPortals(final ServerLevel level, final ServerSubLevel ship, final AABB area) {
        final List<Portal> nearby = new ArrayList<>();
        for (final Portal portal : IPPortalLookup.touching(level, area,
                p -> IPShipPortalRules.decide(ship, p) != ShipUse.IGNORE
                        && IPShipPortalRules.straddlingCarries(p))) {
            if (portal instanceof final BreakablePortalEntity breakable && !breakable.isIntactNow()) {
                LOGGER.info("[IPStraddle] ignoring and breaking {}: its portal blocks are no longer in place", portal);
                breakable.breakPortalNow();
                continue;
            }
            nearby.add(portal);
        }
        final Set<UUID> gone = GONE_THIS_TICK.get(ship.getUniqueId());
        if (gone != null) {
            nearby.removeIf(portal -> gone.contains(portal.getUUID()));
        }
        final List<Portal> straddled = new ArrayList<>(1);
        IPStraddleSessions.forEach(session -> {
            if (session.ship == ship && session.source == level && !session.portal.isRemoved() && carries(session.portal)) {
                straddled.add(session.portal);
                if (!nearby.contains(session.portal)) {
                    nearby.add(session.portal);
                }
            }
        });
        if (!straddled.isEmpty()) {
            nearby.removeIf(portal -> !straddled.contains(portal) && behindAny(portal, straddled));
        }
        // the planes in the order the ship reached them, from where it was a tick ago: a fast ship can be through two
        // in one tick (a floor portal and, under its floor, a dimension stack's floor), and the first one it reaches
        // is the one it goes through (the loop over these hands off through the first that qualifies)
        final Vector3dc before = ship.lastPose().position();
        final Vec3 last = new Vec3(before.x(), before.y(), before.z());
        nearby.sort(Comparator.<Portal>comparingDouble(portal -> Math.abs(portal.getDistanceToPlane(last)))
                .thenComparing(portal -> portal.getUUID().toString()));
        return nearby;
    }

    /** How far behind a straddled portal's plane [blocks] another portal must lie to be out of the ship's reach. */
    private static final double BEHIND_EPSILON = 0.05;

    /**
     * Whether {@code portal} lies behind the plane of one of the portals the ship straddles, parallel to it and inside its
     * opening: the part of the ship there is past that plane, through it already, and is no business of {@code portal}.
     * A portal into the far face of a thin wall from its near face (a round doorway drawn with the wand): a ship longer
     * than the wall is thick reached, with its part inside the wall, the inner portal of the far face, which sent it back
     * while the near face took it on, and the ship was held between the two.
     */
    private static boolean behindAny(final Portal portal, final List<Portal> straddled) {
        final Vec3 origin = portal.getOriginPos();
        for (final Portal through : straddled) {
            if (Math.abs(through.getNormal().dot(portal.getNormal())) < 0.99 || through.getDistanceToPlane(origin) > -BEHIND_EPSILON) {
                continue;
            }
            if (through.getPortalShape().isBoxInPortalProjection(through.getThisSideState(), AABB.ofSize(origin, 0.1, 0.1, 0.1))) {
                return true;
            }
        }
        return false;
    }

    /** A portal that takes ships and that straddling carries ships through ({@link IPShipPortalRules}). */
    static boolean carries(final Portal portal) {
        return IPShipPortalRules.takesShips(portal) && IPShipPortalRules.straddlingCarries(portal);
    }

    private static boolean hasSession(final ServerSubLevel ship, final Portal face) {
        return IPStraddleSessions.has(new IPStraddleSessions.Key(ship.getUniqueId(), face.getUUID()));
    }

    /**
     * A new session belongs to the face the ship's blocks were swept through towards the destination; an existing one
     * keeps its face. Faces with no coincident opposite face need no proof.
     */
    /** Ticks a saved portal of a loaded ship may be missing (its chunk loading after the ship's) before the entry goes. */
    private static final long SAVED_PORTAL_GRACE = 200;
    private static final Map<IPStraddleSessions.Key, Long> SAVED_PORTAL_MISSING_SINCE = new HashMap<>();

    /**
     * Forgets the saved portals of {@code ship} that have not been near it for {@link #SAVED_PORTAL_GRACE} ticks: broken,
     * or the ship moved away while not straddling (it collides with the world there as any ship does).
     */
    private static void forgetSavedPortalsAway(final IPStraddleSavedSessions saved, final UUID ship, final List<Portal> nearby,
                                               final long tick) {
        for (final UUID portal : saved.portalsOf(ship)) {
            final IPStraddleSessions.Key key = new IPStraddleSessions.Key(ship, portal);
            boolean near = false;
            for (final Portal p : nearby) {
                near |= p.getUUID().equals(portal);
            }
            if (near) {
                SAVED_PORTAL_MISSING_SINCE.remove(key);
            } else if (tick - SAVED_PORTAL_MISSING_SINCE.computeIfAbsent(key, k -> tick) > SAVED_PORTAL_GRACE) {
                SAVED_PORTAL_MISSING_SINCE.remove(key);
                saved.remove(ship, portal);
            }
        }
    }

    private static boolean ownsFace(@Nullable final Portal twin, final State state, final boolean haveSession, final boolean predicted) {
        if (twin == null || haveSession || predicted) {
            return true;
        }
        return state.sweptDirection() == Direction.TOWARD_DESTINATION;
    }

    /**
     * The other face of the same doorway (IP's flipped portal, or a coincident portal with the opposite normal and
     * the same size), or null.
     */
    @Nullable
    private static Portal oppositeFace(final Portal portal, final List<Portal> candidates) {
        final PortalExtension extension = PortalExtension.get(portal);
        Portal flipped = extension.flippedPortal;
        if (flipped == null && extension.flippedPortalId != null && portal.level() instanceof final ServerLevel level
                && level.getEntity(extension.flippedPortalId) instanceof final Portal byId) {
            flipped = byId;
        }
        if (flipped != null && !flipped.isRemoved()) {
            return flipped;
        }
        for (final Portal other : candidates) {
            if (other != portal
                    && portal.getOriginPos().distanceToSqr(other.getOriginPos()) <= 1.0e-12
                    && portal.getNormal().dot(other.getNormal()) <= -0.999999
                    && Math.abs(portal.getWidth() - other.getWidth()) <= 1.0e-6
                    && Math.abs(portal.getHeight() - other.getHeight()) <= 1.0e-6) {
                return other;
            }
        }
        return null;
    }

    /**
     * IP can create several entities for one face of a doorway (same rectangle, same destination); only the one with
     * the smallest UUID is used. Opposite faces are never duplicates.
     */
    private static boolean isCanonicalFace(final Portal portal, final List<Portal> candidates) {
        for (final Portal other : candidates) {
            if (other == portal || !portal.getDestDim().equals(other.getDestDim())) {
                continue;
            }
            if (portal.getOriginPos().distanceToSqr(other.getOriginPos()) > 1.0e-12
                    || portal.getDestPos().distanceToSqr(other.getDestPos()) > 1.0e-12
                    || Math.abs(portal.getWidth() - other.getWidth()) > 1.0e-6
                    || Math.abs(portal.getHeight() - other.getHeight()) > 1.0e-6
                    || portal.getNormal().dot(other.getNormal()) < 0.999999) {
                continue;
            }
            if (portal.getUUID().toString().compareTo(other.getUUID().toString()) > 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * @return why {@code session}'s portal no longer carries it (removed, turned off, made unable to take ships, or
     * leading to another dimension than the session's), or null while it does. A portal unloaded with its chunk is not
     * gone: the ship's own unloading and loading handles that.
     */
    @Nullable
    private static String goneReason(final IPStraddleSessions.Session session) {
        final Portal portal = session.portal;
        final Entity.RemovalReason removal = portal.getRemovalReason();
        if (removal == Entity.RemovalReason.KILLED || removal == Entity.RemovalReason.DISCARDED) {
            return "was removed";
        }
        if (removal != null) {
            return null;
        }
        if (!carries(portal)) {
            return "no longer takes ships (turned off, or its destination or scale changed)";
        }
        if (portal.getDestDim() != session.dest.dimension()) {
            return "now leads to " + portal.getDestDim().location();
        }
        if (jumpedAway(session, portal)) {
            return "moved away from it";
        }
        return null;
    }

    /**
     * Whether {@code portal} moved since the session last followed it and no longer meets the ship: a portal gun fired
     * again moves the same portal elsewhere, and carrying on would move the far half to the new spot with the ship
     * nowhere near. A portal sliding or growing under the ship (an animation) still meets it and is followed. Not for a
     * portal mounted on a ship (it moves with its carrier, and the session follows the carrier).
     */
    private static boolean jumpedAway(final IPStraddleSessions.Session session, final Portal portal) {
        if (session.mount != null || session.origin.distanceToSqr(portal.getOriginPos()) <= JUMP_MIN * JUMP_MIN) {
            return false;
        }
        return !IPSableBridge.worldAabb(session.ship).intersects(portal.getBoundingBox().inflate(JUMP_REACH));
    }

    /**
     * {@code session}'s portal is gone ({@link #goneReason}): the ship goes where most of it is. With its centre of mass
     * past the plane it finishes the crossing now, by the session's own destination and map, as a player whose eye is
     * through finishes theirs; otherwise, or when it cannot go (tied to other ships, or refused), the session closes
     * and the ship stays in its own world. The client ends such a session at once (no retired far half).
     *
     * @return whether the ship finishes the crossing (its hand-off is queued)
     */
    private static boolean portalGone(final IPStraddleSessions.Session session, final String gone, final List<Handoff> handoffs) {
        final ServerSubLevel ship = session.ship;
        final Vector3dc com = ship.logicalPose().position();
        final double past = session.normal.dot(toVec3(com).subtract(session.origin));
        final String stays;
        if (past <= 0.0) {
            stays = "its centre of mass is before the plane";
        } else if (crossingGroup(session.source, ship, session.portal).size() > 1) {
            stays = "it is tied to other ships";
        } else {
            stays = IPSableBridge.whyNotMovable(ship, session.source, session.dest);
        }
        if (stays == null) {
            LOGGER.info("[IPStraddle] portal {} of ship {} {}: its centre of mass is {} past the plane, so it finishes the crossing",
                    session.portal.getUUID(), ship.getUniqueId(), gone, String.format("%.2f", past));
            handoffs.add(new Handoff(ship, session.source, session.portal, session.dest, session.map));
            return true;
        }
        IPStraddleSync.markPortalGone(session.key);
        IPStraddleSessions.close(session.key, "its portal " + gone + "; it stays in its own world (" + stays + ")");
        IPShipCrossingDetector.forget(ship.getUniqueId());
        return false;
    }

    /**
     * Moves a ship that is wholly through a portal to the destination level, at its pose and velocity mapped through
     * the portal. Its sessions are closed first (the move removes its body, and the images with it).
     */
    @Nullable
    private static IPSableBridge.Moved handOff(final MinecraftServer server, final Handoff handoff, final Set<UUID> travelling) {
        final ServerSubLevel ship = handoff.ship();
        if (ship.isRemoved()) {
            return null;
        }
        final Portal portal = handoff.portal();
        final ServerLevel dest = handoff.destLevel(server);
        if (dest == null) {
            return null;
        }
        final UUID shipId = ship.getUniqueId();
        // an earlier hand-off of this tick may have taken the destination's last free plot
        final String refusal = IPSableBridge.whyNotMovable(ship, handoff.level(), dest);
        if (refusal != null) {
            refuse(ship, handoff.level(), portal, portal.getNormal().scale(-1.0), server.getTickCount(), refusal);
            if (travelling.size() > 1) {
                IPShipRopeCompat.breakAttachedRopes(handoff.level(), ship, Set.of(shipId));
                IPShipJoints.prepareSpringsForMove(handoff.level(), ship, Set.of(shipId));
            }
            return null;
        }
        final IPPortalSimilarity isometry = handoff.map() != null ? handoff.map() : IPPortalSimilarity.forShips(portal);
        final Vector3dc position = ship.logicalPose().position();
        final Vec3 destPos = isometry.mapPoint(new Vec3(position.x(), position.y(), position.z()));
        // a ship handed on in the tick it arrived has not moved in this level: its step is the one it arrived with
        final Vec3 seededStep = IPShipCrossingDetector.seededStep(ship);
        final Vec3 arrivalDisplacement = isometry.mapDisplacement(seededStep != null ? seededStep
                : toVec3(position).subtract(toVec3(ship.lastPose().position())));
        final Quaterniond rotation = new Quaterniond(isometry.rotation());

        IPSableBridge.Velocity carried = null;
        final RigidBodyHandle body = RigidBodyHandle.of(ship);
        final IPShipPortalAnchors.Mount mount = IPShipPortalAnchors.mountFor(portal);
        if (body != null && mount != null) {
            // a portal mounted on a ship: the velocity relative to its moving side (IPMountedStraddle)
            final Vector3d[] velocity = IPMountedStraddle.handoffVelocity(mount, isometry, toVec3(position), destPos,
                    body.getLinearVelocity(new Vector3d()), body.getAngularVelocity(new Vector3d()));
            carried = new IPSableBridge.Velocity(velocity[0], velocity[1]);
        } else if (body != null) {
            // a portal moved by its animation: the velocity relative to its motion (a planet's face sweeping over a
            // ship standing still takes it in at the face's speed); else the velocity turned through the portal
            final Vector3d[] animated = IPMountedStraddle.animatedHandoffVelocity(portal, isometry, toVec3(position),
                    body.getLinearVelocity(new Vector3d()), body.getAngularVelocity(new Vector3d()));
            carried = animated != null ? new IPSableBridge.Velocity(animated[0], animated[1]) : new IPSableBridge.Velocity(
                    toVector(isometry.mapDisplacement(toVec3(body.getLinearVelocity(new Vector3d())))),
                    toVector(isometry.mapDirection(toVec3(body.getAngularVelocity(new Vector3d())))));
        }

        if (LET_THROUGH.remove(shipId) != null) {
            // the frame blocks are the source level's; the moved ship gets a new body
            IPStraddleSessions.setGhosts(ship, handoff.level(), List.of());
            IPPortalRims.setLetThrough(ship, false);
        }
        STUCK_SINCE.remove(shipId);
        // players still seated on the ship (eyes not through yet) go through now, onto a proxy that follows the
        // arrived ship: the hand-off would otherwise carry them unseated
        IPStraddleSeats.beforeHandOff(shipId, portal.getUUID());
        IPStraddleSync.markHandedOff(new IPStraddleSessions.Key(shipId, portal.getUUID()));
        for (final IPStraddleSessions.Key key : IPStraddleSessions.keys()) {
            if (key.ship().equals(shipId)) {
                IPStraddleSessions.close(key, "handed off to " + dest.dimension().location());
            }
        }
        IPShipCrossingDetector.forget(shipId);

        LOGGER.info("[IPStraddle] ship {} is through portal {}: handing off {} -> {} at {} with velocity {}",
                shipId, portal.getUUID(), handoff.level().dimension().location(), dest.dimension().location(), destPos,
                carried == null ? "none" : carried.linear());
        IPShipThroughPortalSync.resendLastPose(handoff.level(), ship);
        final Pose3d sentPose = new Pose3d(ship.lastNetworkedPose());
        final Pose3d handoffPose = new Pose3d(ship.logicalPose());
        final IPSableBridge.Moved moved = IPSableBridge.moveThroughPortal(ship, handoff.level(), dest, destPos, rotation, carried, travelling, true,
                isometry.isScaled() && IPPymCompat.isLoaded() ? isometry.scale() : 1.0);
        if (IPStraddleDebugTrace.ENABLED && moved != null) {
            final Pose3d mapped = isometry.mapPose(handoffPose);
            final Pose3dc arrived = moved.sub().logicalPose();
            LOGGER.info("[IPStraddle] trace: hand-off pose vs last sent {} m; arrived vs mapped: position {} m, rotation point {} (old {}), last pose {} m",
                    handoffPose.position().distance(sentPose.position()), arrived.position().distance(mapped.position()),
                    arrived.rotationPoint(), handoffPose.rotationPoint(), moved.sub().lastPose().position().distance(arrived.position()));
        }
        if (moved == null) {
            LOGGER.warn("[IPStraddle] hand-off of ship {} failed (see above)", shipId);
            onHandoffFailed(handoff, server.getTickCount(), travelling);
        } else {
            REFUSALS.remove(shipId);
            IPStraddleDebugTrace.onHandedOff(shipId, server.getTickCount());
            if (isometry.isScaled() && IPPymCompat.isLoaded()) {
                // the far half was the ship at its scale times the portal's: the whole ship takes that size where it
                // is, about its rotation point (Pym's immediate resize; its collider follows before the next step)
                final double fromScale = IPShipScale.of(handoffPose);
                final double toScale = fromScale * isometry.scale();
                final IPPymCompat.Resize resized = IPPymCompat.resizeNow(moved.sub(), toScale, new Vector3d(destPos.x, destPos.y, destPos.z));
                if (resized != null && resized.acceptedAt(toScale)) {
                    LOGGER.info("[IPStraddle] ship {} resized {} -> {} by the portal of scale {}", shipId,
                            String.format("%.3f", fromScale), String.format("%.3f", toScale), String.format("%.3f", isometry.scale()));
                } else {
                    LOGGER.warn("[IPStraddle] ship {} was to be scale {} on arrival, but Pym {} ({})", shipId,
                            String.format("%.3f", toScale),
                            resized != null && resized.accepted() ? "made it " + String.format("%.3f", resized.scale()) : "refused",
                            resized == null ? "its resize API is not there" : resized.status() + ": " + resized.description());
                }
            }
            // after the resize: the seed is the detector's first history pose, and its frame carries the pose's scale.
            // Seeded at the old size, a ship resized smaller "swept" from its old extent back across the doorway it had
            // come out of, into the doorway's other face, and was handed back the next tick (a 6x4 platform at a nether
            // portal pair, scale 0.5)
            IPShipCrossingDetector.seedArrival(moved.sub(), arrivalDisplacement, isometry.mapPoint(portal.getOriginPos()),
                    isometry.mapDirection(portal.getNormal().scale(-1.0)), server.getTickCount());
            final double arrivedScale = IPShipScale.of(moved.sub().logicalPose());
            if (Math.abs(arrivedScale - IPShipScale.of(handoffPose)) > 1.0E-6 || Math.abs(arrivedScale - 1.0) > 1.0E-6) {
                // Sable's saved pose has no scale; Pym puts it back when the ship loads (docs/lessons/scaled-ships.md)
                LOGGER.info("[IPStraddle] ship {} arrived in {} (plot-space shift {}, scale {} at arrival, {} before)", shipId,
                        dest.dimension().location(), moved.shift(), arrivedScale, IPShipScale.of(handoffPose));
            } else {
                LOGGER.info("[IPStraddle] ship {} arrived in {} (plot-space shift {})", shipId, dest.dimension().location(), moved.shift());
            }
            IPShipThroughPortalSync.onShipLeftDimension(server, shipId, handoff.level().dimension());
            IPShipThroughPortalSync.onShipArrived(dest, moved.sub());
            IPStraddleSeats.onHandedOff(handoff.level(), dest, shipId, moved);
            IPPhysicsStaffHooks.onShipMoved(handoff.level(), dest, shipId, portal, moved);
        }
        return moved;
    }

    /**
     * A hand-off that got past {@link IPSableBridge#whyNotMovable} failed while loading the ship in the destination; the
     * ship was restored to its own level (a new copy, at rest, wholly past the plane) or, if even that failed, waits in
     * the teleport journal. A restored ship gets its session back at once (otherwise it sits behind the portal in its
     * own world) and is refused until {@value #FAILED_HANDOFF_RETRY_TICKS} ticks have passed.
     */
    private static void onHandoffFailed(final Handoff handoff, final long tick, final Set<UUID> travelling) {
        final UUID shipId = handoff.ship().getUniqueId();
        REFUSALS.put(shipId, new Refusal(handoff.portal().getUUID(), "loading it in the destination failed", tick + FAILED_HANDOFF_RETRY_TICKS));
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(handoff.level());
        if (container != null && container.getSubLevel(shipId) instanceof final ServerSubLevel restored && !restored.isRemoved()) {
            if (travelling.size() > 1) {
                // its partners crossed: ropes tied to them now name ships of another level
                IPShipRopeCompat.breakAttachedRopes(handoff.level(), restored, Set.of(shipId));
                IPShipJoints.prepareSpringsForMove(handoff.level(), restored, Set.of(shipId));
            }
            refuse(restored, handoff.level(), handoff.portal(), handoff.portal().getNormal().scale(-1.0), tick,
                    "loading it in the destination failed");
        }
    }

    private static Vec3 toVec3(final Vector3dc v) {
        return new Vec3(v.x(), v.y(), v.z());
    }

    private static Vector3d toVector(final Vec3 v) {
        return new Vector3d(v.x, v.y, v.z);
    }
}
