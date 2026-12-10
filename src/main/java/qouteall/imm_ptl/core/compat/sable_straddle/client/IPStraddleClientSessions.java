/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 * Follows IPSable 0.5.0's IplStraddleSessionStore by r2smith141 (Apache License 2.0).
 */
package qouteall.imm_ptl.core.compat.sable_straddle.client;

import com.mojang.logging.LogUtils;
import de.nick1st.imm_ptl.events.ClientCleanupEvent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Quaterniond;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.IPGlobal;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.sable_straddle.IPPortalIsometry;
import qouteall.imm_ptl.core.compat.sable_straddle.IPPortalSimilarity;
import qouteall.imm_ptl.core.compat.sable_straddle.IPShipScale;
import qouteall.q_misc_util.my_util.DQuaternion;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The client's copy of the server's straddle sessions (docs/lessons/straddle-rendering.md), filled by
 * {@code IPStraddleSync} over IP's remote procedure calls. Render thread only.
 */
public final class IPStraddleClientSessions {
    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * One ship straddling one portal.
     *
     * @param shipDim the dimension the ship belongs to (its client sub-level lives in that client level)
     * @param origin  a point of the portal plane, in the ship's dimension
     * @param normal  the source-to-destination unit normal of the plane
     * @param halfW   half the opening's width, in the ship's dimension ({@code map.mapLength} for the destination)
     * @param map     maps the ship's dimension into {@code destDim} through the portal, scale included
     */
    public record Session(UUID ship, ResourceKey<Level> shipDim, UUID portal, ResourceKey<Level> destDim, Vec3 origin,
                          Vec3 normal, Vec3 axisW, Vec3 axisH, double halfW, double halfH, IPPortalSimilarity map) {
        /**
         * @return the plane in the destination, as a point and the normal pointing into the destination world (away
         * from the portal, towards where the far half is)
         */
        public Vec3 destOrigin() {
            return this.map.mapPoint(this.origin);
        }

        public Vec3 destNormal() {
            return this.map.mapDirection(this.normal);
        }
    }

    private record Key(UUID ship, UUID portal) {
    }

    /**
     * A session at a portal mounted on a ship (docs/lessons/ship-mounted-portals.md): its geometry follows the
     * carriers as drawn ({@code IPStraddleSync.sendMount} for the invariants). A side without a carrier is fixed.
     */
    private record Mount(boolean hasSource, UUID source, ResourceKey<Level> sourceDim,
                         boolean hasDest, UUID dest, ResourceKey<Level> destDim, Vec3 plotOrigin,
                         Vec3 plotNormal, Vec3 plotAxisW, Vec3 plotAxisH, Vec3 kDest, Quaterniond kRotation,
                         double plotScale, double plotHalfW, double plotHalfH) {
    }

    private static final Map<Key, Mount> MOUNTS = new HashMap<>();

    /**
     * The session as it is to be drawn now: unchanged for a still portal; for a mounted one, recomputed from the
     * carriers' render poses (the ones Sable draws them with this frame), so the cut and the far half stay on the moving
     * portal: {@code P = D ∘ K ∘ S⁻¹}. Without a carrier on this client, the server's last geometry. For a portal that
     * moves by itself, the portal as this client draws it ({@link #asDrawn}).
     */
    private static Session current(final Key key, final Session session) {
        final Mount mount = MOUNTS.get(key);
        if (mount == null) {
            return asDrawn(session);
        }
        final dev.ryanhcode.sable.companion.math.Pose3dc source = mount.hasSource() ? renderPose(mount.sourceDim(), mount.source()) : null;
        final dev.ryanhcode.sable.companion.math.Pose3dc dest = mount.hasDest() ? renderPose(mount.destDim(), mount.dest()) : null;
        if ((mount.hasSource() && source == null) || (mount.hasDest() && dest == null)) {
            return session;
        }
        final Quaterniond rotation = dest == null ? new Quaterniond() : new Quaterniond(dest.orientation());
        rotation.mul(mount.kRotation());
        if (source != null) {
            rotation.mul(new Quaterniond(source.orientation()).conjugate());
        }
        rotation.normalize();
        final Vec3 origin = source == null ? mount.plotOrigin() : source.transformPosition(mount.plotOrigin());
        final Vec3 far = dest == null ? mount.kDest() : dest.transformPosition(mount.kDest());
        // a carrier Create: Pocket Sized scales: its pose's normals come out s long, and the portal's scale is the
        // plot-space one times the two sides' scales as drawn (both follow Pym's client scale as it changes)
        final double sourceScale = source == null ? 1.0 : IPShipScale.of(source);
        final double destScale = dest == null ? 1.0 : IPShipScale.of(dest);
        return new Session(session.ship(), session.shipDim(), session.portal(), session.destDim(), origin,
                source == null ? mount.plotNormal() : source.transformNormal(mount.plotNormal()).normalize(),
                source == null ? mount.plotAxisW() : source.transformNormal(mount.plotAxisW()).normalize(),
                source == null ? mount.plotAxisH() : source.transformNormal(mount.plotAxisH()).normalize(),
                // the opening grows and shrinks with its carrier (Create: Pocket Sized): half sizes in the carrier's
                // units times its scale as drawn (the session's were the size when it began)
                source == null ? session.halfW() : mount.plotHalfW() * sourceScale,
                source == null ? session.halfH() : mount.plotHalfH() * sourceScale,
                new IPPortalSimilarity(new IPPortalIsometry(origin, far, rotation), mount.plotScale() * destScale / sourceScale));
    }

