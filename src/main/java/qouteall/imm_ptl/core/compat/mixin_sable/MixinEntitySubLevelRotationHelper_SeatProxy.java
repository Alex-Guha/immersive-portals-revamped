/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_sable;

import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.mixinhelpers.camera.camera_rotation.EntitySubLevelRotationHelper;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.joml.Quaterniond;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.compat.sable_straddle.IPSeatProxies;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleSeats;
import qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleSeatsClient;

import java.util.function.Function;

/**
 * A rider of a seat proxy turns with the ship its seat is on, as a rider of the seat itself does: Sable asks this
 * helper for the orientation a rider inherits from the ship it rides (camera, look vector, body), and a proxy is on no
 * ship, so it answers the ship's orientation turned through the portal. Without it, the view of a rider on a tilted
 * ship snapped by the ship's tilt going onto the proxy and again coming off it.
 */
@Mixin(value = EntitySubLevelRotationHelper.class, remap = false)
public class MixinEntitySubLevelRotationHelper_SeatProxy {
    @Inject(method = "getSubLevelInheritedOrientation", at = @At("RETURN"), cancellable = true, require = 0)
    private static void ip_proxyOrientation(final Entity cameraEntity, final Function<SubLevel, Pose3dc> poseProvider,
                                            final EntitySubLevelRotationHelper.Type type, final CallbackInfoReturnable<Quaterniond> cir) {
        if (cir.getReturnValue() != null || cameraEntity == null) {
            return;
        }
        final Entity vehicle = cameraEntity.getVehicle();
        if (vehicle == null || !IPSeatProxies.isProxy(vehicle)) {
            return;
        }
        // as Sable: a local player's camera does not turn in its unlocked sub-level view
        if (type == EntitySubLevelRotationHelper.Type.CAMERA && cameraEntity instanceof final Player player && player.isLocalPlayer()
            && !EntitySubLevelRotationHelper.shouldCameraRotate()) {
            return;
        }
        final Quaterniond orientation = vehicle.level().isClientSide()
            ? IPStraddleSeatsClient.orientation(vehicle, poseProvider) : IPStraddleSeats.orientation(vehicle, poseProvider);
        if (orientation != null) {
            cir.setReturnValue(orientation);
        }
    }
}
