/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.mehvahdjukaar.vista.VistaMod;
import net.mehvahdjukaar.vista.common.chunk_tracking.ServerCameraChunkManager;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.IPVistaCameras;

import java.util.Set;

/**
 * Vista's far cameras under IP ({@link IPVistaCameras}): which televisions a player watches is found through IP's
 * chunk tracking, in every dimension (vanilla's tracking view, which Vista asks, is always empty under IP), and the
 * viewfinders they show are sent to the player through IP's chunk loading.
 */
@Mixin(value = ServerCameraChunkManager.class, remap = false)
public class MixinVistaServerCameraChunkManager {
    @WrapMethod(method = "findViewFindersWatchedBy", require = 0)
    private static Set<GlobalPos> ip_findThroughImmPtlTracking(ServerPlayer player, Operation<Set<GlobalPos>> original) {
        return IPVistaCameras.findWatchedViewfinders(player);
    }

    @Inject(method = "refreshWatchedViewFinders", at = @At("RETURN"), require = 0)
    private static void ip_sendWatchedViewfinders(
        ServerPlayer player, int zoneRadius, boolean sendsChunks, boolean forceLoadsChunks, CallbackInfo ci
    ) {
        IPVistaCameras.updateLoaders(
            player, VistaMod.EXTRA_VIEW_AREAS.getOrCreate(player).getWatchedViewFinders(), sendsChunks ? zoneRadius : 0
        );
    }

    @Inject(method = "onPlayerLeave", at = @At("TAIL"), require = 0)
    private static void ip_dropLoaders(ServerPlayer player, CallbackInfo ci) {
        IPVistaCameras.removeLoaders(player);
    }
}
