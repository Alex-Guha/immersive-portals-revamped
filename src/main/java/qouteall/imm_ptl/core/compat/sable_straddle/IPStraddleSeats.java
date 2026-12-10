/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_straddle;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge;
import qouteall.imm_ptl.core.compat.sable_integration.IPSableCompatHelper;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipCreateCompat;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipRagdollGuard;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipRiderCarry;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.teleportation.ServerTeleportationManager;
import qouteall.q_misc_util.api.McRemoteProcedureCall;
import qouteall.q_misc_util.my_util.DQuaternion;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Players seated on a straddling ship go through the portal with their seat (docs/lessons/straddle-entities.md).
 * <p>
 * Riding needs the vehicle in the rider's level, and a seat is a plot-space entity of the ship's dimension until the
 * hand-off, so a seated player whose head passes the portal plane would stay behind the portal in the ship's own world,
 * where that part of the ship is not drawn. Instead the player is taken off the seat, moved through the portal and
 * seated on a proxy in the destination: an invisible block display that places its rider where the seat is, mapped
 * through the portal (from the ship's pose on each side, {@link #riderPosition}). The player sees, hears and acts in the
 * destination and can get off onto the far half. The real seat is taken again when the ship is handed off (in the
 * destination) or when the seat comes back through the portal (in the ship's dimension).
 */
public final class IPStraddleSeats {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String CLIENT = "qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleSeatsClient.RemoteCallables.";
    /** How far past the plane the head must be before the rider goes through (blocks). */
    private static final double CROSS_MARGIN = 0.02;
    /** How far back before the plane the head must be before the rider comes back (blocks). */
    private static final double RETURN_MARGIN = 0.1;
    /**
     * For this many ticks after going through, the head must be this far back before the rider comes back (blocks): the
     * server's crossing test and the proxy's placement need not agree to the hundredth, and a rider sent back in the
     * tick they went through found their seat still taken by its old seat entity.
     */
    private static final int RETURN_SETTLE_TICKS = 5;
    private static final double RETURN_SETTLED_MARGIN = 0.5;

    /**
     * How long a proxy waits, after its ship arrived, for the rider's client to have the arrived ship before the rider
     * is seated on it anyway (ticks).
     */
    private static final int SEAT_WAIT_TICKS = 40;
    /** How long a proxy stays after its rider took the arrived ship's seat (ticks): its removal reaches the client last. */
    private static final int LEFT_PROXY_TICKS = 10;

    private static final class Proxy {
        final UUID player;
        final UUID ship;
        ResourceKey<Level> shipDim;
        BlockPos seatPos;
        /** The rider's feet in the ship's plot. */
        Vec3 riderPlot;
        IPPortalSimilarity isometry;
        final Vec3 origin;
        final Vec3 normal;
        /** What the rider was scaled by going through (1: the portal keeps sizes); undone coming back. */
        final double scaleFactor;
        final Display.BlockDisplay entity;
        /** Server tick the ship arrived in the proxy's world (the hand-off), or -1: the proxy then follows it there. */
        int arrivedTick = -1;
        /** Server tick the rider left the proxy for the arrived ship's seat, or -1. */
        int leftTick = -1;
        /**
         * Made ahead for a rider still on the ship's seat, so that it is on the rider's client by the time they go
         * through ({@link #standBy}); placed where the seat is, mapped, and not ridden yet.
         */
        boolean standby;
        int createdTick;
        /** The portal of the session it was made at. */
        UUID portal;
        /** Its rider went through before their eyes did, the hand-off being near ({@link #handOffNear}). */
        boolean early;
        /** Server tick its rider got on it, or -1. */
        int crossedTick = -1;
        ResourceKey<Level> destDim;

        Proxy(final UUID player, final UUID ship, final ResourceKey<Level> shipDim, final BlockPos seatPos, final Vec3 riderPlot,
              final IPPortalSimilarity isometry, final Vec3 origin, final Vec3 normal, final double scaleFactor,
              final Display.BlockDisplay entity) {
            this.player = player;
            this.ship = ship;
            this.shipDim = shipDim;
            this.seatPos = seatPos;
            this.riderPlot = riderPlot;
            this.isometry = isometry;
            this.origin = origin;
            this.normal = normal;
            this.scaleFactor = scaleFactor;
            this.entity = entity;
        }
    }

    private static final Map<UUID, Proxy> BY_PLAYER = new HashMap<>();
    private static final Map<UUID, Proxy> BY_ENTITY = new HashMap<>();
    private static boolean listening;

    private IPStraddleSeats() {
    }

    static void clearState() {
        BY_PLAYER.clear();
        BY_ENTITY.clear();
        IPSeatProxies.clear(false);
        if (!listening) {
            listening = true;
            // a proxy saved with its chunk (server stopped mid-crossing) is dropped when it loads again
            NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, event -> {
                final Entity entity = event.getEntity();
                if (!event.getLevel().isClientSide() && entity.getTags().contains(IPSeatProxies.TAG)
                    && !IPSeatProxies.isServerProxy(entity.getUUID())) {
                    event.setCanceled(true);
                }
            });
        }
    }

    static void tick(final MinecraftServer server) {
        IPStraddleSessions.forEach(IPStraddleSeats::crossRiders);
        for (final Proxy proxy : new ArrayList<>(BY_PLAYER.values())) {
            maintain(server, proxy);
        }
    }

    // ---- a seat in another level

    /**
     * {@code player} took a seat in another level: on a far half, or on something seen through a portal. Riding needs the
     * vehicle in the rider's level: the client never learns of such a ride and stays at the plot position Sable sends it,
     * where the server then generates terrain. So the player moves to the seat's world first and sits like anyone there,
     * and {@link #crossRiders} takes them back through the portal if their head is past it. This waits for a task of its
     * own: the click runs inside IP's packet redirection, which must not see the player change dimension. Moving to the
     * seat's world is a crossing like any other: a player the access rules keep out of it is told why and stays where
     * they are ({@code IPPortalAccess}; before, sitting down on an elevator car or a ship already past the portal took a
     * refused player through).
     */
    public static void sitInOtherLevel(final ServerPlayer player, final Entity seat) {
        final net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> target = seat.level().dimension();
        final net.minecraft.network.chat.Component closed =
            qouteall.imm_ptl.core.compat.access.IPPortalAccessRules.query(player, iprevamped.api.PortalAccessTarget.dimension(target));
        if (closed != null) {
            qouteall.imm_ptl.core.compat.access.IPPortalAccess.refused(player, target, null, closed);
            return;
        }
        if (!qouteall.imm_ptl.core.compat.access.IPPortalAccess.mayTravel(player, target)) {
            qouteall.imm_ptl.core.compat.access.IPPortalAccess.refused(player, target, null);
            return;
        }
        final MinecraftServer server = player.server;
        server.tell(new TickTask(server.getTickCount(), () -> {
            if (player.hasDisconnected() || !player.isAlive() || player.isPassenger()) {
                return;
            }
            final ServerLevel level = (ServerLevel) seat.level();
            final SubLevel ship = Sable.HELPER.getContaining(seat);
            final Vec3 plot = seat.position();
            final Vec3 feet = ship == null ? plot : ship.logicalPose().transformPosition(plot);
            final double factor = scaleIntoSeatLevel(player, level, ship, feet);
            ServerTeleportationManager.of(server).forceTeleportPlayer(player, level.dimension(), feet);
            if (player.level() != level) {
                LOGGER.warn("[IPStraddle] could not move {} to a seat in {}; left standing", player.getGameProfile().getName(),
                    level.dimension().location());
                return;
            }
            IPShipRiderCarry.scaleThrough(player, factor);
            if (seat.isRemoved()) {
                sit(level, seat.blockPosition(), player);
            } else {
                player.startRiding(seat, true);
            }
            LOGGER.info("[IPStraddle] {} took a seat in {} from another dimension", player.getGameProfile().getName(),
                level.dimension().location());
        }));
    }

    /**
     * @return what {@code player} is scaled by going from their level to {@code level}, the seat's, the way they saw it:
     * back through the portal its ship straddles into the player's level (the seat is on the far half), else through the
     * nearest portal to {@code level} that brings the seat ({@code feet}) close to the player's eye. 1 when neither
     * changes sizes.
     */
    private static double scaleIntoSeatLevel(final ServerPlayer player, final ServerLevel level, @Nullable final SubLevel ship,
                                             final Vec3 feet) {
        if (ship != null) {
            final double[] back = {0.0};
            IPStraddleSessions.forEach(session -> {
                if (back[0] == 0.0 && session.ship == ship && session.dest == player.level()) {
                    back[0] = 1.0 / IPShipRiderCarry.scaleFactor(session.portal);
                }
            });
            if (back[0] != 0.0) {
                return back[0];
            }
        }
        final Vec3 eye = player.getEyePosition();
        return qouteall.imm_ptl.core.IPMcHelper.getNearbyPortals(player, 64.0)
            .filter(portal -> portal.getDestDim() == level.dimension())
            .min(java.util.Comparator.comparingDouble(portal -> portal.inverseTransformPoint(feet).distanceToSqr(eye)))
            .map(IPShipRiderCarry::scaleFactor)
            .orElse(1.0);
    }

    // ---- through the portal

    private static void crossRiders(final IPStraddleSessions.Session session) {
        if (session.ship.isRemoved()) {
            return;
        }
        final boolean handOffNear = handOffNear(session);
        for (final ServerPlayer player : List.copyOf(session.source.players())) {
            final Entity vehicle = player.getVehicle();
            final Proxy left = BY_PLAYER.get(player.getUUID());
            if (left != null && left.leftTick >= 0 && vehicle != left.entity) {
                drop(player.server, left, "seated on the arrived ship, crossing again");
            }
            // a ragdolled player stays on the ragdoll's seat (the ragdoll ends when its rider leaves it) and crosses with
            // the ragdoll at its hand-off (IPShipRagdollGuard)
            final Proxy mine = BY_PLAYER.get(player.getUUID());
            if (vehicle == null || (mine != null && !mine.standby) || !IPSableCompatHelper.isRidingOnShip(player)
                || Sable.HELPER.getContaining(vehicle) != session.ship || IPShipRagdollGuard.isRagdollSeat(vehicle)) {
                continue;
            }
            final Vec3 offset = player.getEyePosition().subtract(session.origin);
            if ((offset.dot(session.normal) > CROSS_MARGIN || handOffNear) && inOpening(session.portal, offset)) {
                cross(player, vehicle, session);
                final Proxy crossed = BY_PLAYER.get(player.getUUID());
                if (crossed != null && offset.dot(session.normal) <= CROSS_MARGIN) {
                    crossed.early = true;
                }
            } else if (mine == null) {
                standBy(player, vehicle, session);
            }
        }
    }

    /**
     * The ship is about to be handed off through {@code portalId}: a player still seated on it (the hull got through
     * before their eyes) goes through now, onto a proxy, which then follows the arrived ship ({@link #onHandedOff}) until
     * they take its seat. The eyes are a little behind the destination's plane for a tick or two, where the seat view
     * looks back through the portal. Left to the hand-off, the carry moved them unseated and sat them down 10 ticks later.
     */
    static void beforeHandOff(final UUID shipId, final UUID portalId) {
        IPStraddleSessions.forEach(session -> {
            if (!session.ship.getUniqueId().equals(shipId) || !session.portal.getUUID().equals(portalId) || session.ship.isRemoved()) {
                return;
            }
            for (final ServerPlayer player : List.copyOf(session.source.players())) {
                final Entity vehicle = player.getVehicle();
                final Proxy mine = BY_PLAYER.get(player.getUUID());
                if (vehicle == null || (mine != null && !mine.standby) || !IPSableCompatHelper.isRidingOnShip(player)
                    || Sable.HELPER.getContaining(vehicle) != session.ship || IPShipRagdollGuard.isRagdollSeat(vehicle)) {
                    continue;
                }
                cross(player, vehicle, session);
            }
        });
    }

    /** How far ahead the hand-off is foreseen (ticks of the ship's motion through the plane), and a margin (blocks). */
    private static final double HAND_OFF_TICKS = 2.0;
    private static final double HAND_OFF_MARGIN = 0.25;

    /**
     * @return whether the ship's bounds will be wholly past the session's plane within about {@value #HAND_OFF_TICKS}
     * ticks at its present motion: its seated riders then go through now, at least a tick before the hand-off. Through
     * in the hand-off's own tick ({@link #beforeHandOff}), the old copy's removal reached the client in a way the
     * hand-off latch does not hold, and the ship vanished for a few frames with the rider off its seat.
     */
    private static boolean handOffNear(final IPStraddleSessions.Session session) {
        final dev.ryanhcode.sable.companion.math.BoundingBox3dc box = session.ship.boundingBox();
        double trailing = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            final Vec3 corner = new Vec3((i & 1) == 0 ? box.minX() : box.maxX(), (i & 2) == 0 ? box.minY() : box.maxY(),
                (i & 4) == 0 ? box.minZ() : box.maxZ());
            trailing = Math.min(trailing, corner.subtract(session.origin).dot(session.normal));
        }
        final org.joml.Vector3dc now = session.ship.logicalPose().position();
        final org.joml.Vector3dc last = session.ship.lastPose().position();
        final double step = (now.x() - last.x()) * session.normal.x + (now.y() - last.y()) * session.normal.y
            + (now.z() - last.z()) * session.normal.z;
        return trailing + HAND_OFF_TICKS * Math.max(step, 0.0) + HAND_OFF_MARGIN > 0.0;
    }

    private static boolean inOpening(final Portal portal, final Vec3 offset) {
        return qouteall.imm_ptl.core.compat.sable_integration.IPPortalOpening.of(portal)
            .contains(offset.dot(portal.getAxisW()), offset.dot(portal.getAxisH()), 0.0);
    }

    private static void cross(final ServerPlayer player, final Entity seat, final IPStraddleSessions.Session session) {
        Proxy ready = BY_PLAYER.get(player.getUUID());
        if (ready != null && ready.standby && (!ready.portal.equals(session.portal.getUUID())
            || !ready.ship.equals(session.ship.getUniqueId()) || ready.entity.isRemoved())) {
            drop(player.server, ready, "standby made at another portal");
            ready = null;
        }
        if (ready == null) {
            // the ship got here within a tick or two of touching the plane: made now, its client waits for it
            standBy(player, seat, session);
            ready = BY_PLAYER.get(player.getUUID());
        }
        if (ready != null && ready.standby) {
            crossOnClient(player, ready, session);
            return;
        }
        final ServerLevel dest = session.dest;
        final IPPortalSimilarity isometry = session.map;
        final Vec3 feet = player.position();
        final Vec3 plot = riderPlace(session.ship, seat, player);
        final Vec3 target = isometry.mapPoint(feet);
        final Vec3 look = isometry.mapDirection(player.getLookAngle());
        final BlockPos seatPos = seat.blockPosition();

        // unlinked without vanilla's dismount placement (the player is moved right after)
        player.removeVehicle();
        ServerTeleportationManager.of(player.server).forceTeleportPlayer(player, dest.dimension(), target);
        if (player.level() != dest) {
            LOGGER.warn("[IPStraddle] could not move seated player {} through portal {}; left standing", player.getGameProfile().getName(),
                session.portal.getUUID());
            return;
        }
        setLook(player, look);
        final double factor = IPShipRiderCarry.scaleFactor(session.portal);
        IPShipRiderCarry.scaleThrough(player, factor);

        final Display.BlockDisplay entity = EntityType.BLOCK_DISPLAY.create(dest);
        if (entity == null) {
            return;
        }
        entity.moveTo(target.x, target.y, target.z, 0.0f, 0.0f);
        entity.addTag(IPSeatProxies.TAG);
        IPSeatProxies.add(entity.getUUID(), false);
        dest.addFreshEntity(entity);
        final Proxy proxy = new Proxy(player.getUUID(), session.ship.getUniqueId(), session.source.dimension(), seatPos,
            plot, isometry, session.origin, session.normal, factor, entity);
        BY_PLAYER.put(proxy.player, proxy);
        BY_ENTITY.put(entity.getUUID(), proxy);
        player.startRiding(entity, true);

        final Quaterniondc q = isometry.rotation();
        McRemoteProcedureCall.tellClientToInvoke(player, CLIENT + "begin", entity.getUUID(), proxy.ship, proxy.shipDim, proxy.riderPlot,
            isometry.origin(), isometry.dest(), new DQuaternion(q.x(), q.y(), q.z(), q.w()), isometry.scale());
        LOGGER.info("[IPStraddle] {} seated on ship {} went through portal {} ({} -> {})", player.getGameProfile().getName(),
            proxy.ship, session.portal.getUUID(), proxy.shipDim.location(), dest.dimension().location());
    }

    /**
     * {@code player} sits on a ship straddling the session's portal, eyes not through yet: a proxy is made for them in
     * the destination now, where their seat is mapped, so that it is on their client when they go through
     * ({@link #crossOnClient}).
     */
    private static void standBy(final ServerPlayer player, final Entity seat, final IPStraddleSessions.Session session) {
        final ServerLevel dest = session.dest;
        final IPPortalSimilarity isometry = session.map;
        final Vec3 feet = player.position();
        final Vec3 plot = riderPlace(session.ship, seat, player);
        final Vec3 target = isometry.mapPoint(feet);
        final Display.BlockDisplay entity = EntityType.BLOCK_DISPLAY.create(dest);
        if (entity == null) {
            return;
        }
        entity.moveTo(target.x, target.y, target.z, 0.0f, 0.0f);
        entity.addTag(IPSeatProxies.TAG);
        IPSeatProxies.add(entity.getUUID(), false);
        dest.addFreshEntity(entity);
        final Proxy proxy = new Proxy(player.getUUID(), session.ship.getUniqueId(), session.source.dimension(), seat.blockPosition(),
            plot, isometry, session.origin, session.normal, IPShipRiderCarry.scaleFactor(session.portal), entity);
        proxy.standby = true;
        proxy.createdTick = player.server.getTickCount();
        proxy.portal = session.portal.getUUID();
        proxy.destDim = dest.dimension();
        BY_PLAYER.put(proxy.player, proxy);
        BY_ENTITY.put(entity.getUUID(), proxy);
        final Quaterniondc q = isometry.rotation();
        McRemoteProcedureCall.tellClientToInvoke(player, CLIENT + "standby", entity.getUUID(), proxy.ship, proxy.shipDim, proxy.riderPlot,
            isometry.origin(), isometry.dest(), new DQuaternion(q.x(), q.y(), q.z(), q.w()), isometry.scale(), proxy.destDim);
    }

    /**
     * Takes {@code player} through onto their standby proxy without a forced teleport: the server moves them as IP does
     * for a client's own crossing, and tells their client ({@code IPStraddleSeatsClient.RemoteCallables.crossNow}), which
     * moves them onto the proxy at the seat's place as the client draws it. Forced, the client took the server's place of
     * the ship, a few ticks ahead of the drawn one, and the proxy's spawn came several frames after: the camera jumped up
     * to 4 blocks and sat on nothing past the plane meanwhile.
     */
    private static void crossOnClient(final ServerPlayer player, final Proxy proxy, final IPStraddleSessions.Session session) {
        final ServerLevel dest = session.dest;
        final Vec3 target = proxy.isometry.mapPoint(player.position());
        // the look stays as it is: on the proxy it counts in the ship's frame, turned through the portal, as it does on
        // the seat in the ship's (MixinEntitySubLevelRotationHelper_SeatProxy)
        player.removeVehicle();
        ServerTeleportationManager.of(player.server).teleportPlayer(player, dest.dimension(), target.add(0.0, player.getEyeHeight(), 0.0));
        if (player.level() != dest) {
            LOGGER.warn("[IPStraddle] could not move seated player {} through portal {}; left standing", player.getGameProfile().getName(),
                session.portal.getUUID());
            drop(player.server, proxy, "could not move the player");
            return;
        }
        IPShipRiderCarry.scaleThrough(player, proxy.scaleFactor);
        proxy.standby = false;
        proxy.crossedTick = player.server.getTickCount();
        proxy.entity.setPos(target);
        ((qouteall.imm_ptl.core.ducks.IEServerPlayerEntity) player).ip_startRidingWithoutTeleportRequest(proxy.entity);
        McRemoteProcedureCall.tellClientToInvoke(player, CLIENT + "crossNow", proxy.entity.getUUID());
        LOGGER.info("[IPStraddle] {} seated on ship {} went through portal {} ({} -> {}) onto a standby proxy", player.getGameProfile().getName(),
            proxy.ship, session.portal.getUUID(), proxy.shipDim.location(), dest.dimension().location());
    }

    // ---- while through

    private static void maintain(final MinecraftServer server, final Proxy proxy) {
        final ServerPlayer player = server.getPlayerList().getPlayer(proxy.player);
        if (player == null || !player.isAlive()) {
            drop(server, proxy, "player gone");
            return;
        }
        if (proxy.standby) {
            maintainStandby(server, proxy, player);
            return;
        }
        if (proxy.arrivedTick >= 0) {
            maintainArrived(server, proxy, player);
            return;
        }
        if (player.getVehicle() != proxy.entity) {
            // got off (onto the far half), or moved by something else
            drop(server, proxy, "got off");
            return;
        }
        final ServerLevel source = server.getLevel(proxy.shipDim);
        final SubLevel ship = shipOf(source, proxy.ship);
        if (ship == null) {
            player.stopRiding();
            drop(server, proxy, "ship gone");
            return;
        }
        // the eye in the ship's world, where its seat puts it (not where the rider is: on a fast ship Sable seats them a
        // tick behind)
        final double sourceEye = player.getEyeHeight() / proxy.isometry.scale();
        final Vec3 eye = eyeOf(ship, proxy, sourceEye);
        if (!IPStraddleSessions.anyOfShip(proxy.ship)) {
            // the ship straddles nothing any more (its portal gone, or it slid out of the opening) without being handed
            // off: the seat is in its own world, and the proxy would follow a far half that is not there
            comeBack(server, proxy, player, source, eye.subtract(0.0, sourceEye, 0.0));
            return;
        }
        final double depth = eye.subtract(proxy.origin).dot(proxy.normal);
        final boolean justCrossed = proxy.crossedTick >= 0 && server.getTickCount() - proxy.crossedTick < RETURN_SETTLE_TICKS;
        if (depth < -RETURN_MARGIN && !(proxy.early && sessionHandingOff(proxy)) && !(justCrossed && depth > -RETURN_SETTLED_MARGIN)) {
            comeBack(server, proxy, player, source, eye.subtract(0.0, sourceEye, 0.0));
            return;
        }
        proxy.entity.setPos(placeOf(ship, proxy, player.getEyeHeight()));
    }

    /** A standby proxy follows its seat, mapped, while its rider sits there and the session lasts. */
    private static void maintainStandby(final MinecraftServer server, final Proxy proxy, final ServerPlayer player) {
        final SubLevel ship = shipOf(server.getLevel(proxy.shipDim), proxy.ship);
        final Entity vehicle = player.getVehicle();
        final boolean[] session = {false};
        IPStraddleSessions.forEach(s -> session[0] |= s.ship.getUniqueId().equals(proxy.ship) && s.portal.getUUID().equals(proxy.portal));
        if (ship == null || vehicle == null || Sable.HELPER.getContaining(vehicle) != ship || !session[0]) {
            drop(server, proxy, "standby not used");
            return;
        }
        proxy.entity.setPos(placeOf(ship, proxy, player.getEyeHeight() * proxy.isometry.scale()));
    }

    /**
     * The ship arrived where the proxy is: the proxy places its rider on the arrived ship until the rider's client has
     * that ship ({@code RemoteCallables.seatReady}) and takes its seat, then stays a few ticks so that its removal does
     * not reach the client before the seat does.
     */
    private static void maintainArrived(final MinecraftServer server, final Proxy proxy, final ServerPlayer player) {
        final int now = server.getTickCount();
        if (player.getVehicle() != proxy.entity) {
            if (proxy.leftTick < 0) {
                proxy.leftTick = now;
            }
            if (now - proxy.leftTick >= LEFT_PROXY_TICKS) {
                drop(server, proxy, player.getVehicle() == null ? "got off on the arrived ship" : "seated on the arrived ship");
            }
            return;
        }
        final SubLevel ship = shipOf(server.getLevel(proxy.shipDim), proxy.ship);
        if (ship == null) {
            player.stopRiding();
            drop(server, proxy, "ship gone");
            return;
        }
        proxy.entity.setPos(placeOf(ship, proxy, player.getEyeHeight()));
        if (now - proxy.arrivedTick > SEAT_WAIT_TICKS) {
            takeSeat(server, proxy, player, "the client did not report the arrived ship within " + SEAT_WAIT_TICKS + " ticks");
        }
    }

    /**
     * Seats the rider of an arrived proxy on its seat of the arrived ship without the position packet a sit sends
     * ({@code ServerPlayer.startRiding} teleports the rider, which Sable turns into plot coordinates): the client keeps
     * the rider where the proxy placed it, the same place, and the seat takes over.
     */
    private static void takeSeat(final MinecraftServer server, final Proxy proxy, final ServerPlayer player, final String why) {
        final ServerLevel level = server.getLevel(proxy.shipDim);
        if (level != null && player.level() == level && IPShipCreateCompat.sitDownQuietly(level, proxy.seatPos, player)) {
            proxy.leftTick = server.getTickCount();
            return;
        }
        player.removeVehicle();
        if (level != null && player.level() == level) {
            sit(level, proxy.seatPos, player);
        }
        LOGGER.info("[IPStraddle] {} seated on the arrived ship {} with a sit ({})", player.getGameProfile().getName(), proxy.ship, why);
        drop(server, proxy, "could not take the seat quietly");
    }

    /** Whether the proxy's session still has its ship about to be handed off (a rider who went through early waits). */
    private static boolean sessionHandingOff(final Proxy proxy) {
        final boolean[] near = {false};
        IPStraddleSessions.forEach(session -> {
            if (session.ship.getUniqueId().equals(proxy.ship) && session.portal.getUUID().equals(proxy.portal)) {
                near[0] = handOffNear(session);
            }
        });
        return near[0];
    }

    private static void comeBack(final MinecraftServer server, final Proxy proxy, final ServerPlayer player, final ServerLevel source,
                                 final Vec3 feet) {
        final Vec3 look = proxy.isometry.unmapDirection(player.getLookAngle());
        player.removeVehicle();
        ServerTeleportationManager.of(server).forceTeleportPlayer(player, source.dimension(), feet);
        setLook(player, look);
        IPShipRiderCarry.scaleThrough(player, 1.0 / proxy.scaleFactor);
        sit(source, proxy.seatPos, player);
        drop(server, proxy, "came back through the portal with the seat");
    }

    /**
     * {@code shipId} was handed off from {@code source} to {@code dest}: riders through the portal with it take their seat
     * again, now in the destination.
     */
    public static void onHandedOff(final ServerLevel source, final ServerLevel dest, final UUID shipId, final IPSableBridge.Moved moved) {
        for (final Proxy proxy : new ArrayList<>(BY_PLAYER.values())) {
            if (!proxy.ship.equals(shipId)) {
                continue;
            }
            final ServerPlayer player = dest.getServer().getPlayerList().getPlayer(proxy.player);
            if (player != null && player.getVehicle() == proxy.entity && proxy.arrivedTick < 0 && player.level() == dest) {
                // the proxy follows the arrived ship until the rider's client has it (maintainArrived)
                proxy.arrivedTick = dest.getServer().getTickCount();
                proxy.shipDim = dest.dimension();
                proxy.seatPos = proxy.seatPos.offset(moved.shift());
                proxy.riderPlot = proxy.riderPlot.add(moved.shift().getX(), moved.shift().getY(), moved.shift().getZ());
                proxy.isometry = IPPortalSimilarity.IDENTITY;
                McRemoteProcedureCall.tellClientToInvoke(player, CLIENT + "arrived", proxy.entity.getUUID(), proxy.shipDim,
                    proxy.riderPlot, proxy.seatPos);
                continue;
            }
            if (player != null && player.getVehicle() == proxy.entity) {
                player.removeVehicle();
                if (player.level() == dest) {
                    sit(dest, proxy.seatPos.offset(moved.shift()), player);
                }
            }
            drop(dest.getServer(), proxy, "ship crossed");
        }
    }

    private static void sit(final ServerLevel level, final BlockPos seatPos, final ServerPlayer player) {
        if (!IPShipCreateCompat.sitDown(level, seatPos, player)) {
            IPShipRiderCarry.queueSit(level.dimension(), seatPos, player.getUUID());
        }
    }

    private static void drop(final MinecraftServer server, final Proxy proxy, final String reason) {
        BY_PLAYER.remove(proxy.player);
        BY_ENTITY.remove(proxy.entity.getUUID());
        IPSeatProxies.remove(proxy.entity.getUUID(), false);
        proxy.entity.discard();
        final ServerPlayer player = server.getPlayerList().getPlayer(proxy.player);
        if (player != null) {
            McRemoteProcedureCall.tellClientToInvoke(player, CLIENT + "end", proxy.entity.getUUID());
        }
        LOGGER.info("[IPStraddle] seat proxy of {} on ship {} ended: {}", player != null ? player.getGameProfile().getName() : proxy.player,
            proxy.ship, reason);
    }

    // ---- placing the rider

    /**
     * @return the orientation a rider of the proxy {@code vehicle} inherits (server): its ship's, by {@code provider},
     * turned through the portal; null when it is no proxy or its ship is gone
     */
    @Nullable
    public static org.joml.Quaterniond orientation(final Entity vehicle, final java.util.function.Function<SubLevel, dev.ryanhcode.sable.companion.math.Pose3dc> provider) {
        final Proxy proxy = BY_ENTITY.get(vehicle.getUUID());
        if (proxy == null || vehicle.getServer() == null) {
            return null;
        }
        final SubLevel ship = shipOf(vehicle.getServer().getLevel(proxy.shipDim), proxy.ship);
        return ship == null ? null : new org.joml.Quaterniond(proxy.isometry.rotation()).mul(provider.apply(ship).orientation());
    }

    /**
     * @return where a seat proxy places its rider (server side): the seat's spot, mapped through the portal; null when
     * {@code entity} is no proxy or its ship is gone
     */
    @Nullable
    public static Vec3 riderPosition(final Entity entity, final Entity rider) {
        final Proxy proxy = BY_ENTITY.get(entity.getUUID());
        if (proxy == null || entity.getServer() == null) {
            return null;
        }
        final SubLevel ship = shipOf(entity.getServer().getLevel(proxy.shipDim), proxy.ship);
        return ship == null ? null : placeOf(ship, proxy, rider.getEyeHeight());
    }

    /** The rider's eye in the ship's world: their seat's place plus {@code eyeHeight} in the plot, through the pose. */
    private static Vec3 eyeOf(final SubLevel ship, final Proxy proxy, final double eyeHeight) {
        return ship.logicalPose().transformPosition(proxy.riderPlot.add(0.0, eyeHeight, 0.0));
    }

    /**
     * Where the proxy places its rider (feet, in the proxy's world): by the eye, as Sable seats a rider on a ship
     * ({@code kickRidingEntity}: the eye through the pose, the eye height taken off upright), the eye mapped through the
     * portal. {@code eyeHeight} is the rider's, in the proxy's world.
     */
    private static Vec3 placeOf(final SubLevel ship, final Proxy proxy, final double eyeHeight) {
        return proxy.isometry.mapPoint(eyeOf(ship, proxy, eyeHeight / proxy.isometry.scale())).subtract(0.0, eyeHeight, 0.0);
    }

    /**
     * @return where {@code seat} places {@code rider} in its ship's plot: a Create seat's own place, else (another mod's
     * seat) the rider's place, which on a moving ship can be a tick behind the seat
     */
    private static Vec3 riderPlace(final SubLevel ship, final Entity seat, final ServerPlayer rider) {
        final Vec3 place = IPShipCreateCompat.seatPlace(seat, rider);
        return place != null ? place : ship.logicalPose().transformPositionInverse(rider.position());
    }

    @Nullable
    private static SubLevel shipOf(@Nullable final ServerLevel level, final UUID id) {
        final SubLevelContainer container = level == null ? null : SubLevelContainer.getContainer(level);
        final SubLevel ship = container == null ? null : container.getSubLevel(id);
        return ship == null || ship.isRemoved() ? null : ship;
    }

    public static final class RemoteCallables {
        private RemoteCallables() {
        }

        /**
         * The rider's client could not move them onto their proxy ({@code crossNow}): it does not have it. The server's
         * place is sent, as the forced crossing does.
         */
        public static void crossFailed(final ServerPlayer player, final UUID entity) {
            final Proxy proxy = BY_PLAYER.get(player.getUUID());
            if (proxy == null || !proxy.entity.getUUID().equals(entity) || player.getVehicle() != proxy.entity) {
                return;
            }
            final Vec3 at = player.position();
            player.removeVehicle();
            ServerTeleportationManager.of(player.server).forceTeleportPlayer(player, player.level().dimension(), at);
            player.startRiding(proxy.entity, true);
            final Quaterniondc q = proxy.isometry.rotation();
            McRemoteProcedureCall.tellClientToInvoke(player, CLIENT + "begin", proxy.entity.getUUID(), proxy.ship, proxy.shipDim, proxy.riderPlot,
                proxy.isometry.origin(), proxy.isometry.dest(), new DQuaternion(q.x(), q.y(), q.z(), q.w()), proxy.isometry.scale());
            LOGGER.info("[IPStraddle] the client of {} did not have their seat proxy; moved them onto it from the server",
                player.getGameProfile().getName());
        }

        /** The rider's client has the ship its proxy follows, arrived, with the seat's block: the rider takes the seat. */
        public static void seatReady(final ServerPlayer player, final UUID entity) {
            final Proxy proxy = BY_PLAYER.get(player.getUUID());
            if (proxy != null && proxy.entity.getUUID().equals(entity) && proxy.arrivedTick >= 0 && player.getVehicle() == proxy.entity) {
                takeSeat(player.server, proxy, player, "the client has the arrived ship");
            }
        }
    }

    private static void setLook(final ServerPlayer player, final Vec3 look) {
        final double horizontal = Math.sqrt(look.x * look.x + look.z * look.z);
        player.setYRot((float) Math.toDegrees(Math.atan2(-look.x, look.z)));
        player.setXRot((float) Math.toDegrees(Math.atan2(-look.y, horizontal)));
    }
}
