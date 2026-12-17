/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.collision;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.ducks.IEEntity;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;

import java.util.ArrayList;
import java.util.List;

/**
 * The server's check of a player's move for new collisions ({@code ServerGamePacketListenerImpl
 * .isPlayerCollidingWithAnythingNew}, which IP makes portal-aware) with the portals the move goes into, not only those on
 * the player's collision list. The server drops a portal from that list once the player's eye is past its plane, which
 * for a fast fall into a floor portal comes before the client's crossing does, and the move's box behind the plane then
 * met the floor the portal lies on: the server pulled the player back above it, and a crossing that arrived before the
 * client had answered was refused ("has awaiting teleport"), leaving the player in the floor. A portal counts when the
 * player, from where the server has them, is in front of it and the move's box reaches it: the part of the box behind
 * it is not in this world.
 */
public final class IPMoveCheckPortals {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Log lines left for moves still refused beside a portal (a diagnostic, for in-game tests). */
    private static int logBudget = 200;
    /**
     * How long [server ticks] a portal a player touched or moved into keeps counting: a fast fall reaches the server as
     * moves wholly past the plane before the client's crossing arrives (2 to 3 blocks a tick), each checked from a
     * position already behind it.
     */
    private static final int RECENT_TICKS = 10;

    /**
     * Per player (by entity, so a respawned player starts afresh) the portals of its last moves, each with the server tick
     * it was last at it; server thread only.
     */
    private static final java.util.Map<ServerPlayer, java.util.Map<Portal, Integer>> RECENT = new java.util.WeakHashMap<>();

    private IPMoveCheckPortals() {
    }

    /**
     * Whether the move from {@code oldBox} to {@code newBox} meets something new once cut at the portals it goes into,
     * as IP's check (collisions of the cut new box that the cut old box does not touch).
     */
    public static boolean collidesNewAcrossPortals(final ServerPlayer player, final Level level, final AABB oldBox, final AABB newBox) {
        final List<Portal> portals = portalsEntered(player, level, oldBox.minmax(newBox), newBox.getCenter().subtract(oldBox.getCenter()));
        if (portals.isEmpty()) {
            return true;
        }
        remember(player, portals);
        AABB cutNew = newBox;
        AABB cutOld = oldBox;
        for (final Portal portal : portals) {
            cutNew = cutNew == null ? null : portal.getPortalShape().transformEntityActiveCollisionBox(portal, cutNew, player);
            cutOld = cutOld == null ? null : portal.getPortalShape().transformEntityActiveCollisionBox(portal, cutOld, player);
        }
        if (cutNew == null) {
            return false;
        }
        final VoxelShape oldShape = cutOld == null ? Shapes.empty() : Shapes.create(cutOld.deflate(1.0E-5F));
        for (final VoxelShape shape : level.getCollisions(player, cutNew.deflate(1.0E-5F))) {
            if (!Shapes.joinIsNotEmpty(shape, oldShape, BooleanOp.AND)) {
                if (logBudget > 0) {
                    logBudget--;
                    LOGGER.info("[IPMoveCheck] {} moving {} -> {} still meets {} beside {}", player.getName().getString(),
                            fmt(oldBox.getCenter()), fmt(newBox.getCenter()), shape.bounds(), portals);
                }
                return true;
            }
        }
        return false;
    }

    /**
     * Puts on the player's collision list the portals {@code attemptedMove} goes into (as for the move check), before the
     * server collides the move. The server runs a player's own movement step every tick from the client's last position
     * ({@code ServerPlayer.travel} in {@code doTick}); right after a crossing the list is empty, and in a fall through a
     * portal loop that step met the floor under the floor portal: on the ground with the fall so far, the player took the
     * fall damage every few loops.
     */
    public static void addEnteredPortals(final ServerPlayer player, final Vec3 attemptedMove) {
        final AABB box = player.getBoundingBox();
        final List<Portal> portals = portalsEntered(player, player.level(), box.minmax(box.move(attemptedMove)), attemptedMove);
        if (portals.isEmpty()) {
            return;
        }
        remember(player, portals);
        for (final Portal portal : portals) {
            final PortalCollisionHandler collisions = ((IEEntity) player).ip_getPortalCollisionHandler();
            if (collisions == null || !collisions.getCollidingPortals().contains(portal)) {
                ((IEEntity) player).ip_notifyCollidingWithPortal(portal);
            }
        }
    }

