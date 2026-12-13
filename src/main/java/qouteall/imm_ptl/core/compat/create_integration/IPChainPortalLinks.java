/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import iprevamped.api.IPPortalLinkAPI;
import net.minecraft.core.BlockPos;

import java.util.Map;

/** Create's chain conveyor wheel, with its connections that go through a portal (by its unfolded offset). */
public interface IPChainPortalLinks {
    Map<BlockPos, IPPortalLinkAPI.PortalTarget> ip_portalLinks();
}
