/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.create_integration.IPCreateChainPortalPackages;
import qouteall.imm_ptl.core.compat.create_integration.IPCreateChainPortalStrands;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorPackage;
import net.minecraft.core.BlockPos;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * Chain conveyor strands through a portal end at its plane on each side (IPCreateChainPortalStrands); packages near the
 * plane are drawn by Create's own renderBox, cut there (IPCreateChainPortalPackages).
 */
@Mixin(value = ChainConveyorRenderer.class, remap = false)
public abstract class MixinChainConveyorRenderer_Portals {
    @WrapOperation(method = "renderChains", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorRenderer;renderChain(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;FFIIZ)V"))
    private void ip_toThePlane(final PoseStack ms, final MultiBufferSource buffer, final float animation, final float length,
                               final int light1, final int light2, final boolean far, final Operation<Void> original,
                               @Local(argsOnly = true) final ChainConveyorBlockEntity be,
                               @Local final ChainConveyorBlockEntity.ConnectionStats stats) {
        final qouteall.imm_ptl.core.compat.IPPortalLinks.Framed portal = IPCreateChainPortalStrands.portalOf(be, stats);
        original.call(ms, buffer, animation, portal == null ? length : IPCreateChainPortalStrands.ownLength(portal, stats, length),
                light1, light2, far);
    }

    @Inject(method = "renderChains", at = @At("TAIL"))
    private void ip_farStrands(final ChainConveyorBlockEntity be, final PoseStack ms, final MultiBufferSource buffer, final int light,
                               final int overlay, final CallbackInfo ci) {
        IPCreateChainPortalStrands.drawFarStrands(be, ms, buffer);
        // packages at the plane, cut there (here: with Flywheel on, renderSafe returns before its own packages)
        IPCreateChainPortalPackages.drawPackages(be, ms, buffer, overlay,
                (owner, poses, buffers, packedOverlay, pos, box, partialTicks) -> renderBox(owner, poses, buffers, packedOverlay, pos, box, partialTicks));
    }

    @Shadow
    private void renderBox(final ChainConveyorBlockEntity be, final PoseStack ms, final MultiBufferSource buffer, final int overlay,
                           final BlockPos pos, final ChainConveyorPackage box, final float partialTicks) {
    }

    /** A far wheel's package drawn on this side (IPCreateChainPortalPackages): its light where it is seen, not behind the far portal. */
    @WrapOperation(method = "renderBox", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBrightness(Lnet/minecraft/world/level/LightLayer;Lnet/minecraft/core/BlockPos;)I"))
    private int ip_lightWhereSeen(final Level level, final LightLayer layer, final BlockPos pos, final Operation<Integer> original) {
        final IPCreateChainPortalPackages.SeenAt seen = IPCreateChainPortalPackages.seenAt();
        return seen == null ? original.call(level, layer, pos) : original.call(seen.level(), layer, pos.offset(seen.shift()));
    }

    /** Packages at or past a portal's plane are drawn cut there (IPCreateChainPortalPackages), not whole. */
    @WrapOperation(method = "renderSafe(Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorBlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At(value = "INVOKE", target = "Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorRenderer;renderBox(Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorBlockEntity;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/core/BlockPos;Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorPackage;F)V"))
    private void ip_notPastThePlane(final ChainConveyorRenderer renderer, final ChainConveyorBlockEntity be, final PoseStack ms,
                                    final MultiBufferSource buffer, final int overlay, final BlockPos pos, final ChainConveyorPackage box,
                                    final float partialTicks, final Operation<Void> original) {
        if (!IPCreateChainPortalPackages.ours(be, box)) {
            original.call(renderer, be, ms, buffer, overlay, pos, box, partialTicks);
        }
    }
}
