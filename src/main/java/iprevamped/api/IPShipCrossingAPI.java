/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipCrossingHooks;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Hooks around a ship's move through a portal, for mods with state on ships. A move removes the ship and loads a copy
 * from its saved data in the destination: a new {@link ServerSubLevel} with the same UUID, new block entities, and
 * sometimes another plot. Things to know:
 * <ul>
 * <li>Only what block entities save ({@code saveAdditional}) crosses; fields held in memory start empty, and joints are
 * rebuilt on the first tick, as after a world reload.</li>
 * <li>Ships tied together (ropes, joints, anything Sable's {@code getConnectionDependencies} names) cross in one tick, one
 * after another: in {@link Listener#beforeMove}, a partner named in {@code travelling} may already be gone from the
 * source level. Look ships up by UUID and expect null.</li>
 * <li>A position into another ship's plot goes stale when that ship takes another plot: add its shift from
 * {@link GroupMoved#shifts}. Every hand-off within one dimension takes another plot.</li>
 * <li>After a crash mid-move, the ship is restored on the next start and no hook is called: keep what a ship needs in
 * block entity data.</li>
 * <li>The client gets no hook: it sees a ship removed and one with the same UUID added. Key client state by UUID.</li>
 * <li>Free physics objects (Sable's {@code BoxPhysicsObject}, a mod's own {@code ArbitraryPhysicsObject}) are not ships and
 * never cross. Either make the object a sub-level of its own, which then crosses as a ship, or move it yourself: remove
 * it in {@link Listener#beforeMove} and add it to the destination's physics system in {@link Listener#afterMoved} at
 * {@link ShipMove#mapPoint} of its position. A joint between a ship and such an object does not tie them (the ship
 * neither waits for it nor keeps the joint), and while the ship straddles, the object touches only its own level.</li>
 * </ul>
 * Server thread only. A listener that throws is logged once and the move goes on.
 */
public final class IPShipCrossingAPI {
    private IPShipCrossingAPI() {
    }

    public interface Listener {
        /** {@code move.ship()} is still live in the source level. What its block entities save now travels with it. */
        default void beforeMove(ShipMove move) {
        }

        /**
         * Every ship of a crossing has loaded in the destination, or failed ({@code stayed}), and has its new size (a
         * portal of another scale resizes what goes through). Called for a ship crossing alone too, and only for a
         * crossing in which at least one ship got {@link #beforeMove}: a ship that cannot be moved (too tall for the
         * destination, no free plot there) gets no {@code beforeMove}, and with every one refused so nothing is called.
         */
        default void afterMoved(GroupMoved moved) {
        }

        /**
         * The load in the destination failed after {@link #beforeMove}: undo what it did. {@code restored} is the copy
         * back in the source level, with its plot shifted by {@code shift}, or null when that failed too and the ship is
         * restored at the next start.
         */
        default void moveFailed(ShipMove move, @Nullable ServerSubLevel restored, BlockPos shift) {
        }

        /**
         * @return how far apart [blocks] the ties of {@code ship} can hold the ships tied to it, beyond the ships' own sizes
         * (a long coupler, a tow line), 0 for nothing more. Ships tied together wait for each other at a portal, and one
         * waiting wholly through is kept from what is behind the portal in its own world as far as its group can push
         * it; ships tie by Sable's {@code getConnectionDependencies} on a block entity, or by a joint between ships
         */
        default double tieReach(ServerSubLevel ship) {
            return 0.0;
        }
    }

    /**
     * One ship about to move. A record mods read and never construct.
     *
     * @param travelling the ships crossing with it, itself included; a partner not in it stays behind (break the tie now).
     *                   Always the ship alone when ships cross in one step instead of straddling
     * @param oldPose    its pose now
     * @param newPose    its pose after the move, in its present plot's terms, at its new size when the portal is of
     *                   another scale (the ship takes it on arrival)
     */
    public record ShipMove(ServerSubLevel ship, ServerLevel source, ServerLevel destination, Set<UUID> travelling,
                           Pose3dc oldPose, Pose3dc newPose) {
        /** @return where a world position of the source level carried with the ship ends up in the destination */
        public Vec3 mapPoint(final Vec3 worldPoint) {
            return this.newPose.transformPosition(this.oldPose.transformPositionInverse(worldPoint));
        }

        /**
         * @return a displacement carried with the ship (the difference of two world points, a linear velocity), in the
         * destination: turned, and scaled when the ship changes size
         */
        public Vec3 mapDisplacement(final Vec3 displacement) {
            return this.mapPoint(displacement).subtract(this.mapPoint(Vec3.ZERO));
        }

        /** @return a direction carried with the ship (a normal, an axis, an angular velocity), in the destination: turned only */
        public Vec3 mapDirection(final Vec3 direction) {
            return this.newPose.transformNormal(this.oldPose.transformNormalInverse(direction));
        }
    }

    /**
     * A crossing done. A record mods read and never construct.
     *
     * @param shifts the ships that arrived, each with its plot shift (often zero): add it to any plot position that names
     *               that ship, whichever ship saved it
     * @param stayed the ships of the crossing that did not arrive, refused before their move (no {@code beforeMove}) or
     *               failed after it ({@code moveFailed}): a tie to one of them now spans two places, break it
     */
    public record GroupMoved(ServerLevel source, ServerLevel destination, Map<UUID, BlockPos> shifts, Set<UUID> stayed) {
    }

    /** Adds {@code listener}; without Sable there are no crossings, and it is never called. */
    public static void addListener(final Listener listener) {
        if (SableCheck.LOADED) {
            IPShipCrossingHooks.addListener(listener);
        }
    }
}
