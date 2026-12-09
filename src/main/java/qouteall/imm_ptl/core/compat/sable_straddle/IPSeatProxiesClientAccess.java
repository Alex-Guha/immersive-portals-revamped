/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_straddle;

import java.util.UUID;

/**
 * The client's side of {@link IPSeatProxies}, for {@code client.IPStraddleSeatsClient}.
 */
public final class IPSeatProxiesClientAccess {
    private IPSeatProxiesClientAccess() {
    }

    public static void add(final UUID proxy) {
        IPSeatProxies.add(proxy, true);
    }

    /**
     * A crossing onto a proxy the server asked this client to make ({@code IPStraddleSeatsClient}); read each frame by
     * IP's client teleportation, which has no Sable classes.
     */
    public static volatile boolean pendingCross;
    /** A look kept from an arrived proxy, to be put back on the arrived ship's seat ({@code IPStraddleSeatsClient}). */
    public static volatile boolean pendingLook;

    public static void remove(final UUID proxy) {
        IPSeatProxies.remove(proxy, true);
    }
}
