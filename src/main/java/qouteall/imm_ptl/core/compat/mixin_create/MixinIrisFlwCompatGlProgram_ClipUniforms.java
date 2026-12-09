/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import dev.engine_room.flywheel.backend.gl.shader.GlProgram;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.create_integration.IPIrisFlwClip;

/** Iris Flywheel Compat's programs bind without {@code GlProgram.bind}: IP's clip uniforms are set here ({@link IPIrisFlwClip}). */
@Mixin(targets = "top.leonx.irisflw.flywheel.IrisFlwCompatGlProgram", remap = false)
public class MixinIrisFlwCompatGlProgram_ClipUniforms {
    @Inject(method = "bind", at = @At("TAIL"), require = 0, expect = 0)
    private void ip_setClipUniforms(CallbackInfo ci) {
        IPIrisFlwClip.setBindUniforms((GlProgram) (Object) this);
    }
}
