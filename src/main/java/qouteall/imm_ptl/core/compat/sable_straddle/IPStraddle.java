/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_straddle;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.IPRevampedIds;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipJoints;
import qouteall.imm_ptl.core.compat.sable_physics.IPPhysicsBackend;

import java.util.ArrayList;
import java.util.List;

/**
 * Ships straddling portals (docs/lessons/straddling.md). Entry points for the rest of the mod; only called with Sable
 * present.
 * <p>
 * {@link #isAvailable()} (D4) is true when our physics backend runs every level and straddling is switched on. Then
 * {@link #tick} replaces the one-step crossing scan; otherwise that scan runs exactly as before. On by default
 * (since 1.12.0); {@code /immersive_portals_revamped straddle off} or
 * {@code -Dimmersive_portals_revamped.straddle=false} turns it off.
 */
public final class IPStraddle {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String ENABLE_PROPERTY = IPRevampedIds.MOD_ID + ".straddle";

    /**
     * On by default; {@code -Dimmersive_portals_revamped.straddle=false} or {@code /immersive_portals_revamped straddle
     * off} turns it off.
     */
    private static volatile boolean enabled = !"false".equalsIgnoreCase(IPRevampedIds.property("straddle"));
    private static volatile boolean debugOutline;

    /**
     * Test switch ({@code -Dimmersive_portals_revamped.debug.scaledImages=true}, headless tests only): ships straddle
     * fixed scaled portals with scaled images without Create: Pocket Sized, and the hand-off does not resize the ship
     * (docs/lessons/scaled-ships.md).
     */
    public static final boolean SCALED_IMAGES_TEST = IPRevampedIds.flag("debug.scaledImages");

    private IPStraddle() {
    }

    /**
     * Whether ships straddle {@code portal}, a portal that changes size (docs/lessons/scaled-ships.md): a fixed one
     * that resizes what goes through ({@code teleportChangesScale}), with Create: Pocket Sized to resize the ship at the
     * hand-off. One that keeps sizes is crossed in one step at the ship's size (a straddle would show the far half
     * resized, then shrink it back). A portal on a ship Create: Pocket Sized scaled is one too, and straddled.
     */
    public static boolean straddlesScaledPortal(final qouteall.imm_ptl.core.portal.Portal portal) {
        return SCALED_IMAGES_TEST || (qouteall.imm_ptl.core.compat.sable_integration.IPPymCompat.isLoaded()
                && portal.isTeleportChangesScale());
    }

    /**
     * @return whether {@code ship} straddles a portal now (has a session)
     */
    public static boolean straddles(final dev.ryanhcode.sable.sublevel.SubLevel ship) {
        return IPStraddleSessions.anyOfShip(ship.getUniqueId());
    }

