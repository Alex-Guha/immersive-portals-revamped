/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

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
import org.joml.Vector3d;
import org.joml.Vector3dc;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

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
 */
public final class IPClosedFloorSea {
    /** How long [ticks] after it was last held a ship straddling the floor still gets its crossing opened. */
    private static final long RELEASE_TICKS = 200;

    /** A floor a ship was held at, and the game time it last was. */
    private record Held(UUID floor, long gameTime) {
    }

    private static final Map<UUID, Held> HELD = new ConcurrentHashMap<>();

    /** Where the sea starts [blocks above the floor's plane]: as the Aether's, one block above its world's bottom. */
    private static final double ABOVE_PLANE = 1.0;
    private static final double DEPTH_GRADIENT = 1.0;
    private static final double DRAG = 1.0;

    private IPClosedFloorSea() {
    }

    /** Whether {@code ship} was held at the floor {@code portal} of {@code level} lately (see the class). */
    public static boolean wasHeld(final ServerLevel level, final ServerSubLevel ship, final Portal portal) {
        if (HELD.isEmpty()) {
            return false;
        }
        final Held held = HELD.get(ship.getUniqueId());
        if (held == null) {
            return false;
        }
        final long since = level.getGameTime() - held.gameTime();
        if (since < 0 || since > RELEASE_TICKS) {
            HELD.remove(ship.getUniqueId());
            return false;
        }
        return held.floor().equals(portal.getUUID());
    }

    public static void prePhysicsTick(final SubLevelPhysicsSystem physicsSystem, final double timeStep) {
        final ServerLevel level = physicsSystem.getLevel();
        final Portal floor = VerticalConnectingPortal.getConnectingPortal(level, VerticalConnectingPortal.ConnectorType.floor);
        if (floor == null || floor.getDestDim() == null) {
            return;
        }
        final double startY = floor.getOriginPos().y + ABOVE_PLANE;
        final BoundingBox3d below = new BoundingBox3d(-30_000_000, startY - 10_000, -30_000_000, 30_000_000, startY + 64, 30_000_000);
        final Vector3d tempLinear = new Vector3d();
        final Vector3d tempAngular = new Vector3d();
        for (final SubLevel subLevel : Sable.HELPER.getAllIntersecting(level, below)) {
            if (!(subLevel instanceof final ServerSubLevel ship) || ship.isRemoved()) {
                continue;
            }
            final Pose3d pose = ship.logicalPose();
            final double depth = (startY - pose.position().y) * DEPTH_GRADIENT;
            if (depth < 0.0 || !IPShipAccess.refusedAboard(ship, floor)) {
                continue;
            }
            final MassData mass = ship.getMassTracker();
            final Vector3dc centreOfMass = mass.getCenterOfMass();
            final RigidBodyHandle handle = physicsSystem.getPhysicsHandle(ship);
            if (centreOfMass == null || handle == null) {
                continue;
            }
            HELD.put(ship.getUniqueId(), new Held(floor.getUUID(), level.getGameTime()));
            final Vector3dc gravity = DimensionPhysicsData.getGravity(level, pose.position());
            final QueuedForceGroup drag = ship.getOrCreateQueuedForceGroup(ForceGroups.DRAG.get());
            final QueuedForceGroup levitation = ship.getOrCreateQueuedForceGroup(ForceGroups.LEVITATION.get());
            // as Simulated's EndSeaPhysics.physicsTick
            final Vector3d linearDrag = handle.getLinearVelocity(tempLinear).mul(-timeStep * 3.5 * DRAG);
            final Vector3d angularDrag = handle.getAngularVelocity(tempAngular).mul(-timeStep * 3.0 * DRAG);
            pose.transformNormalInverse(linearDrag).mul(mass.getMass());
            mass.getInertiaTensor().transform(pose.transformNormalInverse(angularDrag));
            drag.recordPointForce(new Vector3d(centreOfMass), linearDrag);
            drag.getForceTotal().applyLinearAndAngularImpulse(linearDrag, angularDrag);
            final Vector3d lift = pose.transformNormalInverse(gravity.negate(new Vector3d())
                    .mul(Math.signum(DEPTH_GRADIENT) * depth * timeStep * mass.getMass()));
            levitation.applyAndRecordPointForce(centreOfMass, lift);
        }
    }
}