    /**
     * {@code session} at its portal as this client draws it this frame. The server sends a session's geometry once a
     * tick, while IP moves a portal on the client every frame: an animation driver (a mod's sliding door or opening
     * portal, {@code /portal animation}) or IP's own tween after a move or resize (ten ticks, unless the portal turns it
     * off). The ship is drawn between ticks too, so with the server's geometry the cut stepped along the moving portal
     * and its seam jittered. A portal this client does not have, or that is where the server last put it, keeps the
     * session as it is.
     */
    private static Session asDrawn(final Session session) {
        final net.minecraft.client.multiplayer.ClientLevel level = qouteall.imm_ptl.core.ClientWorldLoader.getOptionalWorld(session.shipDim());
        if (level == null
                || !(qouteall.imm_ptl.core.McHelper.getEntityByUUID(level, session.portal()) instanceof final qouteall.imm_ptl.core.portal.Portal portal)
                || portal.isRemoved() || portal.getDestDim() != session.destDim()) {
            return session;
        }
        final Vec3 origin = portal.getOriginPos();
        final Vec3 normal = portal.getNormal().scale(-1.0);
        final double halfW = portal.getWidth() * 0.5;
        final double halfH = portal.getHeight() * 0.5;
        if (origin.distanceToSqr(session.origin()) <= DRAWN_SAME * DRAWN_SAME && normal.distanceToSqr(session.normal()) <= DRAWN_SAME * DRAWN_SAME
                && portal.getAxisW().distanceToSqr(session.axisW()) <= DRAWN_SAME * DRAWN_SAME
                && Math.abs(halfW - session.halfW()) <= DRAWN_SAME && Math.abs(halfH - session.halfH()) <= DRAWN_SAME
                && portal.getDestPos().distanceToSqr(session.destOrigin()) <= DRAWN_SAME * DRAWN_SAME) {
            return session;
        }
        // the server's map is rigid within IP's tolerance of 1 (IPStraddleSessions.mapOf), so is this one
        final IPPortalSimilarity map = Math.abs(portal.getScale() - 1.0) <= 1.0E-4
                ? IPPortalSimilarity.rigid(IPPortalIsometry.of(portal)) : IPPortalSimilarity.of(portal);
        return new Session(session.ship(), session.shipDim(), session.portal(), session.destDim(), origin, normal,
                portal.getAxisW(), portal.getAxisH(), halfW, halfH, map);
    }

    /** How close [blocks] the drawn portal must be to the server's geometry to count as where the server put it. */
    private static final double DRAWN_SAME = 1.0e-6;

    /** A carrier's render pose on this client, or null when it is not here. */
    @org.jetbrains.annotations.Nullable
    private static dev.ryanhcode.sable.companion.math.Pose3dc renderPose(final ResourceKey<Level> dimension, final UUID carrier) {
        final net.minecraft.client.multiplayer.ClientLevel level = qouteall.imm_ptl.core.ClientWorldLoader.getOptionalWorld(dimension);
        final dev.ryanhcode.sable.api.sublevel.SubLevelContainer container =
                level == null ? null : dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
        return container != null && container.getSubLevel(carrier) instanceof final dev.ryanhcode.sable.sublevel.ClientSubLevel ship
                && !ship.isRemoved() ? ship.renderPose() : null;
    }

    private static void addCurrent(final List<Session> out, final Map<Key, Session> sessions) {
        for (final Map.Entry<Key, Session> entry : sessions.entrySet()) {
            if (!copyMovedOn(entry.getKey(), entry.getValue())) {
                out.add(current(entry.getKey(), entry.getValue()));
            }
        }
    }

