/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import dev.engine_room.flywheel.api.material.LightShader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import qouteall.imm_ptl.core.compat.create_integration.IPIrisFlwClip;

/** Adds IP's clip planes to the Flywheel half of each Iris Flywheel Compat program before it is merged into the pack's ({@link IPIrisFlwClip}). */
@Mixin(targets = "top.leonx.irisflw.backend.IrisProgramLinker", remap = false)
public class MixinIrisFlwProgramLinker_ClipSource {
    @ModifyArg(
        method = "getIrisShaderLinkResult",
        at = @At(
            value = "INVOKE",
            target = "Ltop/leonx/irisflw/transformer/GlslTransformerVertPatcher;patch(Ljava/lang/String;Ljava/lang/String;ZZLdev/engine_room/flywheel/api/material/LightShader;ZZ)Ljava/lang/String;"
        ),
        index = 1,
        require = 0,
        expect = 0
    )
    private String ip_addClipPlanes(
        String packSource, String flwSource, boolean shadow, boolean embedded, LightShader light, boolean extendedFormat, boolean sable
    ) {
        return IPIrisFlwClip.patchFlywheelSource(packSource, flwSource, shadow);
    }
}
