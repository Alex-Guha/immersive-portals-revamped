/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import dev.engine_room.flywheel.backend.gl.shader.GlProgram;
import net.irisshaders.iris.Iris;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Iris &amp; Oculus Flywheel Compat links each of its programs as an Iris shader of the Iris pipeline current at the
 * program's first use, and that shader draws into its own pipeline's framebuffers. It keeps one program per key for
 * every pipeline, which holds while Iris has one pipeline at a time; with portals each dimension keeps its own
 * pipeline, and a program linked in one drew its Flywheel parts into that pipeline's targets from every other
 * (Create parts invisible in all but one dimension). Programs are kept per pipeline here, linked in the pipeline that
 * draws them; they are deleted with the harness, as its own are (on any pipeline's destruction).
 */
@Mixin(targets = "top.leonx.irisflw.backend.IrisCompilationHarness", remap = false)
public abstract class MixinIrisFlwCompilationHarness_PerPipeline {
    @Unique
    private static final Object ip_NO_PIPELINE = new Object();

    @Unique
    private final Map<Object, Map<Object, GlProgram>> ip_programsByPipeline = new IdentityHashMap<>();

    @Shadow
    private GlProgram compile(Object key) {
        throw new AssertionError();
    }

    @Inject(method = "get", at = @At("HEAD"), cancellable = true, require = 0, expect = 0)
    private void ip_getForPipeline(Object key, CallbackInfoReturnable<GlProgram> cir) {
        Object pipeline = Iris.getPipelineManager().getPipelineNullable();
        Map<Object, GlProgram> programs = ip_programsByPipeline.computeIfAbsent(
            pipeline == null ? ip_NO_PIPELINE : pipeline, p -> new HashMap<>()
        );
        GlProgram program = programs.get(key);
        if (program == null) {
            program = compile(key);
            programs.put(key, program);
        }
        cir.setReturnValue(program);
    }

    @Inject(method = "delete", at = @At("TAIL"), require = 0, expect = 0)
    private void ip_deleteAll(CallbackInfo ci) {
        for (Map<Object, GlProgram> programs : ip_programsByPipeline.values()) {
            programs.values().forEach(GlProgram::delete);
        }
        ip_programsByPipeline.clear();
    }
}