    /**
     * How long an ended session still cuts its ship: the client draws ships at an interpolated pose that trails the
     * server's, so a ship whose session just ended (backed out, or handed off and about to be removed here) can
     * still be drawn straddling for a few ticks.
     */
    private static final long RETIRED_MILLIS = 1000L;

    private static final Map<Key, Session> SESSIONS = new HashMap<>();
    /** Ended sessions, with the time they stop being drawn. */
    private static final Map<Key, Long> RETIRED_UNTIL = new HashMap<>();
    private static final Map<Key, Session> RETIRED = new HashMap<>();
    /** Ships whose last session ended in a hand-off, with the time it was reported. */
    private static final Map<UUID, Long> HANDED_OFF = new HashMap<>();
    /** For {@link #HANDED_OFF}: the dimension the ship was handed off from. */
    private static final Map<UUID, ResourceKey<Level>> HANDED_OFF_FROM = new HashMap<>();
    /**
     * Sessions at a portal into the ship's own dimension: the plot of the copy that straddled, as tracked here. A
     * hand-off within one level reloads the ship there with the same UUID in another plot
     * ({@code IPSableBridge.reloadInDestination}); every user of the sessions finds the ship by UUID, so the session
     * would cut the new copy and draw it as a far half, through the portal once more, a portal's distance from where it
     * is: for the second a retired session lasts, and for the moment between the arrival of the new
     * copy and our end message, which come by separate paths (a flicker as the ship went fully through). Such a session
     * is drawn only while the ship's copy here is in that plot; Sable tracking the ship again keeps the plot.
     */
    private static final Map<Key, ChunkPos> STRADDLING_PLOT = new HashMap<>();

