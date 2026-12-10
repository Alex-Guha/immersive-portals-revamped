/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import iprevamped.api.IPPortalRayAPI;
import org.jetbrains.annotations.Nullable;

/**
 * Create Aeronautics' (Simulated) lasers through portals: laser pointers, laser sensors and optical sensors
 * ({@code LaserBehaviour}). Simulated casts the beam in its block's own level only, so a beam into a portal went on
 * through the world behind it. {@code MixinLaserBehaviour_Portals} continues it with {@link IPPortalRayAPI#continueThrough}
 * (as another mod would): the beam's hit results become those of the trace, placed on the beam's unfolded straight line
 * (distances read off them are path lengths), and the block is looked up in {@link IPPortalRayAPI.Trace#level()}.
 */
public final class IPLaserPortals {
    private IPLaserPortals() {
    }

    /** Implemented by {@code LaserBehaviour} (mixin): the beam after its last cast, null when Simulated's own hits stand. */
    public interface Holder {
        @Nullable
        IPPortalRayAPI.Trace ip$portalTrace();
    }
}
