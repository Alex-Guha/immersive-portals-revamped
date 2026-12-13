/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import iprevamped.api.IPShipCrossingAPI;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.slf4j.Logger;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Calls the listeners of {@code iprevamped.api.IPShipCrossingAPI} (no promise: only the API class is one) at fixed points
 * of a move: {@link #beforeMove} after the refusal checks and before our own compat prepares the ship
 * ({@code IPSableBridge.moveThroughPortal}), {@link #afterMoved} once per crossing after our own fixes (joints, rope
 * anchors), only for one in which some ship got {@link #beforeMove}, {@link #moveFailed} after a failed load is restored. A listener that throws is logged once and skipped.
 */
public final class IPShipCrossingHooks {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final List<IPShipCrossingAPI.Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Set<IPShipCrossingAPI.Listener> THREW = new HashSet<>();
    /** The ships given {@link #beforeMove} whose crossing has not had its {@link #afterMoved} yet. */
    private static final Set<UUID> STARTED = new HashSet<>();

    private IPShipCrossingHooks() {
    }

    public static void addListener(final IPShipCrossingAPI.Listener listener) {
        LISTENERS.add(listener);
    }

    static boolean any() {
        return !LISTENERS.isEmpty();
    }

    /**
     * The move of {@code ship} to {@code destPos}, its orientation premultiplied by {@code rotation} (null: unchanged)
     * and its size multiplied by {@code sizeFactor} (a portal of another scale resizes it on arrival).
     */
    static IPShipCrossingAPI.ShipMove moveOf(final ServerSubLevel ship, final ServerLevel source, final ServerLevel destination,
                                             final Set<UUID> travelling, final Vec3 destPos, @Nullable final Quaterniond rotation,
                                             final double sizeFactor) {
        final Pose3d oldPose = new Pose3d(ship.logicalPose());
        final Pose3d newPose = new Pose3d(oldPose);
        newPose.position().set(destPos.x, destPos.y, destPos.z);
        if (rotation != null) {
            newPose.orientation().premul(rotation);
        }
        if (sizeFactor != 1.0) {
            newPose.scale().mul(sizeFactor);
        }
        return new IPShipCrossingAPI.ShipMove(ship, source, destination, Set.copyOf(travelling), oldPose, newPose);
    }

    static void beforeMove(final IPShipCrossingAPI.ShipMove move) {
        STARTED.add(move.ship().getUniqueId());
        fire("beforeMove", listener -> listener.beforeMove(move));
    }

    static void moveFailed(final IPShipCrossingAPI.ShipMove move, @Nullable final ServerSubLevel restored, final BlockPos shift) {
        fire("moveFailed", listener -> listener.moveFailed(move, restored, shift));
    }

    public static void afterMoved(final ServerLevel source, final ServerLevel destination, final Map<UUID, BlockPos> shifts,
                                  final Set<UUID> group) {
        // only a crossing that started: none of its ships got beforeMove when every one was refused before its move
        // (not movable, or the hand-off's last check), and nothing happened that a listener would need to finish
        if (!STARTED.removeAll(group) || LISTENERS.isEmpty()) {
            return;
        }
        final Set<UUID> stayed = new HashSet<>(group);
        stayed.removeAll(shifts.keySet());
        final IPShipCrossingAPI.GroupMoved moved = new IPShipCrossingAPI.GroupMoved(source, destination, Map.copyOf(shifts), Set.copyOf(stayed));
        fire("afterMoved", listener -> listener.afterMoved(moved));
    }

    /** @return the longest reach [blocks] any listener gives the ties of {@code ship} (0 without listeners) */
    public static double tieReach(final ServerSubLevel ship) {
        double reach = 0.0;
        for (final IPShipCrossingAPI.Listener listener : LISTENERS) {
            try {
                final double r = listener.tieReach(ship);
                if (Double.isFinite(r) && r > reach) {
                    reach = r;
                }
            } catch (final RuntimeException e) {
                if (THREW.add(listener)) {
                    LOGGER.error("[IPShipPortal] a mod's ship crossing listener threw in tieReach (logged once): {}", listener, e);
                }
            }
        }
        return reach;
    }

    private static void fire(final String hook, final Consumer<IPShipCrossingAPI.Listener> call) {
        for (final IPShipCrossingAPI.Listener listener : LISTENERS) {
            try {
                call.accept(listener);
            } catch (final RuntimeException e) {
                if (THREW.add(listener)) {
                    LOGGER.error("[IPShipPortal] a mod's ship crossing listener threw in {} (logged once): {}", hook, listener, e);
                }
            }
        }
    }
}
