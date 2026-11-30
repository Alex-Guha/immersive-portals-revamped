/*
 * Immersive Portals Revamped - reconstructed and modified file.
 * Original: Immersive Aeronautics 1.1.4 by ItsSoBread (Apache License 2.0), a derivative of
 * Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0). Rebuilt as source from the
 * binary release and modified for Immersive Portals Revamped, 2026. This project's changes are
 * licensed under the PolyForm Shield License 1.0.0; the original code stays under the Apache
 * License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import com.mojang.logging.LogUtils;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * Optional hook for the {@code sable_player_ragdoll} mod: players flagged via {@link #suppressFor} have their
 * ragdoll start event vetoed for {@value #SUPPRESS_TICKS} ticks while being carried through a portal, and
 * {@link #isRagdollSubLevel} keeps ragdolls out of the one-step crossing (it moves ships one by one; a ragdoll is six
 * jointed ones). Ragdolls straddle and are handed off as a jointed group: {@link #unseatForHandoff} and
 * {@link #afterHandoff} take the ragdolled player across with them. All ragdoll classes are isolated in
 * {@link IPShipRagdollGuardImpl}; everything is a no-op when the mod is absent.
 */
public final class IPShipRagdollGuard {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final long SUPPRESS_TICKS = 100L;
    private static final Map<UUID, Long> SUPPRESS_UNTIL = new HashMap<>();
    private static boolean registered;
    private static boolean checked;
    private static boolean modPresent;

    private IPShipRagdollGuard() {
    }

    public static void tryRegister() {
        if (!registered) {
            registered = true;

            try {
                if (!isModPresent()) {
                    return;
                }

                IPShipRagdollGuardImpl.register();
                LOGGER.debug("[IPShipRagdoll] ragdoll suppression active during ship portal crossings");
            } catch (Throwable e) {
                LOGGER.warn("[IPShipRagdoll] could not hook ragdoll events: {}", e.toString());
            }
        }
    }

    private static boolean isModPresent() {
        if (!checked) {
            checked = true;

            try {
                modPresent = ModList.get().isLoaded("sable_player_ragdoll");
            } catch (Throwable e) {
                modPresent = false;
            }
        }

        return modPresent;
    }

    public static boolean isRagdollSubLevel(Object subLevel) {
        if (!isModPresent()) {
            return false;
        } else {
            try {
                return IPShipRagdollGuardImpl.isRagdollSubLevel(subLevel);
            } catch (Throwable e) {
                return false;
            }
        }
    }

    /** A ragdolled player taken off the ragdoll's seat for a hand-off, and the torso to seat them on again. */
    public record Seated(UUID player, UUID torso) {
    }

    /** Whether {@code vehicle} is the seat a ragdolled player rides. */
    public static boolean isRagdollSeat(Entity vehicle) {
        if (vehicle == null || !isModPresent()) {
            return false;
        }
        try {
            return IPShipRagdollGuardImpl.isRagdollSeat(vehicle);
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * Before the ships of {@code group} are handed off from {@code level}: the players riding a ragdoll among them get
     * off its seat the way the ragdoll mod lets them off at a logout (any other dismount it refuses, and later takes as
     * the player ending the ragdoll), so the move does not try to unseat them.
     */
    public static List<Seated> unseatForHandoff(ServerLevel level, Set<UUID> group) {
        if (!isModPresent()) {
            return List.of();
        }
        try {
            return IPShipRagdollGuardImpl.unseatForHandoff(level, group);
        } catch (Throwable e) {
            LOGGER.warn("[IPShipRagdoll] could not unseat ragdoll riders for a hand-off: {}", e.toString());
            return List.of();
        }
    }

    /**
     * After the ships {@code moved} were handed off from {@code source} into {@code dest} through {@code portal}: the
     * ragdolls among them are joined up again at once (the ragdoll mod would only find its parts again after up to a
     * second, letting them drift apart), their impact sampling forgets the velocity from before the portal, and the
     * players of {@code seated} go through and sit on their ragdoll again (in {@code source} when it stayed there).
     */
    public static void afterHandoff(ServerLevel source, @Nullable ServerLevel dest, Set<UUID> moved, List<Seated> seated,
                                    Portal portal) {
        if (!isModPresent() || (moved.isEmpty() && seated.isEmpty())) {
            return;
        }
        try {
            IPShipRagdollGuardImpl.afterHandoff(source, dest, moved, seated, portal);
        } catch (Throwable e) {
            LOGGER.warn("[IPShipRagdoll] could not finish a ragdoll's hand-off: {}", e.toString());
        }
    }

    /** Test hook: spawns a ragdoll with no player; what happened, as a line. */
    public static String spawnDemo(ServerLevel level, Vec3 pos, Vec3 velocity) {
        if (!isModPresent()) {
            return "Sable Player Ragdoll is not loaded";
        }
        return IPShipRagdollGuardImpl.spawnDemo(level, pos, velocity);
    }

    /** Test hook: every ragdoll, its parts' levels and its live joints, a line each. */
    public static List<String> describe(MinecraftServer server) {
        if (!isModPresent()) {
            return List.of("Sable Player Ragdoll is not loaded");
        }
        return IPShipRagdollGuardImpl.describe(server);
    }

    public static void suppressFor(UUID playerId, long nowTick) {
        if (isModPresent()) {
            synchronized (SUPPRESS_UNTIL) {
                SUPPRESS_UNTIL.put(playerId, nowTick + SUPPRESS_TICKS);
            }
        }
    }

    /** Drops the suppressions of a previous server (they hold its tick counts). */
    static void reset() {
        synchronized (SUPPRESS_UNTIL) {
            SUPPRESS_UNTIL.clear();
        }
    }

    public static boolean isSuppressed(UUID playerId, long nowTick) {
        synchronized (SUPPRESS_UNTIL) {
            if (SUPPRESS_UNTIL.isEmpty()) {
                return false;
            } else {
                SUPPRESS_UNTIL.values().removeIf(until -> until < nowTick);
                Long until = SUPPRESS_UNTIL.get(playerId);
                return until != null && until >= nowTick;
            }
        }
    }
}
