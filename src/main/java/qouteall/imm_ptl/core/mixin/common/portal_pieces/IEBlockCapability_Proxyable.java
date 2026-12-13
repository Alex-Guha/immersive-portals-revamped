/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.portal_pieces;

import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.common.util.TriState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Whether a block capability's mod marked it proxyable, non-proxyable or neither. NeoForge's own
 * {@link BlockCapability#isProxyable()} tells only the first; a capability marked non-proxyable must not be forwarded
 * to another block ({@code IPPortalCapabilities.passesThroughPortals}).
 */
@Mixin(value = BlockCapability.class, remap = false)
public interface IEBlockCapability_Proxyable {
    @Accessor("proxyable")
    TriState ip_getProxyable();
}