    /**
     * Notes the portals the player collides with at the start of a move check (IP's collision list), so that they keep
     * counting for {@value #RECENT_TICKS} ticks after the list drops them.
     */
    public static void noteColliding(final ServerPlayer player, @Nullable final PortalCollisionHandler collisions) {
        if (collisions != null && collisions.hasCollisionEntry()) {
            remember(player, List.copyOf(collisions.getCollidingPortals()));
        }
    }

    private static void remember(final ServerPlayer player, final List<Portal> portals) {
        final int tick = player.server.getTickCount();
        final java.util.Map<Portal, Integer> recent = RECENT.computeIfAbsent(player, p -> new java.util.HashMap<>());
        recent.values().removeIf(at -> tick - at > RECENT_TICKS);
        for (final Portal portal : portals) {
            recent.put(portal, tick);
        }
    }

    /** The portals the player was at in the last {@value #RECENT_TICKS} ticks. */
    private static java.util.Set<Portal> recentOf(final ServerPlayer player) {
        final java.util.Map<Portal, Integer> recent = RECENT.get(player);
        if (recent == null) {
            return java.util.Set.of();
        }
        final int tick = player.server.getTickCount();
        final java.util.Set<Portal> found = new java.util.HashSet<>();
        recent.forEach((portal, at) -> {
            if (tick - at <= RECENT_TICKS && !portal.isRemoved()) {
                found.add(portal);
            }
        });
        return found;
    }

    /**
     * The portals, normal and global, that the swept box reaches and that the player is in front of or touched or moved
     * into in the last {@value #RECENT_TICKS} ticks.
     */
    private static List<Portal> portalsEntered(final ServerPlayer player, final Level level, final AABB swept, final Vec3 move) {
        final Vec3 eye = player.getEyePosition();
        final java.util.Set<Portal> recentPortals = recentOf(player);
        final List<Portal> found = new ArrayList<>(McHelper.findEntitiesByBox(Portal.class, level, swept.inflate(0.5),
                IPGlobal.maxNormalPortalRadius, p -> mayEnter(player, p, eye, swept, move, recentPortals)));
        // a fast fall reaches the server more than the search's half block past the plane
        for (final Portal portal : recentPortals) {
            if (!found.contains(portal) && portal.level() == level && mayEnter(player, portal, eye, swept, move, recentPortals)) {
                found.add(portal);
            }
        }
        for (final Portal portal : GlobalPortalStorage.getGlobalPortals(level)) {
            if (mayEnter(player, portal, eye, swept, move, recentPortals)) {
                found.add(portal);
            }
        }
        return found;
    }

    private static boolean mayEnter(final ServerPlayer player, final Portal portal, final Vec3 eye, final AABB swept,
                                    final Vec3 move, final java.util.Set<Portal> recent) {
        if (!portal.getHasCrossPortalCollision()) {
            return false;
        }
        if (CollisionHelper.mayEntityCollideWithPortal(player, portal, eye, swept)) {
            return true;
        }
        // already past its plane: it counts if the player was at it just now and the move goes on deeper behind it, and
        // only within its opening. A floor portal's reverse face met below the floor, when the player is back at the top
        // of a loop moving down onto it, does not (its other side collided, stopping the player in mid-air)
        return recent.contains(portal) && move.dot(portal.getNormal()) < 0 && portal.canCollideWithEntity(player)
                && portal.getPortalShape().isBoxInPortalProjection(portal.getThisSideState(), swept);
    }

    @Nullable
    private static String fmt(final Vec3 v) {
        return String.format(java.util.Locale.ROOT, "(%.3f, %.3f, %.3f)", v.x, v.y, v.z);
    }
}
