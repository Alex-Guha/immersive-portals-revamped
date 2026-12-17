/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 * Follows IPSable 0.5.0's IplAtlasStraddleSession by r2smith141 (Apache License 2.0), re-expressed for ships that
 * stay in their own level (no hosting dimension).
 */
package qouteall.imm_ptl.core.compat.sable_straddle;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import ipaeronautics.rapier.RapierExt;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortalAnchors;
import qouteall.imm_ptl.core.compat.sable_integration.IPPortalOpening;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.shape.PortalShape;
import qouteall.imm_ptl.core.portal.shape.SpecialFlatPortalShape;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Straddle sessions, one per (ship, portal) (docs/lessons/straddle-sessions.md). While a ship straddles a
 * portal its rigid body, still in its own level's chart, gains an image collider in the destination level's chart:
 * its own shape at its pose mapped through the portal. Contacts on the image act on the one real body, solved in the
 * same step. Two clip regions make the seam half-open:
 * <ul>
 *     <li>the body's own collider drops contacts past the source plane, inside the aperture (grown by
 *     {@value #APERTURE_MARGIN} on each side) and up to the ship's diagonal deep: the part through the portal no
 *     longer touches what is behind the portal in the source world;</li>
 *     <li>the image drops every contact before the destination plane: only the part past the plane touches the
 *     destination world ({@link #imageClipRegions}).</li>
 * </ul>
 * Sessions are server-only and never saved; a ship that is not straddling has no image and no clip regions.
 */
final class IPStraddleSessions {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Lateral growth of the clip apertures, as in IPSable (the same margin admits ships in the detector). */
    static final double APERTURE_MARGIN = 0.5;
    /** Tolerance before the plane: a contact a hair before the cut whose geometry is already past it is dropped. */
    private static final double CLIP_SKIN = 1.0e-3;
    /** A tick [s]. */
    private static final double TICK_SECONDS = 0.05;
    /** How much more [blocks] a tick's travel must reach before a session's clip regions are sent again. */
    private static final double TRAVEL_DEPTH_STEP = 0.25;

    record Key(UUID ship, UUID portal) {
    }

    static final class Session {
        final Key key;
        final ServerSubLevel ship;
        /**
         * The portal entity, looked up again by UUID when IP replaces it (its chunk unloaded and loaded:
         * {@link #followPortal}). Create Simurail reads it by accessor.
         */
        Portal portal;
        final ServerLevel source;
        final ServerLevel dest;
        final int bodyId;
        /** The portal's map into the destination, scale included; every use of the session's geometry goes through it. */
        IPPortalSimilarity map;
        /**
         * {@link #map}'s rigid part, kept as a field because Create Simurail reads it by accessor (the
         * {@code simurail-session-mixins} memory). Always {@code map.rigid()}.
         */
        IPPortalIsometry isometry;
        Vec3 normal;
        Vec3 origin;
        /** The opening the clip regions and the clients' geometry were last made for ({@link #refreshIfMoved}). */
        double width;
        double height;
        Vec3 axisW;
        Vec3 axisH;
        PortalShape shape;
        double[] realClip;
        long imageHandle = -1L;
        /** The ship's scale when its image was made ({@link #rebuildImageIfResized}). */
        double imageShipScale = 1.0;
        /** Bumped whenever the portal geometry changes, so clients are told again ({@link IPStraddleSync}). */
        int version;
        /**
         * Unique to this session object: one closed and opened again in the same tick (its carriers changed) has the same
         * key and version, and clients must still be told ({@link IPStraddleSync}).
         */
        final long serial = ++lastSerial;
        /** Server tick the session opened at. */
        long openedTick;
        /** Added to the clip depth while the ship waits wholly past the plane ({@link #setExtraDepth}). */
        double extraDepth;
        /** Added to the clip depth for how far the ship moves in a tick ({@link #travelDepth}), as last sent. */
        double travelDepth;
        /** Whether the image was last made or anchored with a scale other than 1 (a mounted portal's scale can change). */
        boolean scaledImage;
        /** The portal's carrier when it is mounted on a ship ({@link IPMountedStraddle}), else null. */
        @Nullable
        final IPShipPortalAnchors.Mount mount;

        private Session(final Key key, final ServerSubLevel ship, final Portal portal, final ServerLevel source,
                        final ServerLevel dest, final IPPortalSimilarity map, final Vec3 normal,
                        @Nullable final IPShipPortalAnchors.Mount mount) {
            this.key = key;
            this.ship = ship;
            this.portal = portal;
            this.source = source;
            this.dest = dest;
            this.bodyId = ship.getRuntimeId();
            this.map = map;
            this.isometry = map.rigid();
            this.normal = normal;
            this.origin = portal.getOriginPos();
            this.mount = mount;
            this.noteOpening(portal);
        }

        /** Remembers {@code portal}'s opening as the one the session's geometry is made for. */
        void noteOpening(final Portal portal) {
            this.width = portal.getWidth();
            this.height = portal.getHeight();
            this.axisW = portal.getAxisW();
            this.axisH = portal.getAxisH();
            this.shape = portal.getPortalShape();
        }

        /** @return whether {@code portal}'s opening differs from the one the session's geometry is made for */
        boolean openingChanged(final Portal portal) {
            return Math.abs(this.width - portal.getWidth()) > 1.0e-6 || Math.abs(this.height - portal.getHeight()) > 1.0e-6
                    || this.axisW.distanceToSqr(portal.getAxisW()) > 1.0e-10 || this.axisH.distanceToSqr(portal.getAxisH()) > 1.0e-10
                    || !this.sameShape(portal.getPortalShape());
        }

        /**
         * Whether {@code shape} is the one noted. A portal whose data is read again (its entity reloaded with its chunk)
         * has a new shape object with the same mesh: that is no change, and it is noted instead, so the next test is by
         * identity again.
         */
        private boolean sameShape(final PortalShape shape) {
            if (shape == this.shape) {
                return true;
            }
            if (this.shape instanceof final SpecialFlatPortalShape noted && shape instanceof final SpecialFlatPortalShape now
                    && noted.mesh.toTag().equals(now.mesh.toTag())) {
                this.shape = shape;
                return true;
            }
            return false;
        }
    }

    /**
     * Points {@code session} at the live entity of its portal: IP replaces a portal's entity when its chunk unloads and
     * loads again (same UUID), and the old object, removed, keeps the size and axes it had. Until a new one is loaded the
     * old one stays.
     */
    static void followPortal(final Session session) {
        if (!session.portal.isRemoved()) {
            return;
        }
        final Entity live = session.source.getEntity(session.key.portal());
        if (live instanceof final Portal portal && live != session.portal && !portal.isRemoved()) {
            session.portal = portal;
        }
    }

    private static final Map<Key, Session> SESSIONS = new HashMap<>();
    private static long lastSerial;

    /**
     * For a session at a portal mounted on a ship ({@code mount} set): the portal's map {@code K} between its carriers'
     * frames, from the source carrier's plot space (the source world for a fixed side) into the destination carrier's
     * (the destination world for a fixed side). It stays the same while the carriers move: the portal maps
     * {@code D ∘ K ∘ S⁻¹}, with {@code S} and {@code D} the carriers' poses (the identity for a fixed side). Its scale is the
     * portal's without the carriers' own (Create: Pocket Sized), which their poses hold.
     */
    static IPPortalSimilarity carrierMap(final Session session) {
        final IPShipPortalAnchors.Mount mount = session.mount;
        final Pose3dc source = mount.source() == null ? null : mount.source().logicalPose();
        final Pose3dc dest = mount.destination() == null ? null : mount.destination().logicalPose();
        final Vec3 plotOrigin = source == null ? session.origin : source.transformPositionInverse(session.origin);
        final Vec3 far = session.map.mapPoint(session.origin);
        final Vec3 kDest = dest == null ? far : dest.transformPositionInverse(far);
        final Quaterniond kRotation = dest == null ? new Quaterniond() : new Quaterniond(dest.orientation()).conjugate();
        kRotation.mul(session.map.rotation());
        if (source != null) {
            kRotation.mul(source.orientation());
        }
        kRotation.normalize();
        final double scale = session.map.scale() * (source == null ? 1.0 : IPShipScale.of(source))
                / (dest == null ? 1.0 : IPShipScale.of(dest));
        return new IPPortalSimilarity(new IPPortalIsometry(plotOrigin, kDest, kRotation), scale);
    }
    /**
     * Frame blocks a ship stuck in a portal's frame is let through until it is free of them (world boxes of its own
     * level, grown by {@link #GHOST_MARGIN}; {@code IPStraddleController}): their contacts are dropped for its body and,
     * mapped through each of its portals, for its images (the far portal's frame lies there).
     */
    private static final Map<UUID, List<AABB>> GHOSTS = new HashMap<>();
    /** How far [blocks] around a let-through frame block contacts are dropped too (contact points sit between surfaces). */
    private static final double GHOST_MARGIN = 0.1;

    private IPStraddleSessions() {
    }

    static boolean anyOfShip(final UUID shipId) {
        return SESSIONS.keySet().stream().anyMatch(key -> key.ship().equals(shipId));
    }

    /**
     * @return whether a ship of {@code level} straddles a portal out of it
     */
    static boolean anyFrom(final Level level) {
        for (final Session session : SESSIONS.values()) {
            if (session.source == level) {
                return true;
            }
        }
        return false;
    }

    static boolean has(final Key key) {
        return SESSIONS.containsKey(key);
    }

    @Nullable
    static Session get(final Key key) {
        return SESSIONS.get(key);
    }

    static List<Key> keys() {
        return new ArrayList<>(SESSIONS.keySet());
    }

    static void forEach(final Consumer<Session> visitor) {
        for (final Session session : SESSIONS.values()) {
            visitor.accept(session);
        }
    }

    /**
     * Opens the session for {@code ship} straddling {@code portal}, or refreshes it when the portal moved.
     *
     * @param normal the portal's source-to-destination unit normal
     * @return whether a session exists afterwards
     */
    static boolean openOrRefresh(final ServerSubLevel ship, final Portal portal, final ServerLevel source, final Vec3 normal,
                                 final long tick) {
        final Key key = new Key(ship.getUniqueId(), portal.getUUID());
        final Session existing = SESSIONS.get(key);
        if (existing != null) {
            if (existing.ship != ship || existing.bodyId != ship.getRuntimeId()) {
                // the ship was reloaded (new body): its old image died with the old body
                close(key, "ship reloaded");
            } else if (!sameCarriers(existing.mount, IPShipPortalAnchors.mountFor(portal))) {
                // A ship carrying the portal loaded after the session opened (a session reopened as its ship loads,
                // before the far side's ship), or unloaded: the image follows only the carriers it was made with, so
                // a moved carrier left the far half behind until the ship fell out of the opening. Made again with
                // the carriers there are now, in the same tick.
                close(key, "the ships carrying the portal changed");
            } else {
                refreshIfMoved(existing, portal, normal);
                rebuildImageIfResized(existing);
                if (travelDepth(ship) > existing.travelDepth + TRAVEL_DEPTH_STEP) {
                    applyClipRegions(existing, existing.portal);
                }
                return true;
            }
        }

        final ServerLevel dest = source.getServer().getLevel(portal.getDestDim());
        if (dest == null) {
            return false;
        }
        final long sourceScene = RapierExt.sceneHandle(source);
        final long destScene = RapierExt.sceneHandle(dest);
        if (sourceScene == 0L || destScene == 0L) {
            return false;
        }

        // a ship carrying portals going through a portal shatters them first (docs/lessons/ship-mounted-portals.md)
        IPShipPortalAnchors.shatterCarriedPortals(ship.getUniqueId(), "its ship is going through a portal");
        final IPPortalSimilarity map = IPPortalSimilarity.forShips(portal);
        checkAgainstPortal(map, portal);
        final IPShipPortalAnchors.Mount mount = IPShipPortalAnchors.mountFor(portal);
        final Session session = new Session(key, ship, portal, source, dest, map, normal, mount);
        session.openedTick = tick;
        session.scaledImage = map.isScaled();
        session.imageShipScale = IPShipScale.of(ship.logicalPose());
        final Vec3 t = map.translation();
        final Quaterniondc q = map.rotation();
        // Created through the destination's chart view: the image pairs with that chart's terrain and bodies. Body
        // lookup is world-wide, and the image reads the ship's blocks from the body's own (source) chart.
        try {
            session.imageHandle = map.isScaled()
                    ? RapierExt.createScaledImageCollider(destScene, session.bodyId, t.x, t.y, t.z, q.x(), q.y(), q.z(), q.w(), map.scale())
                    : RapierExt.createImageCollider(destScene, session.bodyId, t.x, t.y, t.z, q.x(), q.y(), q.z(), q.w());
        } catch (final RuntimeException e) {
            // a native panic here killed the game: the natives catch it and throw
            LOGGER.error("[IPStraddle] the image of ship {} (body {}) in {} failed natively; no session: {}",
                    ship.getUniqueId(), session.bodyId, dest.dimension().location(), e.getMessage());
            return false;
        }
        if (session.imageHandle < 0L) {
            LOGGER.warn("[IPStraddle] could not create the image of ship {} (body {}) in {}; no session",
                    ship.getUniqueId(), session.bodyId, dest.dimension().location());
            return false;
        }
        SESSIONS.put(key, session);
        IPStraddleSavedSessions.of(source.getServer()).add(key.ship(), key.portal());
        IPMountedStraddle.sendAnchor(session, destScene);
        applyClipRegions(session, portal);

        LOGGER.info("[IPStraddle] ship {} straddles portal {} ({} -> {}, facing {}){}: image collider {}",
                ship.getUniqueId(), portal.getUUID(), source.dimension().location(), dest.dimension().location(),
                portal.getNormal(), (isIdentity(q) ? "" : " (rotated)") + (map.isScaled() ? " (scale " + map.scale() + ")" : ""), session.imageHandle);
        return true;
    }

    /**
     * The image is a copy of the ship's collider as it was when made, and does not follow Create: Pocket Sized resizing
     * the ship (a sphere resized 1x -> 2x while straddling kept a 1x far half: headless pocket-resize-straddling): a
     * ship whose scale changed gets a new image, made before the old one is removed.
     */
    private static void rebuildImageIfResized(final Session session) {
        final double scale = IPShipScale.of(session.ship.logicalPose());
        if (Math.abs(scale - session.imageShipScale) <= 1.0e-6) {
            return;
        }
        final long destScene = RapierExt.sceneHandle(session.dest);
        if (destScene == 0L) {
            return;
        }
        final IPPortalSimilarity map = session.map;
        final Vec3 t = map.translation();
        final Quaterniondc q = map.rotation();
        final long handle;
        try {
            handle = session.scaledImage
                    ? RapierExt.createScaledImageCollider(destScene, session.bodyId, t.x, t.y, t.z, q.x(), q.y(), q.z(), q.w(), map.scale())
                    : RapierExt.createImageCollider(destScene, session.bodyId, t.x, t.y, t.z, q.x(), q.y(), q.z(), q.w());
        } catch (final RuntimeException e) {
            LOGGER.warn("[IPStraddle] could not remake the image of resized ship {}: {}", session.ship.getUniqueId(), e.getMessage());
            return;
        }
        if (handle < 0L) {
            return;
        }
        RapierExt.removeImageCollider(destScene, session.bodyId, session.imageHandle);
        LOGGER.info("[IPStraddle] ship {} resized from {} to {} while straddling portal {}: image remade ({} -> {})",
                session.ship.getUniqueId(), String.format("%.3f", session.imageShipScale), String.format("%.3f", scale),
                session.portal.getUUID(), session.imageHandle, handle);
        session.imageHandle = handle;
        session.imageShipScale = scale;
        IPMountedStraddle.sendAnchor(session, destScene);
        applyClipRegions(session, session.portal);
    }

    private static boolean sameCarriers(@Nullable final IPShipPortalAnchors.Mount a, @Nullable final IPShipPortalAnchors.Mount b) {
        if (a == null || b == null) {
            return a == b;
        }
        return a.source() == b.source() && a.destination() == b.destination();
    }

    /**
     * Closes a session: removes the image and recomputes the ship's own clip regions from its remaining sessions.
     */
    static void close(final Key key, final String reason) {
        final Session session = SESSIONS.remove(key);
        if (session == null) {
            return;
        }
        if (!SHIP_GONE.equals(reason)) {
            // a ship unloading keeps its record: it loads again still through the portal
            IPStraddleSavedSessions.of(session.source.getServer()).remove(key.ship(), key.portal());
        }
        final long destScene = RapierExt.sceneHandle(session.dest);
        if (destScene != 0L) {
            RapierExt.removeImageCollider(destScene, session.bodyId, session.imageHandle);
        }
        if (!session.ship.isRemoved()) {
            pushRealClipRegions(session.ship, session.source, session.bodyId);
        }
        LOGGER.info("[IPStraddle] ship {} left portal {}: {}", session.ship.getUniqueId(), session.portal.getUUID(), reason);
    }

    /**
     * Closes every session (straddling switched off).
     */
    /** The reason a session closes when its ship is no longer loaded (unloaded, or removed). */
    static final String SHIP_GONE = "ship gone";

    static void closeAll(final String reason) {
        for (final Key key : keys()) {
            close(key, reason);
        }
    }

    /**
     * Forgets every session without native calls (a server stopping or starting: the scenes are or were disposed).
     */
    static void reset() {
        SESSIONS.clear();
        GHOSTS.clear();
    }

    private static void refreshIfMoved(final Session session, final Portal portal, final Vec3 normal) {
        final IPPortalSimilarity fresh = IPPortalSimilarity.forShips(portal);
        final boolean isometryMoved = !fresh.sameAs(session.map);
        final boolean scaled = fresh.isScaled() || session.map.isScaled();
        // a resize or a spin in its own plane (an opening animation, a command) changes the cut and the clients'
        // half-sizes, not the map
        final boolean apertureMoved = session.origin.distanceToSqr(portal.getOriginPos()) > 1.0e-10
                || session.normal.distanceToSqr(normal) > 1.0e-10 || session.openingChanged(portal);
        // a mounted portal's transforms are in its carrier's body frame, which Sable re-bases when the carrier's mass
        // changes: re-sent every tick
        if (!isometryMoved && !apertureMoved && session.mount == null) {
            return;
        }
        session.map = fresh;
        session.isometry = fresh.rigid();
        session.normal = normal;
        session.origin = portal.getOriginPos();
        session.portal = portal;
        session.noteOpening(portal);
        if (session.mount == null) {
            // clients derive a mounted session's geometry from the carrier they draw (IPStraddleSync.sendMount)
            session.version++;
        }
        if (session.mount != null) {
            // the native side moves the image with the carrier every step; only the body-frame transform is refreshed
            IPMountedStraddle.sendAnchor(session, RapierExt.sceneHandle(session.dest));
        } else if (isometryMoved) {
            final long destScene = RapierExt.sceneHandle(session.dest);
            if (destScene != 0L) {
                final Vec3 t = fresh.translation();
                final Quaterniondc q = fresh.rotation();
                if (scaled) {
                    RapierExt.setImagePrefixScaled(destScene, session.imageHandle, t.x, t.y, t.z, q.x(), q.y(), q.z(), q.w(), fresh.scale());
                } else {
                    RapierExt.setImagePrefix(destScene, session.imageHandle, t.x, t.y, t.z, q.x(), q.y(), q.z(), q.w());
                }
            }
        }
        applyClipRegions(session, portal);
    }

    /**
     * Lets the clip regions of a session reach {@code extraDepth} further past the plane: a ship waiting wholly past it
     * (held for the ships roped to it) must not meet what is behind the portal in its own world.
     */
    static void setExtraDepth(final Key key, final double extraDepth) {
        final Session session = SESSIONS.get(key);
        if (session != null && session.extraDepth != extraDepth) {
            session.extraDepth = extraDepth;
            applyClipRegions(session, session.portal);
        }
    }

    private static void applyClipRegions(final Session session, final Portal portal) {
        session.travelDepth = travelDepth(session.ship);
        final double depth = clipDepth(session.ship) + session.extraDepth + session.travelDepth;
        final double halfW = portal.getWidth() * 0.5 + APERTURE_MARGIN;
        final double halfH = portal.getHeight() * 0.5 + APERTURE_MARGIN;
        // the ship's own world is cut only inside the opening: strips inscribed in a round one, so the wall around a
        // round portal stays solid where players see it (a rectangle is one strip, the opening itself)
        final IPPortalOpening opening = IPPortalOpening.of(portal);
        final List<double[]> strips = opening.strips();
        final double margin = opening.isRectangle() ? APERTURE_MARGIN : opening.stripMargin();
        final double[] real = new double[strips.size() * RapierExt.CLIP_REGION_DOUBLES];
        for (int i = 0; i < strips.size(); i++) {
            final double[] strip = strips.get(i);
            final Vec3 centre = session.origin.add(portal.getAxisW().scale(strip[0])).add(portal.getAxisH().scale(strip[1]));
            System.arraycopy(clipRegion(centre, session.normal, portal.getAxisW(), portal.getAxisH(),
                    strip[2] + margin, strip[3] + margin, depth), 0, real, i * RapierExt.CLIP_REGION_DOUBLES,
                    RapierExt.CLIP_REGION_DOUBLES);
        }
        session.realClip = real;
        pushRealClipRegions(session.ship, session.source, session.bodyId);

        final IPPortalSimilarity map = session.map;
        final double[] imageClip = imageClipRegions(map.mapPoint(session.origin), map.mapDirection(session.normal),
                map.mapDirection(portal.getAxisW()), map.mapDirection(portal.getAxisH()),
                map.mapLength(halfW), map.mapLength(halfH), map.mapLength(depth));
        final long destScene = RapierExt.sceneHandle(session.dest);
        if (destScene != 0L) {
            final double[] regions = concat(imageClip, ghostRegions(session.ship.getUniqueId(), map));
            if (session.mount != null && session.mount.destination() != null) {
                // the destination plane is on a carrier: the image's regions follow it
                final ServerSubLevel carrier = session.mount.destination();
                RapierExt.setAnchoredClipRegions(destScene, session.bodyId, session.imageHandle,
                        carrier.getRuntimeId(), IPMountedStraddle.toCarrierFrame(carrier, regions));
            } else {
                RapierExt.setImageClipRegions(destScene, session.bodyId, session.imageHandle, regions);
            }
        }
    }

    /**
     * Lets {@code ship} through the given frame blocks of its own level (world block positions) until the next call;
     * an empty list ends it. Re-sends the clip regions of its body and of its images.
     */
    static void setGhosts(final ServerSubLevel ship, final ServerLevel level, final List<BlockPos> frameBlocks) {
        final UUID id = ship.getUniqueId();
        if (frameBlocks.isEmpty()) {
            if (GHOSTS.remove(id) == null) {
                return;
            }
        } else {
            final List<AABB> boxes = new ArrayList<>(frameBlocks.size());
            for (final BlockPos pos : frameBlocks) {
                boxes.add(new AABB(pos).inflate(GHOST_MARGIN));
            }
            GHOSTS.put(id, boxes);
        }
        boolean anySession = false;
        for (final Session session : SESSIONS.values()) {
            if (session.ship == ship) {
                anySession = true;
                applyClipRegions(session, session.portal);
            }
        }
        if (!anySession && !ship.isRemoved()) {
            pushRealClipRegions(ship, level, ship.getRuntimeId());
        }
    }

    /** Drops the let-through frame blocks of every ship not in {@code live}, without native calls (their bodies are gone). */
    static void retainGhosts(final Set<UUID> live) {
        GHOSTS.keySet().retainAll(live);
    }

    /**
     * Clip regions covering a ship's let-through frame blocks, in its own level or, with {@code map}, mapped into a
     * portal's destination.
     */
    private static double[] ghostRegions(final UUID shipId, @Nullable final IPPortalSimilarity map) {
        final List<AABB> boxes = GHOSTS.get(shipId);
        if (boxes == null) {
            return new double[0];
        }
        final double[] flat = new double[boxes.size() * RapierExt.CLIP_REGION_DOUBLES];
        for (int i = 0; i < boxes.size(); i++) {
            final AABB box = boxes.get(i);
            Vec3 point = new Vec3(box.minX, (box.minY + box.maxY) * 0.5, (box.minZ + box.maxZ) * 0.5);
            Vec3 normal = new Vec3(1.0, 0.0, 0.0);
            Vec3 axisW = new Vec3(0.0, 1.0, 0.0);
            Vec3 axisH = new Vec3(0.0, 0.0, 1.0);
            double halfW = box.getYsize() * 0.5;
            double halfH = box.getZsize() * 0.5;
            double depth = box.getXsize();
            if (map != null) {
                point = map.mapPoint(point);
                normal = map.mapDirection(normal);
                axisW = map.mapDirection(axisW);
                axisH = map.mapDirection(axisH);
                halfW = map.mapLength(halfW);
                halfH = map.mapLength(halfH);
                depth = map.mapLength(depth);
            }
            System.arraycopy(clipRegion(point, normal, axisW, axisH, halfW, halfH, depth),
                    0, flat, i * RapierExt.CLIP_REGION_DOUBLES, RapierExt.CLIP_REGION_DOUBLES);
        }
        return flat;
    }

    private static double[] concat(final double[] a, final double[] b) {
        if (b.length == 0) {
            return a;
        }
        final double[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /**
     * The image's clip region: everything before the destination plane, not only the mapped opening (as IPSable). The
     * part of the ship before the plane is drawn in, and touches, its own world only; with the opening alone, a ship
     * wider than it touched whatever lies behind the destination portal (a ship resting on a frame was held up by
     * terrain behind the far portal, 2.0.7). Past the plane the image keeps colliding everywhere, as the far half is
     * drawn past the whole plane.
     *
     * @param point  the destination plane's origin
     * @param normal the destination plane's normal pointing away from the portal into the destination world
     * @param halfW  half the clipped aperture's width (opening plus margin)
     * @param depth  how far the region reaches (the ship cannot reach further from the plane)
     */
    private static double[] imageClipRegions(final Vec3 point, final Vec3 normal, final Vec3 axisW, final Vec3 axisH,
                                             final double halfW, final double halfH, final double depth) {
        return clipRegion(point, normal.scale(-1.0), axisW, axisH, halfW + depth, halfH + depth, depth);
    }


    /**
     * The body's clip regions replace wholesale, so they are the union over all of the ship's sessions (a ship can
     * straddle two portals at once).
     */
    private static void pushRealClipRegions(final ServerSubLevel ship, final ServerLevel source, final int bodyId) {
        final List<double[]> regions = new ArrayList<>(2);
        ServerSubLevel carrier = null;
        for (final Session session : SESSIONS.values()) {
            if (session.ship == ship && session.realClip != null) {
                regions.add(session.realClip);
                if (session.mount != null && session.mount.source() != null) {
                    carrier = session.mount.source();
                }
            }
        }
        int length = 0;
        for (final double[] region : regions) {
            length += region.length;
        }
        final double[] flat = new double[length];
        int at = 0;
        for (final double[] region : regions) {
            System.arraycopy(region, 0, flat, at, region.length);
            at += region.length;
        }
        final long sourceScene = RapierExt.sceneHandle(source);
        if (sourceScene != 0L) {
            final double[] all = concat(flat, ghostRegions(ship.getUniqueId(), null));
            if (carrier != null) {
                // a portal of this ship's sessions moves with its carrier: the body's regions follow the carrier (a second,
                // still portal straddled at the same time would follow it too: accepted, it is re-sent every tick)
                RapierExt.setAnchoredClipRegions(sourceScene, bodyId, -1L, carrier.getRuntimeId(), IPMountedStraddle.toCarrierFrame(carrier, all));
            } else {
                RapierExt.setClipRegions(sourceScene, bodyId, all);
            }
        }
    }

    /**
     * How far past the plane a clip region reaches: the ship's plot diagonal plus the margin, so the cutter is a closed
     * box around what can be straddling rather than everything behind the portal.
     */
    /**
     * How far [blocks] the ship moves in a tick at its speed now. The physics step runs before the hand-off: a fast ship
     * entering a floor portal is up to a tick's travel past the plane before it is handed off (4 blocks at 80 m/s), so
     * the clip regions reach that far as well, or ground a few blocks under the portal (bedrock under a floor portal on
     * a one-block floor) stopped it within the step and it was handed off bouncing sideways out of a portal loop.
     */
    static double travelDepth(final ServerSubLevel ship) {
        final org.joml.Vector3dc v = ship.latestLinearVelocity;
        // a ship just handed off has no speed of its own yet: its incoming step says how fast it arrived
        return Math.max(Math.sqrt(v.x() * v.x() + v.y() * v.y() + v.z() * v.z()) * TICK_SECONDS,
                IPShipCrossingDetector.lastTravel(ship));
    }

    private static double clipDepth(final ServerSubLevel ship) {
        return worldDiagonal(ship) + APERTURE_MARGIN;
    }

    /**
     * The diagonal [blocks] of {@code ship}'s plot in the world: plot blocks are s wide on a ship Create: Pocket Sized
     * scales.
     */
    static double worldDiagonal(final ServerSubLevel ship) {
        final BoundingBox3ic box = ship.getPlot().getBoundingBox();
        final double dx = box.maxX() - box.minX() + 1.0;
        final double dy = box.maxY() - box.minY() + 1.0;
        final double dz = box.maxZ() - box.minZ() + 1.0;
        return Math.sqrt(dx * dx + dy * dy + dz * dz) * IPShipScale.of(ship.logicalPose());
    }

    private static double[] clipRegion(final Vec3 point, final Vec3 normal, final Vec3 axisW, final Vec3 axisH,
                                       final double halfW, final double halfH, final double maxDepth) {
        return new double[]{
                point.x, point.y, point.z,
                normal.x, normal.y, normal.z,
                axisW.x, axisW.y, axisW.z, halfW,
                axisH.x, axisH.y, axisH.z, halfH,
                CLIP_SKIN, maxDepth
        };
    }

    private static boolean isIdentity(final Quaterniondc q) {
        return Math.abs(Math.abs(q.w()) - 1.0) < 1.0e-9;
    }

    /**
     * The image's isometry is built from the portal's quaternion with JOML; IP maps entities with its own quaternion
     * code. Logs once if the two disagree for a portal (they must, or the image sits where the ship is not drawn).
     */
    private static void checkAgainstPortal(final IPPortalSimilarity isometry, final Portal portal) {
        final Vec3 probe = portal.getOriginPos().add(portal.getAxisW().scale(1.7)).add(portal.getNormal().scale(-2.3)).add(0.0, 0.9, 0.0);
        final double error = isometry.mapPoint(probe).distanceTo(portal.transformPoint(probe));
        if (error > 1.0e-6 && !warnedMismatch) {
            warnedMismatch = true;
            LOGGER.warn("[IPStraddle] portal {}: image isometry and IP's portal transform differ by {} blocks (logged once)",
                    portal.getUUID(), error);
        }
    }

    private static boolean warnedMismatch;
}
