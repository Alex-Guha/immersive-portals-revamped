/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleAPIImpl;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Ships straddling portals: a ship resting part way through a portal, each half colliding with the world it is in,
 * until it is wholly through and handed to the destination. Look up a ship's sessions from the ship, on the server or
 * the client, and find which one a point of the ship is past. Requires Sable.
 * <p>
 * From a point on a ship to where it is in the world:
 * <pre>{@code
 * Vec3 point = ship.logicalPose().transformPosition(plotPoint);
 * IPStraddleAPI.ShipSession session = IPStraddleAPI.sessionAt(ship, point);
 * Level level = session == null ? ship.getLevel() : server.getLevel(session.destDim());
 * Vec3 there = session == null ? point : session.map().mapPoint(point);
 * }</pre>
 * Things to know:
 * <ul>
 * <li>Positions are world positions in the ship's own dimension, never plot positions: map a plot position with the
 * ship's pose first ({@code logicalPose()} on the server and in ticks, {@code renderPose()} when drawing).</li>
 * <li>The ship's body stays in its own level and coordinates until it is wholly through. Then it is handed off: a new
 * {@link SubLevel} object with the same UUID, in the destination. Hold neither it nor a {@link ShipSession} across
 * ticks; ask again.</li>
 * <li>The plane is infinite: anything past it counts as past, even if it went around the portal.</li>
 * <li>The plane is updated once per server tick. For a portal fixed in the world that never matters; for a portal
 * mounted on a moving ship, physics substeps see it where it was at the start of the tick.</li>
 * <li>On the client the sessions are the ones the ship is drawn with: they include a session that ended a moment ago,
 * so the answer never disagrees with what the player sees.</li>
 * <li>Call it on the server thread or the client thread only.</li>
 * <li>With straddling off ({@link IPRevampedAPI#isStraddlingOn}), or on a portal ships cross in one step, a ship
 * has no sessions: no special case is needed.</li>
 * </ul>
 */
public final class IPStraddleAPI {
    private IPStraddleAPI() {
    }

    /**
     * A snapshot of one ship straddling one portal. Do not keep it: ask again each tick. A record mods read and never
     * construct, so a component added in a later version is not a break.
     *
     * @param portal      the portal entity's UUID, in the ship's own dimension
     * @param destDim     where the portal leads, which may be the ship's own dimension
     * @param planePoint  the centre of the opening, in the ship's dimension
     * @param planeNormal the unit normal of the plane, from the ship's side towards the destination
     * @param axisW       the unit axis of the opening's width, in the ship's dimension
     * @param axisH       the unit axis of the opening's height, in the ship's dimension
     * @param halfW       half the opening's width, in the ship's dimension ({@code map().mapLength} gives it in the
     *                    destination)
     * @param halfH       half the opening's height, in the ship's dimension
     * @param map         maps the ship's dimension into {@code destDim} through the portal, scale included
     * @param carriers    the ships the portal is mounted on, or null for a portal fixed in the world at both sides
     */
    public record ShipSession(UUID portal, ResourceKey<Level> destDim, Vec3 planePoint, Vec3 planeNormal, Vec3 axisW,
                              Vec3 axisH, double halfW, double halfH, PortalMap map, @Nullable Carriers carriers) {
        /**
         * @return whether a world position in the ship's dimension is past this session's plane: on the far half of the
         * ship, which is in {@code destDim}
         */
        public boolean isPast(final Vec3 worldPoint) {
            return this.planeNormal.dot(worldPoint.subtract(this.planePoint)) > 0.0;
        }
    }

    /**
     * The ships carrying a portal mounted on ships. A record mods read and never construct.
     *
     * @param source      the ship carrying the portal's side in the straddling ship's dimension, or null when that side
     *                    is fixed in the world
     * @param destination the ship carrying the side in {@code destDim}, or null when that side is fixed
     * @param map         the portal's map between the carriers' own spaces: from the source carrier's plot space (the
     *                    ship's dimension when that side is fixed) into the destination carrier's plot space
     *                    ({@code destDim} when that side is fixed). It stays the same while the carriers move, so a
     *                    position found on the far side can be kept in it: the session's map is
     *                    {@code D ∘ map ∘ S⁻¹}, with {@code S} and {@code D} the two carriers' poses (the identity for a
     *                    fixed side): {@code logicalPose()} on the server, {@code renderPose()} on the client
     */
    public record Carriers(@Nullable UUID source, @Nullable UUID destination, PortalMap map) {
    }

    /**
     * @return the ships part way through {@code portal} or its flipped twin now (including those waiting there for ships
     * tied to them), and with {@code asExit} also those whose far half is at this end, through the portals leading back
     * here. A mod can check this before closing a portal, if it wants to wait. Server only; empty without straddling.
     */
    public static List<ServerSubLevel> shipsUsing(final Portal portal, final boolean asExit) {
        return IPStraddleAPIImpl.shipsUsing(portal, asExit);
    }

    /**
     * @return the sessions of {@code ship}, ordered by portal UUID, empty when it straddles nothing. On a client, the
     * ship as the client holds it.
     */
    public static List<ShipSession> sessionsOf(final SubLevel ship) {
        final List<IPStraddleAPIImpl.Session> sessions = IPStraddleAPIImpl.sessionsOf(ship);
        final List<ShipSession> result = new ArrayList<>(sessions.size());
        for (final IPStraddleAPIImpl.Session session : sessions) {
            result.add(toApi(session));
        }
        return List.copyOf(result);
    }

    /**
     * @return the session whose far half holds {@code worldPoint}, or null when the point is on the ship's own side of
     * every plane. A point past two planes at once (two portals side by side) belongs to the one whose opening is
     * nearest it, measured in its plane: the portal it most plausibly went through.
     */
    @Nullable
    public static ShipSession sessionAt(final SubLevel ship, final Vec3 worldPoint) {
        IPStraddleAPIImpl.Session best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (final IPStraddleAPIImpl.Session session : IPStraddleAPIImpl.sessionsOf(ship)) {
            final Vec3 offset = worldPoint.subtract(session.origin());
            if (session.normal().dot(offset) <= 0.0) {
                continue;
            }
            final double outW = Math.max(0.0, Math.abs(offset.dot(session.axisW())) - session.halfW());
            final double outH = Math.max(0.0, Math.abs(offset.dot(session.axisH())) - session.halfH());
            final double distance = outW * outW + outH * outH;
            if (distance < bestDistance) {
                best = session;
                bestDistance = distance;
            }
        }
        return best == null ? null : toApi(best);
    }

    private static ShipSession toApi(final IPStraddleAPIImpl.Session session) {
        final IPStraddleAPIImpl.Carriers carriers = session.carriers();
        return new ShipSession(session.portal(), session.destDim(), session.origin(), session.normal(), session.axisW(),
                session.axisH(), session.halfW(), session.halfH(), PortalMap.wrap(session.map()),
                carriers == null ? null : new Carriers(carriers.source(), carriers.destination(),
                        PortalMap.wrap(carriers.map())));
    }
}
