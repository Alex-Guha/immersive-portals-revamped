/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.simibubi.create.content.redstone.link.IRedstoneLinkable;
import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.create_integration.IPCreateLinkPortals;

/**
 * Create's link network update through portals ({@link IPCreateLinkPortals}): the strongest transmitter through a portal
 * near the link updating counts for the listeners Create gives a value to (as one more transmitter in range of it), and
 * the listeners through the portal get what they see. With no portal near, nothing changes. Sable redirects the range
 * test in the same method (links on ships); this leaves that call alone.
 */
@Mixin(value = RedstoneLinkNetworkHandler.class, remap = false)
public abstract class MixinRedstoneLinkNetworkHandler_Portals {
    @Inject(method = "updateNetworkOf", at = @At("HEAD"))
    private void ip_remotePower(final LevelAccessor level, final IRedstoneLinkable actor, final CallbackInfo ci,
                                @Share("ipRemote") final LocalIntRef remote) {
        remote.set(level instanceof final ServerLevel server ? IPCreateLinkPortals.remotePower(server, actor) : 0);
    }

    @ModifyArg(method = "updateNetworkOf", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/redstone/link/LinkBehaviour;setReceivedStrength(I)V"))
    private int ip_withRemoteForActor(final int power, @Share("ipRemote") final LocalIntRef remote) {
        return Math.max(power, remote.get());
    }

    @ModifyArg(method = "updateNetworkOf", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/redstone/link/IRedstoneLinkable;setReceivedStrength(I)V"))
    private int ip_withRemoteForListeners(final int power, @Share("ipRemote") final LocalIntRef remote) {
        return Math.max(power, remote.get());
    }

    @Inject(method = "updateNetworkOf", at = @At("TAIL"))
    private void ip_pushThrough(final LevelAccessor level, final IRedstoneLinkable actor, final CallbackInfo ci) {
        if (level instanceof final ServerLevel server) {
            IPCreateLinkPortals.pushThrough(server, actor);
        }
    }
}
