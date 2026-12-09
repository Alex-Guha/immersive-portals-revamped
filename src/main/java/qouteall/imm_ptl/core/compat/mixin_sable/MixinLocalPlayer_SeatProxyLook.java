/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_sable;

import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.compat.sable_straddle.IPSeatProxies;
import qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleSeatsClient;

/**
 * A seat proxy's rider counts their look in the frame of the ship the proxy stands for, as Sable has a rider of a seat on
 * a ship count theirs in the ship's ({@code LocalPlayerMixin}): turned into it getting on a proxy, and back into the
 * world's getting off ({@link MixinEntitySubLevelRotationHelper_SeatProxy} turns the view with the ship meanwhile).
 */
@Mixin(LocalPlayer.class)
public abstract class MixinLocalPlayer_SeatProxyLook {
    @Inject(method = "startRiding(Lnet/minecraft/world/entity/Entity;Z)Z", at = @At("RETURN"), require = 0)
    private void ip_intoProxyFrame(final Entity entity, final boolean force, final CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValue()) {
            this.ip_turn(true);
            IPStraddleSeatsClient.restoreLook();
        }
    }

    @Inject(method = "removeVehicle", at = @At("HEAD"), require = 0)
    private void ip_outOfProxyFrame(final CallbackInfo ci) {
        // off a proxy that follows the arrived ship, onto that ship's seat: the proxy's frame is the seat's, so the look
        // is kept as it is (IPStraddleSeatsClient.restoreLook) rather than turned out and in again
        if (!IPStraddleSeatsClient.keepLookFromArrivedProxy((LocalPlayer) (Object) this)) {
            this.ip_turn(false);
        }
    }

    private void ip_turn(final boolean into) {
        final LocalPlayer self = (LocalPlayer) (Object) this;
        final Entity vehicle = self.getVehicle();
        if (vehicle == null || !IPSeatProxies.isProxy(vehicle) || IPStraddleSeatsClient.isLookKept()) {
            return;
        }
        final Quaterniond orientation = IPStraddleSeatsClient.orientation(vehicle, SubLevel::logicalPose);
        if (orientation == null) {
            return;
        }
        final Vec3 look = Vec3.directionFromRotation(self.getXRot(), self.getYRot());
        final Vector3d v = new Vector3d(look.x, look.y, look.z);
        if (into) {
            orientation.transformInverse(v);
        } else {
            orientation.transform(v);
        }
        final float yaw = (float) Math.toDegrees(Math.atan2(-v.x, v.z));
        final float pitch = (float) Math.toDegrees(Math.atan2(-v.y, Math.sqrt(v.x * v.x + v.z * v.z)));
        self.setYRot(yaw);
        self.yRotO = yaw;
        self.setXRot(pitch);
        self.xRotO = pitch;
        self.setYHeadRot(yaw);
        self.yHeadRotO = yaw;
    }
}
