/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.mixin.common.chunk_sync;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTracking;

/**
 * Disable the functionality of this class.
 * Because its implementation is based on single-dimension loaded and near-loading-only assumption.
 * Immersive Aeronautics: its queue is switched off in {@link MixinPlayerChunkSender_NoQueue}.
 */
@SuppressWarnings({"JavadocReference", "UnstableApiUsage"})
@Mixin(value = PlayerChunkSender.class)
public class MixinPlayerChunkSender {
    /**
     * Fabric API mixins this method
     * {@link net.fabricmc.fabric.mixin.attachment.ChunkDataSenderMixin}
     */
    @Inject(
        method = "sendNextChunks",
        at = @At("HEAD"),
        cancellable = true
    )
    public void sendNextChunks(ServerPlayer serverPlayer, CallbackInfo ci) {
        ImmPtlChunkTracking.getPlayerInfo(serverPlayer).doChunkSending(serverPlayer);
        ci.cancel();
    }
}
