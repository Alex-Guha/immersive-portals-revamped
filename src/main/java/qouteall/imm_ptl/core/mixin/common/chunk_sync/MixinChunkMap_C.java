/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0), with changes from
 * Immersive Aeronautics 1.1.4 by ItsSoBread (Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code and ItsSoBread's changes stay under the
 * Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.mixin.common.chunk_sync;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.server.level.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTracking;
import qouteall.imm_ptl.core.chunk_loading.PlayerChunkLoading;
import qouteall.imm_ptl.core.ducks.IEChunkMap;

import java.util.List;
import qouteall.imm_ptl.core.compat.sable_integration.IPSableCompatHelper;

@Mixin(value = ChunkMap.class, priority = 500)
public abstract class MixinChunkMap_C implements IEChunkMap {
    
    @Shadow
    @Final
    private ServerLevel level;
    
    @Shadow
    protected abstract ChunkHolder getVisibleChunkIfPresent(long long_1);
    
    @Shadow
    @Final
    private ThreadedLevelLightEngine lightEngine;
    
    @Shadow
    abstract int getPlayerViewDistance(ServerPlayer serverPlayer);
    
    @Override
    public int ip_getPlayerViewDistance(ServerPlayer player) {
        return getPlayerViewDistance(player);
    }
    
    @Override
    public ServerLevel ip_getWorld() {
        return level;
    }
    
    @Override
    public ThreadedLevelLightEngine ip_getLightingProvider() {
        return lightEngine;
    }
    
    @Override
    public ChunkHolder ip_getChunkHolder(long chunkPosLong) {
        return getVisibleChunkIfPresent(chunkPosLong);
    }
    
    /**
     * packets will be sent on {@link PlayerChunkLoading}
     */
    @Inject(
        method = "applyChunkTrackingView",
        at = @At("HEAD"),
        cancellable = true
    )
    private void onUpdateChunkTracking(
        ServerPlayer serverPlayer, ChunkTrackingView chunkTrackingView, CallbackInfo ci
    ) {
        ci.cancel();
    }
    
    /**
     * @author qouteall
     * @reason
     */
    @Overwrite
    private void onChunkReadyToSend(LevelChunk chunk) {
        ImmPtlChunkTracking.onChunkProvidedDeferred(chunk);
    }

    /**
     * Immersive Aeronautics: answers from IP's own chunk tracking. With {@link #onUpdateChunkTracking} cancelled, a
     * player's vanilla tracking view stays empty, so this answered false for every chunk. Vanilla's own callers are
     * replaced by IP's, but other mods ask it whether anyone sees a block before sending its state (Mekanism skips its
     * block entity updates otherwise: cables never connect on screen, side config and active machines never show).
     * Sable's plot chunks keep Sable's answer.
     */
    @ModifyReturnValue(method = "isChunkTracked", at = @At("RETURN"))
    private boolean ip_isChunkTracked(boolean original, ServerPlayer player, int x, int z) {
        if (original || IPSableCompatHelper.isPlotSpaceChunk(new ChunkPos(x, z))) {
            return original;
        }
        return ImmPtlChunkTracking.isPlayerWatchingChunk(player, level.dimension(), x, z);
    }

    /**
     * @author Nick1st
     * @reason otherwise, an empty list will always be returned here
     */
    @Overwrite
    public List<ServerPlayer> getPlayers(ChunkPos pos, boolean boundaryOnly) {
        // Immersive Aeronautics: merge IP's viewers with vanilla-tracked players (Sable uses this)
        return IPSableCompatHelper.getPlayersMerged((ChunkMap) (Object) this, level, pos, boundaryOnly);
    }
}
