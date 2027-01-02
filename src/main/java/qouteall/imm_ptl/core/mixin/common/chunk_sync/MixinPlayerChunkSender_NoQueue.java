/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.chunk_sync;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Keeps vanilla's queue of chunks to send empty (see {@link MixinPlayerChunkSender}). Priority 2000: Mixin refuses an
 * injection at a call inside a method that another mod overwrites at the same or a higher priority, even with {@code
 * require = 0}, and the game crashes.
 */
@Mixin(value = PlayerChunkSender.class, priority = 2000)
public class MixinPlayerChunkSender_NoQueue {
    // Immersive Aeronautics: single calls are switched off instead of overwriting the methods, so other mods' injectors
    // into them find their targets. With nothing ever pending, vanilla's isPending answers false by itself, and
    // onChunkBatchReceivedByClient only sets fields that nothing reads (its caller goes to PlayerChunkLoading instead).
    @WrapOperation(
        method = "markChunkPendingToSend",
        at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/longs/LongSet;add(J)Z", remap = false)
    )
    private boolean ip_noPendingChunks(LongSet pendingChunks, long chunkPos, Operation<Boolean> original) {
        return false;
    }
    
    // the only other thing dropChunk does is telling a living player's client to forget the chunk
    @ModifyExpressionValue(
        method = "dropChunk",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;isAlive()Z")
    )
    private boolean ip_noForgetPacket(boolean original) {
        return false;
    }
}
