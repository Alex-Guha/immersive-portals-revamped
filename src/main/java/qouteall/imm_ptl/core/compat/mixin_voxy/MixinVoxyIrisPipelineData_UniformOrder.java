/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_voxy;

import me.cortex.voxy.client.iris.IrisVoxyRenderPipelineData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Voxy lays a pack's uniforms out in the order Iris's map of custom uniforms gives them, which goes by identity hash and
 * so differs between two Iris pipelines of one pack. In order of their names, every pipeline's layout is the same, and a
 * render system's compiled shaders can draw through any of them ({@code IPVoxyIrisPipelines.attachToPass}).
 */
@Mixin(value = IrisVoxyRenderPipelineData.class, remap = false)
public class MixinVoxyIrisPipelineData_UniformOrder {
    @ModifyVariable(method = "createUniformLayoutStructAndUpdater", at = @At("HEAD"), argsOnly = true, require = 0)
    private static List<?> ip_orderByName(List<?> uniforms) {
        List<Object> sorted = new ArrayList<>(uniforms);
        // records of a private type: "UniformWritingHolder[name=<unique name>, ..."
        sorted.sort(Comparator.comparing(Object::toString));
        return sorted;
    }
}
