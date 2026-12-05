/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.chunk_sync;

import net.minecraft.server.level.DistanceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The tickets at a chunk, for {@link MixinChunkHolder_SaveWatch}'s report. */
@Mixin(DistanceManager.class)
public interface IEDistanceManager_SaveWatch {
    @Invoker("getTicketDebugString")
    String ip_getTicketDebugString(long pos);
}
