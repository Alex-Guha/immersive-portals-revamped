/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.chunk_sync;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelHeightAccessor;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.ducks.IEServerChunkCache;

import java.util.concurrent.CompletableFuture;

/**
 * Names a chunk that keeps a world from closing. Vanilla's shutdown unloads every chunk before saving, and a chunk that is
 * not ready for saving (a generation still holding it, or a save dependency not done) is checked again at once, on the
 * server thread, for ever: the game hangs at "Saving worlds". While the server is stopping, a chunk still not ready
 * after 10 000 checks in a row is logged once, with what says who left it there; again after 1 000 000.
 */
@Mixin(ChunkHolder.class)
public abstract class MixinChunkHolder_SaveWatch {
    @Unique
    private static final Logger IP_LOGGER = LogUtils.getLogger();

    @Shadow
    private CompletableFuture<?> saveSync;
    @Shadow
    @Final
    private LevelHeightAccessor levelHeightAccessor;
    @Unique
    private int ip_notReadyChecks;
    @Unique
    private int ip_reported;

    @Inject(method = "isReadyForSaving", at = @At("RETURN"))
    private void ip_watchNotReady(final CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            ip_notReadyChecks = 0;
            ip_reported = 0;
            return;
        }
        final int checks = ++ip_notReadyChecks;
        final int threshold = ip_reported == 0 ? 10_000 : ip_reported == 1 ? 1_000_000 : Integer.MAX_VALUE;
        if (checks < threshold || !(levelHeightAccessor instanceof final ServerLevel level) || level.getServer().isRunning()) {
            return;
        }
        ip_reported++;
        final ChunkHolder holder = (ChunkHolder) (Object) this;
        final String tickets = ((IEDistanceManager_SaveWatch) ((IEServerChunkCache) level.getChunkSource()).ip_getDistanceManager())
            .ip_getTicketDebugString(holder.getPos().toLong());
        IP_LOGGER.warn("[IPChunkSave] the world cannot close: chunk {} in {} not ready to save after {} checks: "
                + "generation count {}, save future {}, ticket level {}, status {} (persisted {}), tickets {}",
            holder.getPos(), level.dimension().location(), checks, holder.getGenerationRefCount(), saveSync,
            holder.getTicketLevel(), holder.getLatestStatus(), holder.getPersistedStatus(), tickets);
    }
}