    private IPStraddleClientSessions() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ClientCleanupEvent.class, e -> {
            SESSIONS.clear();
            MOUNTS.clear();
            RETIRED.clear();
            RETIRED_UNTIL.clear();
            HANDED_OFF.clear();
            HANDED_OFF_FROM.clear();
            STRADDLING_PLOT.clear();
            IPStraddleHandoffLatch.clear();
        });
        NeoForge.EVENT_BUS.addListener(IPGlobal.PostClientTickEvent.class, e -> IPStraddleHandoffLatch.tick());
        NeoForge.EVENT_BUS.addListener(IPGlobal.PostClientTickEvent.class, e -> IPStraddleParticles.tick());
        // also per frame: the new copy can become drawable between ticks, and both should not show at once
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, e -> IPStraddleHandoffLatch.tick());
    }

    /**
     * @return whether there is nothing to draw (no session, not even a recently ended one)
     */
    public static boolean isEmpty() {
        return SESSIONS.isEmpty() && RETIRED.isEmpty();
    }

    /**
     * @return the sessions to draw with: the active ones and the recently ended ones
     */
    public static List<Session> renderSessions() {
        pruneRetired();
        final List<Session> result = new ArrayList<>(SESSIONS.size() + RETIRED.size());
        addCurrent(result, SESSIONS);
        addCurrent(result, RETIRED);
        return result;
    }

    public static List<Session> renderSessionsOf(final dev.ryanhcode.sable.sublevel.SubLevel ship) {
        if (isEmpty()) {
            return List.of();
        }
        final List<Session> result = new ArrayList<>(1);
        for (final Session session : renderSessions()) {
            if (session.ship().equals(ship.getUniqueId()) && session.shipDim().equals(ship.getLevel().dimension())) {
                result.add(session);
            }
        }
        return result;
    }

    /**
     * @return the carriers of {@code session}'s portal when it is mounted on ships, with the portal's map between their
     * frames ({@code K} of {@link #current}), or null for a portal fixed at both sides
     */
    @Nullable
    public static qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleAPIImpl.Carriers carriersOf(final Session session) {
        final Mount mount = MOUNTS.get(new Key(session.ship(), session.portal()));
        return mount == null ? null : new qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleAPIImpl.Carriers(
                mount.hasSource() ? mount.source() : null, mount.hasDest() ? mount.dest() : null,
                new IPPortalSimilarity(new IPPortalIsometry(mount.plotOrigin(), mount.kDest(), mount.kRotation()), mount.plotScale()));
    }

    public static List<Session> renderSessionsInto(final ResourceKey<Level> dimension) {
        if (isEmpty()) {
            return List.of();
        }
        final List<Session> result = new ArrayList<>(1);
        for (final Session session : renderSessions()) {
            if (session.destDim().equals(dimension)) {
                result.add(session);
            }
        }
        return result;
    }

    /**
     * @return the ships of other dimensions whose far half is in {@code level} (active or recently ended sessions)
     */
    public static List<qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleCut.Projection> projectionsInto(final Level level) {
        if (isEmpty()) {
            return List.of();
        }
        final List<qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleCut.Projection> result = new ArrayList<>(1);
        for (final Session session : renderSessionsInto(level.dimension())) {
            if (session.shipDim().equals(level.dimension())) {
                continue;
            }
            final net.minecraft.client.multiplayer.ClientLevel shipLevel =
                    qouteall.imm_ptl.core.ClientWorldLoader.getOptionalWorld(session.shipDim());
            if (shipLevel == null) {
                continue;
            }
            final dev.ryanhcode.sable.api.sublevel.SubLevelContainer container =
                    dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(shipLevel);
            final dev.ryanhcode.sable.sublevel.SubLevel ship = container == null ? null : container.getSubLevel(session.ship());
            if (ship != null && !ship.isRemoved()) {
                result.add(new qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleCut.Projection(
                        ship, session.map(), session.destOrigin(), session.destNormal(), session.portal()));
            }
        }
        return result;
    }

    /**
     * @return {px, py, pz, nx, ny, nz} per session (active or recently ended) of {@code ship} out of its own dimension:
     * the side of its portal plane that is kept, {@code n . (x - p) >= 0}
     */
    public static List<double[]> keepPlanesOf(final dev.ryanhcode.sable.sublevel.SubLevel ship) {
        final List<double[]> planes = new ArrayList<>(1);
        for (final Session session : renderSessionsOf(ship)) {
            planes.add(new double[]{session.origin().x, session.origin().y, session.origin().z,
                    -session.normal().x, -session.normal().y, -session.normal().z});
        }
        for (final Session session : arrivedThrough(ship)) {
            final Vec3 origin = session.destOrigin();
            final Vec3 normal = session.destNormal();
            planes.add(new double[]{origin.x, origin.y, origin.z, normal.x, normal.y, normal.z});
        }
        return planes;
    }

    /**
     * The copy a hand-off brought out of a session's portal plays on the old copy's timeline, a tick or so behind the
     * server, so it is drawn where the ship was before it came through: whole and in front of the exit plane, by as
     * much as a tick's travel (blocks, at speed). That part is the old copy's, drawn in the world it left (its own
     * session's cut, then its far half); the new copy keeps only what is past the exit plane, kept on the far half's
     * side ({@link Session#destNormal}).
     *
     * @return the sessions (active or recently ended) {@code ship}'s copy here came out of: into its dimension from
     * another
     */
    public static List<Session> arrivedThrough(final dev.ryanhcode.sable.sublevel.SubLevel ship) {
        if (isEmpty()) {
            return List.of();
        }
        final ResourceKey<Level> dimension = ship.getLevel().dimension();
        List<Session> result = List.of();
        for (final Session session : renderSessions()) {
            if (session.ship().equals(ship.getUniqueId()) && session.destDim().equals(dimension)
                    && !session.shipDim().equals(dimension)) {
                if (result.isEmpty()) {
                    result = new ArrayList<>(1);
                }
                result.add(session);
            }
        }
        return result;
    }

    /**
     * @return whether {@code ship} (a copy in its own dimension) straddles, or just stopped straddling, a portal in a
     * way that may be a hand-off: a session of it is active, or its last one ended in a hand-off
     */
    public static boolean mayBeHandingOff(final dev.ryanhcode.sable.sublevel.SubLevel ship) {
        final Long handedOff = HANDED_OFF.get(ship.getUniqueId());
        // only the copy in the dimension the ship left: a removal misrouted to the destination must never hold the new copy
        if (handedOff != null && System.currentTimeMillis() - handedOff < 10_000L
                && ship.getLevel().dimension().equals(HANDED_OFF_FROM.get(ship.getUniqueId()))) {
            return true;
        }
        for (final Session session : SESSIONS.values()) {
            if (session.ship().equals(ship.getUniqueId()) && session.shipDim().equals(ship.getLevel().dimension())) {
                return true;
            }
        }
        return false;
    }

    private static void pruneRetired() {
        if (RETIRED.isEmpty()) {
            return;
        }
        final long now = System.currentTimeMillis();
        RETIRED_UNTIL.entrySet().removeIf(entry -> {
            final Session retired = RETIRED.get(entry.getKey());
            if ((retired == null || !copyMovedOn(entry.getKey(), retired))
                    && (entry.getValue() > now || IPStraddleHandoffLatch.isPending(entry.getKey().ship()))) {
                return false;
            }
            RETIRED.remove(entry.getKey());
            if (!SESSIONS.containsKey(entry.getKey())) {
                STRADDLING_PLOT.remove(entry.getKey());
                MOUNTS.remove(entry.getKey());
            }
            return true;
        });
    }

    /**
     * @return for a session into the ship's own dimension, whether the ship's copy there is in another plot than the one
     * that straddled (the copy a hand-off brought out of the far end); records the plot the first time a copy is seen
     */
    private static boolean copyMovedOn(final Key key, final Session session) {
        if (!session.shipDim().equals(session.destDim())) {
            return false;
        }
        final net.minecraft.client.multiplayer.ClientLevel level = qouteall.imm_ptl.core.ClientWorldLoader.getOptionalWorld(session.shipDim());
        final dev.ryanhcode.sable.api.sublevel.SubLevelContainer container =
                level == null ? null : dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(level);
        final dev.ryanhcode.sable.sublevel.SubLevel copy = container == null ? null : container.getSubLevel(key.ship());
        if (copy == null || copy.isRemoved()) {
            return false;
        }
        final ChunkPos plot = copy.getPlot().plotPos;
        final ChunkPos straddled = STRADDLING_PLOT.get(key);
        if (straddled == null) {
            if (SESSIONS.containsKey(key)) {
                STRADDLING_PLOT.put(key, plot);
            }
            return false;
        }
        if (straddled.equals(plot)) {
            return false;
        }
        return true;
    }

    public static final class RemoteCallables {
        private RemoteCallables() {
        }

        public static void begin(final UUID ship, final ResourceKey<Level> shipDim, final UUID portal,
                                 final ResourceKey<Level> destDim, final Vec3 origin, final Vec3 normal,
                                 final Vec3 axisW, final Vec3 axisH, final double halfW, final double halfH,
                                 final Vec3 dest, final DQuaternion rotation, final double scale) {
            final IPPortalSimilarity map = new IPPortalSimilarity(new IPPortalIsometry(origin, dest,
                    new Quaterniond(rotation.x, rotation.y, rotation.z, rotation.w).normalize()), scale);
            RETIRED.remove(new Key(ship, portal));
            RETIRED_UNTIL.remove(new Key(ship, portal));
            STRADDLING_PLOT.remove(new Key(ship, portal));
            // a mounted session's mount follows its begin in the same tick; one without (its carrier unloaded) has none
            MOUNTS.remove(new Key(ship, portal));
            SESSIONS.put(new Key(ship, portal),
                    new Session(ship, shipDim, portal, destDim, origin, normal, axisW, axisH, halfW, halfH, map));
            LOGGER.debug("[IPStraddle] client: ship {} straddles portal {} ({} -> {})", ship, portal, shipDim.location(), destDim.location());
        }

        public static void mount(final UUID ship, final UUID portal,
                                 final boolean hasSource, final UUID source, final ResourceKey<Level> sourceDim,
                                 final boolean hasDest, final UUID dest, final ResourceKey<Level> destDim,
                                 final Vec3 plotOrigin, final Vec3 plotNormal,
                                 final Vec3 plotAxisW, final Vec3 plotAxisH, final Vec3 kDest, final DQuaternion kRotation,
                                 final double plotScale, final double plotHalfW, final double plotHalfH) {
            MOUNTS.put(new Key(ship, portal), new Mount(hasSource, source, sourceDim, hasDest, dest, destDim, plotOrigin,
                    plotNormal, plotAxisW, plotAxisH, kDest,
                    new Quaterniond(kRotation.x, kRotation.y, kRotation.z, kRotation.w).normalize(), plotScale,
                    plotHalfW, plotHalfH));
        }

        public static void end(final UUID ship, final UUID portal, final boolean handedOff, final boolean portalGone) {
            final Key key = new Key(ship, portal);
            final Session ended = SESSIONS.remove(key);
            if (handedOff && ended != null) {
                HANDED_OFF.put(ship, System.currentTimeMillis());
                HANDED_OFF_FROM.put(ship, ended.shipDim());
            } else if (!handedOff) {
                HANDED_OFF.remove(ship);
                HANDED_OFF_FROM.remove(ship);
            }
            if (ended != null && !portalGone && !copyMovedOn(key, ended)) {
                // a session whose portal is gone ends at once: there is nothing to trail into
                RETIRED.put(key, ended);
                RETIRED_UNTIL.put(key, System.currentTimeMillis() + RETIRED_MILLIS);
            } else {
                STRADDLING_PLOT.remove(key);
            }
            LOGGER.debug("[IPStraddle] client: ship {} left portal {}{}", ship, portal, handedOff ? " (handed off)" : "");
        }
    }
}
