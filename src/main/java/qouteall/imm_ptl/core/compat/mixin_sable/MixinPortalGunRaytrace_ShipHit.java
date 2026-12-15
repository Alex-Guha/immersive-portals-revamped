/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_sable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.sable_integration.IPSableCompatHelper;

/**
 * Immersive Portal Gun's ray ({@code PortalGunMod.portalAwareRayTrace}) takes the nearer of the block it hits and the
 * first portal on its line, by distance from the eye. Sable answers a ray that hits a ship with the hit in the ship's
 * plot, millions of blocks away, so any portal on the line within the gun's 100 blocks counted as nearer than the hull
 * and the shot went on through it (aiming low at a ship near the ground, through the gun's other portal on the ground
 * behind it). The hit's location is given back in the world, where the ship is; its block and face stay in the plot,
 * which is what the gun places its portal by.
 */
@Mixin(targets = "tk.meowmc.portalgun.PortalGunMod", remap = false)
public class MixinPortalGunRaytrace_ShipHit {
    @WrapOperation(
        method = "portalAwareRayTrace(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;DLnet/minecraft/world/entity/Entity;Ljava/util/List;)Ltk/meowmc/portalgun/PortalGunMod$PortalAwareRaytraceResult;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"),
        require = 0
    )
    private static BlockHitResult ip$shipHitInWorld(final Level level, final ClipContext context, final Operation<BlockHitResult> original) {
        final BlockHitResult hit = original.call(level, context);
        if (hit.getType() != HitResult.Type.BLOCK
                || !IPSableCompatHelper.isPlotSpacePosition(hit.getLocation().x, hit.getLocation().z)) {
            return hit;
        }
        final SubLevel ship = Sable.HELPER.getContaining(level, hit.getLocation());
        if (ship == null) {
            return hit;
        }
        return new BlockHitResult(ship.logicalPose().transformPosition(hit.getLocation()), hit.getDirection(),
                hit.getBlockPos(), hit.isInside());
    }
}
