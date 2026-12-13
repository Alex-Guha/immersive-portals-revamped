/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.physics.force.QueuedForceGroup;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.mass.MassData;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.access.IPPortalAccess;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A ship kept out of a dimension stack's floor by the players aboard, or with nobody aboard by its crew ({@link IPShipAccess}), passes the floor's plane
 * as if it were not there and would fall out of the world. It floats instead: below {@value #ABOVE_PLANE} block above
 * the plane its centre of mass gets Create Simulated's End Sea spring (gravity times depth, straight up, with heavy
 * drag, through Sable's levitation and drag force groups), so it comes to rest at the plane, as ships rest on the
 * Aether's sea. Only for ships refused there, so ships that may go down still sink through. Every physics substep, as
 * Simulated runs its sea; server only, nothing drawn.
 * <p>
 * A ship floats with its centre at the plane, so about half of it is past the plane, where no crossing starts by itself
 * (a session opens only for a ship that sweeps through the plane). Once let go (everyone aboard may go, or with nobody aboard its crew may)
 * it would fall out of the world under the floor; so a ship held here within {@link #RELEASE_TICKS} gets its crossing
 * opened as it straddles the plane ({@link #wasHeld}), and goes down through the floor.
 * <p>
 * A ceiling holds the same way from below, as a lid: a refused ship whose hull's top rises past {@value #BELOW_CEILING}
 * block under the ceiling's plane is pushed back down, much stiffer than at a floor and with more drag (its own lift and propellers press it in),
 * so nothing of it goes past the plane, nor the head of anyone standing or seated on it ({@link #top}); once let go its
 * crossing opens as at a floor.
 */
public final class IPClosedFloorSea {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** How long [ticks] after it was last held a ship straddling the floor still gets its crossing opened. */
    private static final long RELEASE_TICKS = 200;
    /** Where the sea starts [blocks above the floor's plane]: as the Aether's, one block above its world's bottom. */
    private static final double ABOVE_PLANE = 1.0;
    private static final double DEPTH_GRADIENT = 1.0;
    /**
     * Where a ceiling's push starts on a ship's hull top [blocks under its plane]: early enough that a ship coming up at
     * speed is stopped by the plane, as by a lid.
     */
    private static final double BELOW_CEILING = 0.5;
    /**
     * Much stiffer than the floor's: at a floor only gravity presses a ship in, under a ceiling its own lift and
     * propellers do, which can be several times its weight, and a ship coming up at speed must stop within half a block.
     */
    private static final double CEILING_GRADIENT = 20.0;
    /** The ceiling's drag, times the floor's: enough that the stiff push does not bounce the ship. */
    private static final double CEILING_DRAG = 3.0;
    private static final double DRAG = 1.0;

    /** A floor or ceiling a ship was held at, and the game time it last was. */
    private record Held(UUID side, long gameTime) {
    }

    /** Server thread only: Sable's pre-physics tick runs on the level's tick thread. */
    private static final Map<UUID, Held> HELD = new HashMap<>();

    private IPClosedFloorSea() {
    }

    /** Whether {@code ship} was held at the floor or ceiling {@code portal} of {@code level} lately (see the class). */
    public static boolean wasHeld(final ServerLevel level, final ServerSubLevel ship, final Portal portal) {
        if (HELD.isEmpty()) {
            return false;
        }
        final Held held = HELD.get(ship.getUniqueId());
        if (held == null) {
            return false;
        }
        if (!IPPortalAccess.within(level.getGameTime() - held.gameTime(), RELEASE_TICKS)) {
            HELD.remove(ship.getUniqueId());
            return false;
        }
        return held.side().equals(portal.getUUID());
    }

    public static void prePhysicsTick(final SubLevelPhysicsSystem physicsSystem, final double timeStep) {
        final ServerLevel level = physicsSystem.getLevel();
        final Portal floor = VerticalConnectingPortal.getConnectingPortal(level, VerticalConnectingPortal.ConnectorType.floor);
        if (floor != null && floor.getDestDim() != null) {
            hold(physicsSystem, level, floor, floor.getOriginPos().y + ABOVE_PLANE, DEPTH_GRADIENT, timeStep);
        }
        final Portal ceiling = VerticalConnectingPortal.getConnectingPortal(level, VerticalConnectingPortal.ConnectorType.ceil);
        if (ceiling != null && ceiling.getDestDim() != null) {
            hold(physicsSystem, level, ceiling, ceiling.getOriginPos().y - BELOW_CEILING, -CEILING_GRADIENT, timeStep);
        }
    }

    /**
     * The top of {@code ship} under a ceiling: its hull's, or higher, the head of a player standing or seated on it, so
     * nobody aboard puts their head past the plane. A player in the air (a jump) does not count: the ship would dip
     * under them each jump, and their own hold ({@code IPClosedStackFloor}) stops their head at the plane.
     */
    private static double top(final ServerSubLevel ship, final ServerLevel level) {
        double top = ship.boundingBox().maxY();
        if (level.players().isEmpty()) {
            return top;
        }
        for (final ServerPlayer player : IPShipAccess.aboard(ship, level)) {
            if (player.isPassenger() || player.onGround()) {
                top = Math.max(top, player.getBoundingBox().maxY);
            }
        }
        return top;
    }

    /**
     * Springs every ship refused at {@code side} back from {@code startY}: a floor's ({@code gradient} positive) holds a
     * ship whose centre of mass is below it up, a ceiling's (negative) one whose {@link #top} is above it down,
     * {@code |gradient|} times its weight per block past it, with heavy drag.
     */
    private static void hold(final SubLevelPhysicsSystem physicsSystem, final ServerLevel level, final Portal side,
                             final double startY, final double gradient, final double timeStep) {
        final BoundingBox3d near = gradient > 0.0
                ? new BoundingBox3d(-30_000_000, startY - 10_000, -30_000_000, 30_000_000, startY + 64, 30_000_000)
                : new BoundingBox3d(-30_000_000, startY - 64, -30_000_000, 30_000_000, startY + 10_000, 30_000_000);
        final Vector3d tempLinear = new Vector3d();
        final Vector3d tempAngular = new Vector3d();
        for (final SubLevel subLevel : Sable.HELPER.getAllIntersecting(level, near)) {
            if (!(subLevel instanceof final ServerSubLevel ship) || ship.isRemoved()) {
                continue;
            }
            final Pose3d pose = ship.logicalPose();
            // how far past startY, into the side, scaled: positive while the ship is to be pushed back. A floor floats
            // the ship by its centre of mass (half sunk, as on a sea); a ceiling stops its hull's top, as a lid
            final double depth = gradient > 0.0 ? (startY - pose.position().y) * gradient
                    : (startY - top(ship, level)) * gradient;
            if (depth < 0.0 || !IPShipAccess.refusedAboard(ship, side)) {
                continue;
            }
            final MassData mass = ship.getMassTracker();
            final Vector3dc centreOfMass = mass.getCenterOfMass();
            final RigidBodyHandle handle = physicsSystem.getPhysicsHandle(ship);
            if (centreOfMass == null || handle == null) {
                continue;
            }
            final Held before = HELD.put(ship.getUniqueId(), new Held(side.getUUID(), level.getGameTime()));
            if (before == null || !before.side().equals(side.getUUID())
                    || !IPPortalAccess.within(level.getGameTime() - before.gameTime(), RELEASE_TICKS)) {
                LOGGER.info("[IPAccess] ship {} held at the {} of {} (plane y {}): centre of mass y {}, hull y {} to {} (pushed back from {})",
                        ship.getUniqueId(), gradient > 0.0 ? "floor" : "ceiling", level.dimension().location(),
                        String.format("%.2f", side.getOriginPos().y), String.format("%.2f", pose.position().y),
                        String.format("%.2f", ship.boundingBox().minY()), String.format("%.2f", ship.boundingBox().maxY()),
                        String.format("%.2f", startY));
                if (gradient < 0.0 && top(ship, level) > ship.boundingBox().maxY()) {
                    LOGGER.info("[IPAccess] ship {} held by the heads of those on it, up to y {}", ship.getUniqueId(),
                            String.format("%.2f", top(ship, level)));
                }
            }
            final Vector3dc gravity = DimensionPhysicsData.getGravity(level, pose.position());
            final QueuedForceGroup drag = ship.getOrCreateQueuedForceGroup(ForceGroups.DRAG.get());
            final QueuedForceGroup levitation = ship.getOrCreateQueuedForceGroup(ForceGroups.LEVITATION.get());
            // as Simulated's EndSeaPhysics.physicsTick
            final double dragFactor = gradient > 0.0 ? DRAG : DRAG * CEILING_DRAG;
            final Vector3d linearDrag = handle.getLinearVelocity(tempLinear).mul(-timeStep * 3.5 * dragFactor);
            final Vector3d angularDrag = handle.getAngularVelocity(tempAngular).mul(-timeStep * 3.0 * dragFactor);
            pose.transformNormalInverse(linearDrag).mul(mass.getMass());
            mass.getInertiaTensor().transform(pose.transformNormalInverse(angularDrag));
            drag.recordPointForce(new Vector3d(centreOfMass), linearDrag);
            drag.getForceTotal().applyLinearAndAngularImpulse(linearDrag, angularDrag);
            // against gravity at a floor (up), with it under a ceiling (down)
            final Vector3d push = pose.transformNormalInverse(gravity.negate(new Vector3d())
                    .mul(Math.signum(gradient) * depth * timeStep * mass.getMass()));
            levitation.applyAndRecordPointForce(centreOfMass, push);
        }
    }
}
