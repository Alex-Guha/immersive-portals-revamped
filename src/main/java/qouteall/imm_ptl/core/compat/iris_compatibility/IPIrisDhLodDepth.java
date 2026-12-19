/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.iris_compatibility;

import net.irisshaders.iris.compat.dh.DHCompat;
import qouteall.imm_ptl.core.compat.dh_integration.IPDhLodOcclusion;
import qouteall.imm_ptl.core.compat.dh_integration.IPDhLodOcclusionCapture;
import qouteall.imm_ptl.core.compat.dh_integration.IPDhPortalView;

/**
 * Portals hidden behind Distant Horizons' LODs with a shader pack ({@link IPDhLodOcclusion}).
 * <p>
 * The pack draws the LODs into its own colour buffers, never Minecraft's depth, so a portal's view area passes the
 * depth test wherever vanilla terrain ends: a dimension stack's floor, drawn past the render distance
 * ({@code portalDrawDistance}), showed the dimension below from the edge of the terrain to the horizon, over the LODs.
 * DH's depth texture still holds the pass's LODs, drawn with Iris's {@code dhProjection}; it is copied before the
 * pass's first portal is tested (later passes overwrite it), and the view area then discards what lies behind it.
 */
public final class IPIrisDhLodDepth {
    private IPIrisDhLodDepth() {
    }

    /** Called by {@code IrisPortalRenderer} in each pass before its portals are drawn. */
    public static void captureForPass() {
        if (!IPDhLodOcclusion.ENABLED || !IPDhPortalView.isDhLoaded() || !IrisInterface.invoker.isShaders()) {
            return;
        }
        // no LODs drawn (DH's rendering off, or a pack without DH support, where DH draws and applies them itself)
        if (!DHCompat.hasRenderingEnabled() || DHCompat.lastPackIncompatible()) {
            return;
        }
        IPDhLodOcclusionCapture.captureForShaderPack(DHCompat.getProjection());
    }
}
