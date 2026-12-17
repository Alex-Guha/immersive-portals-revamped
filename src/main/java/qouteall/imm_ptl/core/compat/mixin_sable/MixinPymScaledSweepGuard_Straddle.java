/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_sable;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddle;

import java.util.UUID;

/**
 * Pym (the library of Create: Pocket Sized) guards a scaled ship against tunnelling: after each physics substep it
 * samples the path from the ship's last position to its new one and, at the first sample overlapping a block of the
 * ship's own level, puts the ship back before it and stops it ({@code ScaledSweepGuard.afterStep}). A ship straddling
 * a portal goes through the blocks behind the plane on purpose (the session's clip regions remove those contacts), so
 * a fast scaled ship falling into a floor portal was stopped dead on the floor under it. While a ship straddles, the
 * guard is skipped and its last position forgotten, so it starts again from where the ship is when the session ends.
 */
@Mixin(targets = "com.misterblusky9.pym.internal.physics.ScaledSweepGuard", remap = false)
public class MixinPymScaledSweepGuard_Straddle {
    @Shadow
    public static void forget(final UUID ship) {
        throw new AssertionError();
    }

    @Inject(method = "afterStep", at = @At("HEAD"), cancellable = true, require = 0)
    private static void ip_skipWhileStraddling(final dev.ryanhcode.sable.api.physics.PhysicsPipeline pipeline,
                                               final ServerSubLevel ship, final CallbackInfo ci) {
        if (ship != null && ship.getUniqueId() != null && IPStraddle.straddles(ship)) {
            forget(ship.getUniqueId());
            ci.cancel();
        }
    }
}
