/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorRidingHandler;
import com.simibubi.create.content.kinetics.chainConveyor.ServerboundChainConveyorRidingPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.create_integration.IPCreateChainRiding;

/**
 * Riding a chain through a portal (IPCreateChainRiding). The pull towards the chain is left to Create (and to Sable,
 * whose redirect of that subtraction sees the point already where the player sees it).
 */
@Mixin(value = ChainConveyorRidingHandler.class, remap = false)
public abstract class MixinChainConveyorRidingHandler_Portals {
    @Inject(method = "embark", at = @At("HEAD"))
    private static void ip_embark(final BlockPos lift, final float position, final BlockPos connection, final CallbackInfo ci) {
        IPCreateChainRiding.onEmbark();
    }

    /** Ridden off the far wheel's strand on this side of a portal: the ride starts on that strand, in its world. */
    @Inject(method = "embark", at = @At("TAIL"))
    private static void ip_embarkFarStrand(final BlockPos lift, final float position, final BlockPos connection, final CallbackInfo ci) {
        IPCreateChainRiding.onEmbarked(lift, connection);
    }

    @WrapOperation(method = {"clientTick", "updateTargetPosition"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"))
    private static BlockEntity ip_riddenWorld(final ClientLevel level, final BlockPos pos, final Operation<BlockEntity> original) {
        if (IPCreateChainRiding.redirects(pos)) {
            return IPCreateChainRiding.lookup(pos);
        }
        return original.call(level, pos);
    }

    @Inject(method = "updateTargetPosition", at = @At("HEAD"))
    private static void ip_beforeUpdate(final Minecraft mc, final ChainConveyorBlockEntity clbe, final CallbackInfo ci) {
        IPCreateChainRiding.beforeUpdate();
    }

    @Inject(method = "updateTargetPosition", at = @At("TAIL"))
    private static void ip_afterUpdate(final Minecraft mc, final ChainConveyorBlockEntity clbe, final CallbackInfo ci) {
        IPCreateChainRiding.afterUpdate();
    }

    @ModifyVariable(method = "clientTick", at = @At("STORE"), name = "targetPosition")
    private static Vec3 ip_whereThePlayerSeesIt(final Vec3 target) {
        return IPCreateChainRiding.toPlayer(target);
    }

    @WrapOperation(method = {"clientTick", "stopRiding"}, at = @At(value = "NEW",
            target = "(Lnet/minecraft/core/BlockPos;Z)Lcom/simibubi/create/content/kinetics/chainConveyor/ServerboundChainConveyorRidingPacket;"))
    private static ServerboundChainConveyorRidingPacket ip_packetWheel(final BlockPos pos, final boolean stop,
                                                                      final Operation<ServerboundChainConveyorRidingPacket> original) {
        return original.call(IPCreateChainRiding.packetWheel(pos), stop);
    }
}
