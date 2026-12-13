/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.portal_pieces;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.portal_pieces.IPStackPlaneCapabilities;

/**
 * NeoForge's capability cache gives nothing for a cell that is not loaded, and a cell outside the build height never
 * is: a cell just behind a dimension stack's floor or ceiling counts as loaded while the part in front of it is, so the
 * lookup reaches {@link MixinBlockCapability_FlushOpenings} and mods that cache their neighbours connect through the
 * plane.
 */
@Mixin(value = BlockCapabilityCache.class, remap = false)
public abstract class MixinBlockCapabilityCache_StackPlanes {
    @Shadow
    @Final
    private Object context;

    @WrapOperation(
        method = "getCapability()Ljava/lang/Object;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;isLoaded(Lnet/minecraft/core/BlockPos;)Z")
    )
    private boolean ip_loadedBehindStackPlane(final ServerLevel level, final BlockPos pos, final Operation<Boolean> original) {
        return original.call(level, pos) || IPStackPlaneCapabilities.isBehindWithPart(level, pos, this.context);
    }
}
