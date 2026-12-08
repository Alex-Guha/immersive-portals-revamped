/*
 * Immersive Portals Revamped - reconstructed and modified file.
 * Original: Immersive Aeronautics 1.1.4 by ItsSoBread (Apache License 2.0), a derivative of
 * Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0). Rebuilt as source from the
 * binary release and modified for Immersive Portals Revamped, 2026. This project's changes are
 * licensed under the PolyForm Shield License 1.0.0; the original code stays under the Apache
 * License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.compat.mixin_sable;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Drops a compiled section's notice when the graph has no state ({@code waitAndReset(null)}: its renderer was
 * disposed or is between levels). With Sodium, Sable builds every ship's sections through one vanilla
 * dispatcher for the whole game session, tied to whichever {@code LevelRenderer} was current when the first
 * ship arrived; IP keeps one renderer per dimension and disposes all but the current one at a vanilla
 * dimension change, so that dispatcher can outlive its renderer and keep reporting into a graph that is gone.
 * Nothing is lost: a renderer that gets a level again starts a full graph update, which finds every compiled
 * section. Called from the section builder threads as well as the render thread, so the state may be
 * cleared between the check and vanilla's own read: that case is dropped too.
 */
@Mixin(SectionOcclusionGraph.class)
public class MixinSectionOcclusionGraph_NullGuard {
    @Shadow
    @Final
    private AtomicReference<?> currentGraph;

    @WrapMethod(method = "onSectionCompiled")
    private void ip$dropWithoutGraph(RenderSection section, Operation<Void> original) {
        if (this.currentGraph.get() == null) {
            return;
        }
        try {
            original.call(section);
        }
        catch (NullPointerException e) {
            if (this.currentGraph.get() != null) {
                throw e;
            }
        }
    }
}
