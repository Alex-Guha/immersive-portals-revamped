/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.simulated_team.simulated.content.blocks.redstone.AbstractLinkedReceiverBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Tuple;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.create_integration.IPCreateLinkPortals;

/**
 * Simulated's directional and modulating receivers through portals ({@link IPCreateLinkPortals}): they work out their
 * signal every tick from each transmitter's offset, in their own level only. A transmitter through a portal counts as
 * one in the direction the path enters the portal, at the path's length, so a directional receiver points at the
 * portal the signal comes through and a modulating one weakens with the whole path.
 */
@Mixin(value = AbstractLinkedReceiverBlockEntity.class, remap = false)
public abstract class MixinAbstractLinkedReceiverBlockEntity_Portals {
    @Shadow
    protected LinkBehaviour link;

    @Shadow
    public abstract Tuple<Integer, Double> getSignalFromLink(Vec3 relativePosition, int transmittedStrength);

    @WrapOperation(method = "updateSignal", at = @At(value = "INVOKE",
            target = "Ldev/simulated_team/simulated/content/blocks/redstone/AbstractLinkedReceiverBlockEntity;setSignal(ID)V"))
    private void ip_throughPortals(final AbstractLinkedReceiverBlockEntity self, final int power, final double rawValue,
                                   final Operation<Void> original) {
        int best = power;
        double bestRaw = rawValue;
        final BlockEntity blockEntity = (BlockEntity) (Object) this;
        if (blockEntity.getLevel() instanceof final ServerLevel level && this.link != null) {
            final SubLevel ship = Sable.HELPER.getContaining(blockEntity);
            for (final IPCreateLinkPortals.Across across : IPCreateLinkPortals.across(level, this.link)) {
                final int strength = across.link().getTransmittedStrength();
                if (strength <= 0) {
                    continue;
                }
                final Vec3 towards = across.towards().lengthSqr() > 1.0e-12 ? across.towards().normalize() : new Vec3(0, 1, 0);
                final Vector3d relative = new Vector3d(towards.x, towards.y, towards.z).mul(across.path());
                if (ship != null) {
                    ship.logicalPose().transformNormalInverse(relative);
                }
                final Tuple<Integer, Double> signal = getSignalFromLink(new Vec3(relative.x, relative.y, relative.z), strength);
                if (signal.getA() > best) {
                    best = signal.getA();
                    bestRaw = signal.getB();
                }
            }
        }
        original.call(self, best, bestRaw);
    }
}
