/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_voxy;

import me.cortex.voxy.client.core.AbstractRenderPipeline;
import me.cortex.voxy.client.core.VoxyRenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The pipeline a Voxy render system draws through ({@code IPVoxyIrisPipelines}). */
@Mixin(value = VoxyRenderSystem.class, remap = false)
public interface IPVoxyRenderSystemAccessor {
    @Accessor("pipeline")
    AbstractRenderPipeline ip_getPipeline();
}
