/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_straddle.client;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.compat.sable_straddle.IPPortalIsometry;
import qouteall.imm_ptl.core.compat.sable_straddle.IPPortalSimilarity;
import qouteall.imm_ptl.core.compat.sable_straddle.IPSeatProxiesClientAccess;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalUtils;
import qouteall.q_misc_util.my_util.DQuaternion;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Client side of seat proxies ({@code IPStraddleSeats}): the local rider is placed where its seat is drawn (the ship's
 * client pose mapped through the portal, as Sable places riders of a seat on a ship), and while the server, which runs
 * a few ticks ahead of what the client draws, has already moved the rider one way, the view is taken through the
 * portal the other way ({@link #viewCrossing}).
 */
public final class IPStraddleSeatsClient {
    /** How far in front of the plane the cross-portal view starts its ray to the head. */
    private static final double ORIGIN_OFFSET = 0.05;

    /** @param destDim where the proxy is, for a standby proxy (made ahead); null for one the server moved the rider onto */
    private record Proxy(UUID ship, ResourceKey<Level> shipDim, Vec3 riderPlot, IPPortalSimilarity isometry,
                         @Nullable ResourceKey<Level> destDim) {
    }

    @Nullable
    private static UUID pendingCross;
    /** When the server's {@code crossNow} came (nanoTime): the proxy is waited for a while if not here yet. */
    private static long pendingSince;
    private static final long PROXY_WAIT_NANOS = 300_000_000L;
    /** While {@link #performCross} moves the player: the look is kept as it is, not turned by the frame hooks. */
    private static boolean lookKept;

    public static boolean isLookKept() {
        return lookKept;
    }

    /** A look kept leaving an arrived proxy: its ship, when, and yaw, pitch, head and body (each with its previous). */
    @Nullable
    private static UUID keptLookShip;
    private static long keptLookNanos;
    private static final float[] KEPT_LOOK = new float[8];
    private static final long KEPT_LOOK_NANOS = 1_000_000_000L;

    /**
     * {@code player} is about to leave their vehicle: if it is a proxy following the arrived ship, their look is kept, to
     * be put back as it is once they sit on that ship's seat ({@link #restoreLook}). The proxy's frame is then the
     * seat's, so the look counts the same on both; turned out of one and into the other, it came out 90 to 100 degrees
     * off on a tumbling raft.
     *
     * @return whether the look was kept (and is not to be turned now)
     */
    public static boolean keepLookFromArrivedProxy(final LocalPlayer player) {
        final Entity vehicle = player.getVehicle();
        final Proxy proxy = vehicle == null ? null : PROXIES.get(vehicle.getUUID());
        if (proxy == null || !ARRIVALS.containsKey(vehicle.getUUID())) {
            return false;
        }
        keptLookShip = proxy.ship;
        keptLookNanos = System.nanoTime();
        KEPT_LOOK[0] = player.getYRot();
        KEPT_LOOK[1] = player.yRotO;
        KEPT_LOOK[2] = player.getXRot();
        KEPT_LOOK[3] = player.xRotO;
        KEPT_LOOK[4] = player.getYHeadRot();
        KEPT_LOOK[5] = player.yHeadRotO;
        KEPT_LOOK[6] = player.yBodyRot;
        KEPT_LOOK[7] = player.yBodyRotO;
        IPSeatProxiesClientAccess.pendingLook = true;
        return true;
    }

    /**
     * After the player got on a vehicle, and each frame while a kept look waits: on a seat of the ship the look was kept
     * from, it is put back (after Sable turned it into the ship's frame as if it counted in the world's).
     */
    public static void restoreLook() {
        if (keptLookShip == null) {
            IPSeatProxiesClientAccess.pendingLook = false;
            return;
        }
        if (System.nanoTime() - keptLookNanos > KEPT_LOOK_NANOS) {
            keptLookShip = null;
            IPSeatProxiesClientAccess.pendingLook = false;
            return;
        }
        final LocalPlayer player = Minecraft.getInstance().player;
        final Entity vehicle = player == null ? null : player.getVehicle();
        final SubLevel ship = vehicle == null ? null : dev.ryanhcode.sable.Sable.HELPER.getContainingClient(vehicle);
        if (ship == null || !ship.getUniqueId().equals(keptLookShip)) {
            return;
        }
        player.setYRot(KEPT_LOOK[0]);
        player.yRotO = KEPT_LOOK[1];
        player.setXRot(KEPT_LOOK[2]);
        player.xRotO = KEPT_LOOK[3];
        player.setYHeadRot(KEPT_LOOK[4]);
        player.yHeadRotO = KEPT_LOOK[5];
        player.yBodyRot = KEPT_LOOK[6];
        player.yBodyRotO = KEPT_LOOK[7];
        keptLookShip = null;
        IPSeatProxiesClientAccess.pendingLook = false;
    }

    /**
     * @return the orientation a rider of the proxy {@code vehicle} inherits: the arrived ship's once it is here, else the
     * ship's it stands for, by {@code provider}, turned through the portal; null when it is no proxy known here or its
     * ship is not on this client
     */
    @Nullable
    public static org.joml.Quaterniond orientation(final Entity vehicle,
                                                  final java.util.function.Function<SubLevel, dev.ryanhcode.sable.companion.math.Pose3dc> provider) {
        final Proxy proxy = PROXIES.get(vehicle.getUUID());
        if (proxy == null) {
            return null;
        }
        final Arrival arrival = ARRIVALS.get(vehicle.getUUID());
        if (arrival != null) {
            final ClientLevel level = ClientWorldLoader.getOptionalWorld(arrival.dim);
            final SubLevelContainer container = level == null ? null : SubLevelContainer.getContainer(level);
            final SubLevel arrived = container == null ? null : container.getSubLevel(proxy.ship);
            if (arrived != null && !arrived.isRemoved()) {
                return new org.joml.Quaterniond(provider.apply(arrived).orientation());
            }
        }
        final SubLevel ship = shipOf(proxy);
        return ship == null ? null : new org.joml.Quaterniond(proxy.isometry.rotation()).mul(provider.apply(ship).orientation());
    }

    /**
     * Each frame from IP's client teleportation, when the server took the player through onto their standby proxy
     * ({@code IPStraddleSeats.crossOnClient}): moved there now, at the place the seat is drawn, mapped through the portal,
     * this tick and the one before, so every frame between stays on the seat. If the server was ahead of the drawn ship,
     * the eyes are still behind the destination's plane for a few frames, where the view looks back through the portal
     * ({@link #viewCrossing}).
     */
    public static void performCross(final float partialTick) {
        final UUID id = pendingCross;
        final LocalPlayer player = Minecraft.getInstance().player;
        final Proxy proxy = id == null ? null : PROXIES.get(id);
        if (player == null || proxy == null || proxy.destDim == null) {
            return;
        }
        ClientLevel toWorld = null;
        for (final ClientLevel level : ClientWorldLoader.getClientWorlds()) {
            if (level.dimension() == proxy.destDim) {
                toWorld = level;
            }
        }
        Entity target = null;
        if (toWorld != null) {
            for (final Entity entity : toWorld.entitiesForRendering()) {
                if (entity.getUUID().equals(id)) {
                    target = entity;
                    break;
                }
            }
        }
        if (target == null && System.nanoTime() - pendingSince < PROXY_WAIT_NANOS) {
            return; // made in the tick the server took the player through: its spawn is on the way
        }
        IPSeatProxiesClientAccess.pendingCross = false;
        pendingCross = null;
        if (target == null || !(player.level() instanceof ClientLevel fromWorld)) {
            qouteall.q_misc_util.api.McRemoteProcedureCallClient.tellServerToInvoke(SERVER + "crossFailed", id);
            return;
        }
        // the look as it is: Sable counts a seat rider's yaw and pitch in the ship's frame, and a proxy's rider counts
        // theirs in the same ship's frame turned through the portal (MixinEntitySubLevelRotationHelper_SeatProxy)
        final float yRot = player.getYRot(), yRotO = player.yRotO, xRot = player.getXRot(), xRotO = player.xRotO;
        final float headRot = player.getYHeadRot(), headRotO = player.yHeadRotO, bodyRot = player.yBodyRot, bodyRotO = player.yBodyRotO;
        final Vec3 pos = proxy.isometry.mapPoint(player.position());
        final Vec3 old = proxy.isometry.mapPoint(new Vec3(player.xo, player.yo, player.zo));

        lookKept = true;
        try {
            player.stopRiding();
        } finally {
            lookKept = false;
        }
        if (fromWorld != toWorld) {
            qouteall.imm_ptl.core.teleportation.ClientTeleportationManager.changePlayerDimension(player, fromWorld, toWorld,
                pos.add(qouteall.imm_ptl.core.McHelper.getEyeOffset(player)));
        }
        qouteall.imm_ptl.core.McHelper.setPosAndLastTickPos(player, pos, old);
        qouteall.imm_ptl.core.McHelper.updateBoundingBox(player);
        player.startRiding(target, true);
        qouteall.imm_ptl.core.McHelper.setPosAndLastTickPos(player, pos, old);
        qouteall.imm_ptl.core.McHelper.updateBoundingBox(player);
        player.setYRot(yRot);
        player.yRotO = yRotO;
        player.setXRot(xRot);
        player.xRotO = xRotO;
        player.setYHeadRot(headRot);
        player.yHeadRotO = headRotO;
        player.yBodyRot = bodyRot;
        player.yBodyRotO = bodyRotO;
        qouteall.imm_ptl.core.render.context_management.RenderStates.updatePreRenderInfo(partialTick);
    }

    private static final Map<UUID, Proxy> PROXIES = new HashMap<>();

    /**
     * A proxy whose ship arrived in its world (the hand-off): it places its rider on the arrived ship, once this client has
     * it, at {@code riderPlot} of that ship's plot; until then on the ship it left, through the portal.
     */
    private static final class Arrival {
        final ResourceKey<Level> dim;
        final Vec3 riderPlot;
        final BlockPos seatPos;
        boolean reported;

        Arrival(final ResourceKey<Level> dim, final Vec3 riderPlot, final BlockPos seatPos) {
            this.dim = dim;
            this.riderPlot = riderPlot;
            this.seatPos = seatPos;
        }
    }

    private static final Map<UUID, Arrival> ARRIVALS = new HashMap<>();
    private static final String SERVER = "qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleSeats.RemoteCallables.";
    private static boolean listening;

    /** Each client tick from the first proxy on: tells the server when the ship a ridden proxy follows is here. */
    private static void listen() {
        if (!listening) {
            listening = true;
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(qouteall.imm_ptl.core.IPGlobal.PostClientTickEvent.class,
                e -> reportArrivals());
        }
    }

    /**
     * The local player rides a proxy whose ship arrived in the player's world: once the arrived ship and its seat's block
     * are on this client, the server is told, and seats the player there (the seat reaches the client with the player on
     * it in one go; before that, a seat on a ship the client does not have yet left the player standing).
     */
    private static void reportArrivals() {
        final LocalPlayer player = Minecraft.getInstance().player;
        final Entity vehicle = player == null ? null : player.getVehicle();
        final Arrival arrival = vehicle == null ? null : ARRIVALS.get(vehicle.getUUID());
        final Proxy proxy = vehicle == null ? null : PROXIES.get(vehicle.getUUID());
        if (arrival == null || proxy == null || arrival.reported || player.level().dimension() != arrival.dim) {
            return;
        }
        final SubLevelContainer container = SubLevelContainer.getContainer(player.level());
        final SubLevel ship = container == null ? null : container.getSubLevel(proxy.ship);
        if (ship == null || ship.isRemoved() || !player.level().isLoaded(arrival.seatPos) || player.level().getBlockState(arrival.seatPos).isAir()) {
            return;
        }
        arrival.reported = true;
        qouteall.q_misc_util.api.McRemoteProcedureCallClient.tellServerToInvoke(SERVER + "seatReady", vehicle.getUUID());
    }

    private IPStraddleSeatsClient() {
    }

    /**
     * @return where the proxy {@code entity} places its rider, or null when it is no proxy known here or its ship is not
     * on this client
     */
    @Nullable
    public static Vec3 riderPosition(final Entity entity, final Entity rider) {
        final Proxy proxy = PROXIES.get(entity.getUUID());
        final double eyeHeight = rider.getEyeHeight();
        final Arrival arrival = proxy == null ? null : ARRIVALS.get(entity.getUUID());
        if (arrival != null) {
            final ClientLevel level = ClientWorldLoader.getOptionalWorld(arrival.dim);
            final SubLevelContainer container = level == null ? null : SubLevelContainer.getContainer(level);
            final SubLevel arrived = container == null ? null : container.getSubLevel(proxy.ship);
            if (arrived != null && !arrived.isRemoved()) {
                return arrived.logicalPose().transformPosition(arrival.riderPlot.add(0.0, eyeHeight, 0.0)).subtract(0.0, eyeHeight, 0.0);
            }
        }
        final SubLevel ship = proxy == null ? null : shipOf(proxy);
        if (ship == null) {
            return null;
        }
        // by the eye, as Sable seats a rider on a ship, the eye mapped through the portal (IPStraddleSeats.placeOf)
        final Vec3 eye = ship.logicalPose().transformPosition(proxy.riderPlot.add(0.0, eyeHeight / proxy.isometry.scale(), 0.0));
        return proxy.isometry.mapPoint(eye).subtract(0.0, eyeHeight, 0.0);
    }

    /**
     * The local player rides a proxy and its head, as drawn, is still on this side of the destination's portal plane:
     * the server moved it through already. The view goes back through the portal into the ship's dimension.
     */
    @Nullable
    public static IPStraddleSeatView.Crossing viewCrossing(final float partialTick) {
        final LocalPlayer player = Minecraft.getInstance().player;
        final Entity vehicle = player == null ? null : player.getVehicle();
        final Proxy proxy = vehicle == null ? null : PROXIES.get(vehicle.getUUID());
        if (proxy == null) {
            return null;
        }
        final Vec3 eye = player.getEyePosition(partialTick);
        // by the ship's id and world, not its copy: a rider who went through at the hand-off still looks back once the
        // ship's copy there is gone (the session is kept a second after it ends)
        for (final IPStraddleClientSessions.Session session : IPStraddleClientSessions.renderSessions()) {
            if (!session.ship().equals(proxy.ship) || !session.shipDim().equals(proxy.shipDim)
                || !session.destDim().equals(player.level().dimension())) {
                continue;
            }
            final Vec3 normal = session.destNormal();
            final Vec3 offset = eye.subtract(session.destOrigin());
            final double depth = offset.dot(normal);
            if (depth >= 0.0 || Math.abs(offset.dot(session.map().mapDirection(session.axisW()))) > session.map().mapLength(session.halfW())
                || Math.abs(offset.dot(session.map().mapDirection(session.axisH()))) > session.map().mapLength(session.halfH())) {
                continue;
            }
            final Vec3 origin = eye.add(normal.scale(-depth + ORIGIN_OFFSET));
            final Portal portal = PortalUtils.raytracePortals(player.level(), origin, eye, true,
                candidate -> candidate.getDestDim().equals(proxy.shipDim)).map(hit -> hit.getFirst()).orElse(null);
            if (portal != null) {
                return new IPStraddleSeatView.Crossing(portal, origin);
            }
        }
        return null;
    }

    @Nullable
    private static SubLevel shipOf(final Proxy proxy) {
        final ClientLevel level = ClientWorldLoader.getOptionalWorld(proxy.shipDim);
        final SubLevelContainer container = level == null ? null : SubLevelContainer.getContainer(level);
        final SubLevel ship = container == null ? null : container.getSubLevel(proxy.ship);
        return ship == null || ship.isRemoved() ? null : ship;
    }

    public static final class RemoteCallables {
        private RemoteCallables() {
        }

        public static void begin(final UUID entity, final UUID ship, final ResourceKey<Level> shipDim, final Vec3 riderPlot,
                                 final Vec3 origin, final Vec3 dest, final DQuaternion rotation, final double scale) {
            PROXIES.put(entity, new Proxy(ship, shipDim, riderPlot, new IPPortalSimilarity(
                new IPPortalIsometry(origin, dest, new Quaterniond(rotation.x, rotation.y, rotation.z, rotation.w).normalize()), scale), null));
            IPSeatProxiesClientAccess.add(entity);
            listen();
        }

        /** A proxy made ahead for the local player, who sits on a straddling ship ({@code IPStraddleSeats.standBy}). */
        public static void standby(final UUID entity, final UUID ship, final ResourceKey<Level> shipDim, final Vec3 riderPlot,
                                   final Vec3 origin, final Vec3 dest, final DQuaternion rotation, final double scale,
                                   final ResourceKey<Level> destDim) {
            PROXIES.put(entity, new Proxy(ship, shipDim, riderPlot, new IPPortalSimilarity(
                new IPPortalIsometry(origin, dest, new Quaterniond(rotation.x, rotation.y, rotation.z, rotation.w).normalize()), scale), destDim));
            IPSeatProxiesClientAccess.add(entity);
            listen();
        }

        /** The server took the local player through onto that standby proxy: moved there in the next frame. */
        public static void crossNow(final UUID entity) {
            pendingCross = entity;
            pendingSince = System.nanoTime();
            IPSeatProxiesClientAccess.pendingCross = true;
        }

        public static void arrived(final UUID entity, final ResourceKey<Level> dim, final Vec3 riderPlot, final BlockPos seatPos) {
            if (PROXIES.containsKey(entity)) {
                ARRIVALS.put(entity, new Arrival(dim, riderPlot, seatPos));
            }
        }

        public static void end(final UUID entity) {
            PROXIES.remove(entity);
            ARRIVALS.remove(entity);
            IPSeatProxiesClientAccess.remove(entity);
        }
    }
}
