/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.client.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.render.optimization.IPSectionGlNames;

/**
 * The names of a section column's vertex buffers come from {@link IPSectionGlNames} while
 * {@code ImmPtlViewArea} makes the column. Wrapped at the call site, so other mods' hooks inside
 * {@code GlStateManager._glGenBuffers} still run for every other vertex buffer.
 */
@Mixin(VertexBuffer.class)
public class MixinVertexBuffer_SectionNames {
    @WrapOperation(
        method = "<init>",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/GlStateManager;_glGenBuffers()I",
            remap = false
        )
    )
    private int ip_sectionBufferName(Operation<Integer> original) {
        return IPSectionGlNames.isActive() ? IPSectionGlNames.takeBuffer() : original.call();
    }

    @WrapOperation(
        method = "<init>",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/GlStateManager;_glGenVertexArrays()I",
            remap = false
        )
    )
    private int ip_sectionArrayName(Operation<Integer> original) {
        return IPSectionGlNames.isActive() ? IPSectionGlNames.takeArray() : original.call();
    }
}
