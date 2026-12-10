/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_straddle;

import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * What {@code iprevamped.api.IPStraddleAPI} answers, read from the sessions on either side: the server's
 * ({@link IPStraddleSessions}) or the client's ({@code IPStraddleClientSessions}, the ones it draws with). Internal: the
 * API class turns these into its own records.
 */
public final class IPStraddleAPIImpl {
    /** One session, with the fields of the API's record; see {@code IPStraddleAPI.ShipSession}. */
    public record Session(UUID portal, ResourceKey<Level> destDim, Vec3 origin, Vec3 normal, Vec3 axisW, Vec3 axisH,
                          double halfW, double halfH, IPPortalSimilarity map, @Nullable Carriers carriers) {
    }

    /** The ships a portal is mounted on, null for a fixed side, and the portal's map between their frames. */
    public record Carriers(@Nullable UUID source, @Nullable UUID destination, IPPortalSimilarity map) {
    }

    private IPStraddleAPIImpl() {
    }

    /** @return the sessions of {@code ship}, ordered by portal UUID, empty when it straddles nothing */
    public static List<Session> sessionsOf(final SubLevel ship) {
        final List<Session> sessions = ship.getLevel().isClientSide() ? clientSessionsOf(ship) : serverSessionsOf(ship);
        if (sessions.size() > 1) {
            sessions.sort(Comparator.comparing(session -> session.portal().toString()));
        }
        return sessions;
    }

    private static List<Session> serverSessionsOf(final SubLevel ship) {
        if (ship.isRemoved()) {
            return new ArrayList<>(0);
        }
        final List<Session> result = new ArrayList<>(1);
        IPStraddleSessions.forEach(session -> {
            if (session.ship == ship) {
                final Portal portal = session.portal;
                result.add(new Session(portal.getUUID(), session.dest.dimension(), session.origin, session.normal,
                        session.axisW, session.axisH, session.width * 0.5, session.height * 0.5,
                        session.map, session.mount == null ? null : new Carriers(
                                session.mount.source() == null ? null : session.mount.source().getUniqueId(),
                                session.mount.destination() == null ? null : session.mount.destination().getUniqueId(),
                                IPStraddleSessions.carrierMap(session))));
            }
        });
        return result;
    }

    private static List<Session> clientSessionsOf(final SubLevel ship) {
        final List<Session> result = new ArrayList<>(1);
        for (final qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleClientSessions.Session session
                : qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleClientSessions.renderSessionsOf(ship)) {
            result.add(new Session(session.portal(), session.destDim(), session.origin(), session.normal(),
                    session.axisW(), session.axisH(), session.halfW(), session.halfH(), session.map(),
                    qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleClientSessions.carriersOf(session)));
        }
        return result;
    }

    /**
     * The ships straddling {@code portal} or its flipped twin (waiting for their group included), and with
     * {@code asExit} also those whose far half is at it (sessions of its reverse or parallel portal). Server only.
     */
    public static List<dev.ryanhcode.sable.sublevel.ServerSubLevel> shipsUsing(final Portal portal, final boolean asExit) {
        final qouteall.imm_ptl.core.portal.PortalExtension links = qouteall.imm_ptl.core.portal.PortalExtension.get(portal);
        final java.util.Set<UUID> faces = new java.util.HashSet<>();
        faces.add(portal.getUUID());
        if (links.flippedPortalId != null) {
            faces.add(links.flippedPortalId);
        }
        if (asExit) {
            if (links.reversePortalId != null) {
                faces.add(links.reversePortalId);
            }
            if (links.parallelPortalId != null) {
                faces.add(links.parallelPortalId);
            }
        }
        final java.util.LinkedHashSet<dev.ryanhcode.sable.sublevel.ServerSubLevel> ships = new java.util.LinkedHashSet<>();
        IPStraddleSessions.forEach(session -> {
            if (faces.contains(session.key.portal()) && !session.ship.isRemoved()) {
                ships.add(session.ship);
            }
        });
        return List.copyOf(ships);
    }
}
