/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import net.createmod.catnip.placement.PlacementOffset;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.compat.create_integration.IPCreatePortalShaftPlacement;

/**
 * Create's placement helpers (a shaft clicked onto a shaft, a pipe onto a pipe, ...) continue a line past a dimension
 * stack's floor or ceiling on its other side, where the line is seen, not in the space hidden behind the plane or
 * outside the world ({@link IPCreatePortalShaftPlacement#acrossStackPlane}). The server places it; the client, which
 * would guess it into another world, only swings.
 */
@Mixin(value = PlacementOffset.class, remap = false)
public abstract class MixinPlacementOffset_StackPlanes {
    @Shadow
    public abstract BlockPos getBlockPos();

    @Shadow
    public abstract PlacementOffset at(Vec3i pos);

    @Inject(method = "placeInWorld", at = @At("HEAD"), cancellable = true)
    private void ip$acrossStackPlane(
        Level world, BlockItem blockItem, Player player, InteractionHand hand, BlockHitResult ray,
        CallbackInfoReturnable<ItemInteractionResult> cir
    ) {
        IPCreatePortalShaftPlacement.Across across = IPCreatePortalShaftPlacement.acrossStackPlane(world, getBlockPos(), blockItem.getBlock());
        if (across == null) {
            return;
        }
        if (across.level() == null) {
            cir.setReturnValue(ItemInteractionResult.FAIL);
        } else if (world.isClientSide()) {
            cir.setReturnValue(ItemInteractionResult.SUCCESS);
        } else {
            cir.setReturnValue(at(across.pos()).placeInWorld(across.level(), blockItem, player, hand, ray));
        }
    }
}
