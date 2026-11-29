/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_sable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBuffers;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.ducks.IEWorldRenderer;

/**
 * Makes Sable's ship block-entity renderer draw into the render buffers of the pass being rendered.
 * <p>
 * {@code VanillaSubLevelBlockEntityRenderer} keeps the {@link RenderBuffers} it was given when its
 * {@code LevelRenderer} was built, which is always the main set. IP's portal pass swaps in a secondary set
 * ({@code IPGlobal.useSecondaryEntityVertexConsumer}) and flushes only that one, so block entities on ships
 * seen through a portal were written into the main buffers and drawn later by the main view: missing from
 * the portal view, and drawn with the main view's state over the player's own dimension (the block-entity
 * "ghosts" of a ship in the other dimension). Before each draw the field is pointed at the buffers of the
 * level render in progress ({@code Minecraft.levelRenderer}'s): IP's secondary set in a portal pass, the main set
 * otherwise, and Iris's shadow set in Iris's shadow pass. Not {@code Minecraft.renderBuffers()}: Iris swaps only the
 * level renderer's buffers for its shadow pass, so a renderer another mod builds there on the shadow set (Iris Veil
 * Compat draws ship block entities into the shadow map with the shadow camera's matrix in their poses) was moved to
 * the main set, and the main view drew those block entities where the shadow camera put them.
 */
@Mixin(
    targets = "dev.ryanhcode.sable.mixinhelpers.sublevel_render.vanilla.VanillaSubLevelBlockEntityRenderer",
    remap = false
)
public class MixinSableBlockEntityRenderer_CurrentBuffers {
    @Shadow
    @Final
    @Mutable
    private RenderBuffers renderBuffers;

    @Inject(
        method = "renderSingleBE",
        at = @At("HEAD"),
        require = 0
    )
    private void ip_useCurrentRenderBuffers(CallbackInfo ci) {
        if (!(Minecraft.getInstance().levelRenderer instanceof IEWorldRenderer levelRenderer)) {
            return;
        }
        RenderBuffers current = levelRenderer.ip_getRenderBuffers();
        if (current != null && current != this.renderBuffers) {
            this.renderBuffers = current;
        }
    }
}