    /**
     * The space past the plane of a portal a ship straddles, where its far half is: the box its physics body is cut by
     * (the opening grown by the aperture margin, as deep as the ship can reach). A world point of the ship's own level
     * in it is in {@link #dest()} at {@link #map()} of it, and nothing of the own level there touches the ship.
     *
     * @param region the session's clip regions, one or more (a round opening is cut by strips), each: point, normal
     *               (towards the far side), width axis and half width, height axis and half height, skin, depth
     */
    public record FarSide(ServerLevel dest, IPPortalSimilarity map, double[] region) {
        /**
         * @return whether the world point (in the ship's own level) is past the plane, within the opening
         */
        public boolean contains(final double x, final double y, final double z) {
            final double[] r = this.region;
            for (int i = 0; i + ipaeronautics.rapier.RapierExt.CLIP_REGION_DOUBLES <= r.length; i += ipaeronautics.rapier.RapierExt.CLIP_REGION_DOUBLES) {
                final double dx = x - r[i], dy = y - r[i + 1], dz = z - r[i + 2];
                final double depth = dx * r[i + 3] + dy * r[i + 4] + dz * r[i + 5];
                if (depth > 0.0 && depth <= r[i + 15]
                        && Math.abs(dx * r[i + 6] + dy * r[i + 7] + dz * r[i + 8]) <= r[i + 9]
                        && Math.abs(dx * r[i + 10] + dy * r[i + 11] + dz * r[i + 12]) <= r[i + 13]) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * @return the far sides of every portal {@code ship} straddles now (server), empty when it straddles none
     */
    public static List<FarSide> farSidesOf(final dev.ryanhcode.sable.sublevel.SubLevel ship) {
        List<FarSide> sides = List.of();
        for (final IPStraddleSessions.Key key : IPStraddleSessions.keys()) {
            if (!key.ship().equals(ship.getUniqueId())) {
                continue;
            }
            final IPStraddleSessions.Session session = IPStraddleSessions.get(key);
            if (session == null || session.realClip == null || session.ship.isRemoved()) {
                continue;
            }
            if (sides.isEmpty()) {
                sides = new ArrayList<>(1);
            }
            sides.add(new FarSide(session.dest, session.map, session.realClip));
        }
        return sides;
    }

    public static boolean isAvailable() {
        return enabled && IPPhysicsBackend.isOwnBackendActive();
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /**
     * Switches straddling on or off. Off closes every session (ships mid-straddle go back to the one-step crossing).
     */
    public static void setEnabled(final MinecraftServer server, final boolean on) {
        if (enabled == on) {
            return;
        }
        enabled = on;
        if (!on) {
            IPStraddleSessions.closeAll("straddling switched off");
            IPStraddleController.releaseFrames(server);
            IPPortalRims.clearAll();
            IPShipCrossingDetector.reset();
            IPStraddleCompanions.reset();
            // no straddle tick runs while off: retract the sessions from clients now
            IPStraddleSync.tick(server);
        }
        LOGGER.info("[IPStraddle] straddling switched {}", on ? "on" : "off");
    }

    public static boolean isDebugOutline() {
        return debugOutline;
    }

    public static void setDebugOutline(final boolean on) {
        debugOutline = on;
    }

    /**
     * A server starts or stops: forgets every session and trail (its physics scenes are or will be gone).
     */
    public static void clearState() {
        IPStraddleSessions.reset();
        IPShipCrossingDetector.reset();
        IPStraddleController.reset();
        IPShipJoints.reset();
        IPPortalRims.reset();
        IPStraddleDebugTrace.reset();
        IPStraddleSync.reset();
        IPStraddleCompanions.reset();
        IPStraddleSeats.clearState();
        IPStraddleShields.reset();
    }

    /** A server's first tick. */
    public static void onServerStarted() {
        if (!IPPhysicsBackend.isOwnBackendActive()) {
            LOGGER.info("[IPStraddle] ships cannot straddle portals: the ipa_rapier physics backend is not active");
        } else {
            LOGGER.info("[IPStraddle] ships straddling portals: {} (/immersive_portals_revamped straddle on|off)", enabled ? "on" : "off");
        }
    }

    public static void tick(final MinecraftServer server, final long tick) {
        IPStraddleDebugTrace.tick(server, tick);
        IPStraddleController.tick(server, tick);
        IPStraddleSeats.tick(server);
        IPStraddleSync.tick(server);
        if (debugOutline) {
            IPStraddleDebugOutline.draw(tick);
        }
    }

    /**
     * @return the world regions in {@code level} where straddling ships have images (their bounds mapped through the
     * portal, grown by 2 blocks), whose terrain must be in {@code level}'s physics chart
     */
    public static List<AABB> imageRegionsIn(final ServerLevel level) {
        final List<AABB> regions = new ArrayList<>();
        IPStraddleSessions.forEach(session -> {
            if (session.dest == level && !session.ship.isRemoved()) {
                regions.add(mapBounds(session.map, session.ship.boundingBox()).inflate(2.0));
            }
        });
        return regions;
    }

    /**
     * A block of {@code level} changed: wakes the straddling ships whose images there touch it. Sable wakes only the
     * ships of the level the block is in, so a far half resting on the destination's blocks slept on when they were
     * broken under it, until something in its own level woke it.
     */
    public static void wakeImagesAt(final ServerLevel level, final int x, final int y, final int z) {
        IPStraddleSessions.forEach(session -> {
            if (session.dest != level || session.ship.isRemoved()) {
                return;
            }
            // as Sable's own wake: the block grown by 0.1 against the ship's bounds, here mapped through the portal
            if (mapBounds(session.map, session.ship.boundingBox()).intersects(x - 0.1, y - 0.1, z - 0.1, x + 1.1, y + 1.1, z + 1.1)) {
                final dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem system =
                        dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem.get(session.source);
                if (system != null) {
                    system.getPipeline().wakeUp(session.ship);
                }
            }
        });
    }

    /**
     * Players near the far half of {@code ship} in a destination dimension: they need the ship on their client to draw
     * and stand on that far half, whatever chunks they view through portals.
     */
    public static void forEachFarHalfViewer(final dev.ryanhcode.sable.sublevel.ServerSubLevel ship,
                                            final java.util.function.Consumer<net.minecraft.server.level.ServerPlayer> viewer) {
        IPStraddleSessions.forEach(session -> {
            if (session.ship != ship || session.dest == session.source) {
                return;
            }
            final AABB area = mapBounds(session.map, ship.boundingBox()).inflate(FAR_HALF_VIEW_DISTANCE);
            for (final net.minecraft.server.level.ServerPlayer player : session.dest.players()) {
                if (area.contains(player.position())) {
                    viewer.accept(player);
                }
            }
        });
    }

    /** How far from a ship's far half players get the ship synced. */
    private static final double FAR_HALF_VIEW_DISTANCE = 96.0;

    static AABB mapBounds(final IPPortalSimilarity isometry, final BoundingBox3dc box) {
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            final Vec3 corner = isometry.mapPoint(new Vec3(
                    (i & 1) == 0 ? box.minX() : box.maxX(),
                    (i & 2) == 0 ? box.minY() : box.maxY(),
                    (i & 4) == 0 ? box.minZ() : box.maxZ()));
            minX = Math.min(minX, corner.x); minY = Math.min(minY, corner.y); minZ = Math.min(minZ, corner.z);
            maxX = Math.max(maxX, corner.x); maxY = Math.max(maxY, corner.y); maxZ = Math.max(maxZ, corner.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }
}
