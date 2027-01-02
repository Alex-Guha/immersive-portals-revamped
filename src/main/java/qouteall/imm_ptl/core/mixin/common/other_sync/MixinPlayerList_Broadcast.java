/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 * The sending loop is from MixinPlayerList of Immersive Portals for NeoForge by iPortalTeam (Apache License 2.0).
 */
package qouteall.imm_ptl.core.mixin.common.other_sync;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTracking;
import qouteall.imm_ptl.core.network.PacketRedirection;

/**
 * Sends broadcasts to IP's viewers. Priority 2000: Mixin refuses an injection at a call inside a method that another
 * mod overwrites at the same or a higher priority, even with {@code require = 0}, and the game crashes (Sable
 * overwrites {@code broadcast}).
 */
@Mixin(value = PlayerList.class, priority = 2000)
public class MixinPlayerList_Broadcast {
    /**
     * mostly for sound events
     * Immersive Aeronautics: sends to IP's viewers where vanilla starts its loop over the players of the dimension, and
     * leaves that loop none (the size is asked once, being 0). An overwrite took away the body other mods' required
     * injectors target (Steam 'n' Rails without Sable). With Sable, its own overwrite is in place, which has no such
     * call: {@code MixinPlayerList_CrossDimensionBroadcast} adds the players in other dimensions there.
     */
    @ModifyExpressionValue(
        method = "broadcast", at = @At(value = "INVOKE", target = "Ljava/util/List;size()I"), require = 0
    )
    private int ip_broadcastToViewers(
        int original,
        @Nullable Player excludingPlayer,
        double x, double y, double z, double distance,
        ResourceKey<Level> dimension, Packet<?> packet
    ) {
        ChunkPos chunkPos = new ChunkPos(BlockPos.containing(new Vec3(x, y, z)));
        
        var recs =
            ImmPtlChunkTracking.getWatchRecordForChunk(dimension, chunkPos.x, chunkPos.z);
        
        if (recs == null) {
            return 0;
        }
        
        for (ImmPtlChunkTracking.PlayerWatchRecord rec : recs.values()) {
            if (rec.isLoadedToPlayer && rec.player != excludingPlayer) {
                if (ImmPtlChunkTracking.isPlayerWatchingChunkWithinRadius(
                    rec.player, dimension, chunkPos.x, chunkPos.z, (int) distance + 16
                )) {
                    rec.player.connection.send(
                        PacketRedirection.createRedirectedMessage(
                            rec.player.getServer(),
                            dimension, (Packet<ClientGamePacketListener>) packet
                        )
                    );
                }
            }
        }
        return 0;
    }
}
