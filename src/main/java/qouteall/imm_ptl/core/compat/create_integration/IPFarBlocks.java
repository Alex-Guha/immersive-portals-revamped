/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTracking;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipThroughPortalSync;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddle;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Blocks that ship machinery breaks past the plane of a portal its ship straddles. Machinery that looks for blocks to
 * break by world position in its own level (Offroad's borehead, Create's drills and saws) finds there the own level's
 * blocks behind the portal; the ship's far half touches the destination's blocks instead. A block whose centre is in a
 * session's clip region is the destination's block at the mapped position, by the same region the physics body is cut
 * by, so the machine acts exactly where the far half collides.
 */
public final class IPFarBlocks {
    private IPFarBlocks() {
    }

    /**
     * A block past the plane of a portal a ship straddles.
     *
     * @param level the portal's destination
     * @param pos   the block there (world position)
     * @param state its state, air when its chunk is not loaded
     * @param side  the far side it was found through
     */
    public record Far(ServerLevel level, BlockPos pos, BlockState state, IPStraddle.FarSide side) {
    }

    /**
     * @return the far sides of the portals the ship carrying {@code blockEntity} straddles (server), empty when it is on
     * no straddling ship
     */
    public static List<IPStraddle.FarSide> farSides(final BlockEntity blockEntity) {
        final Level level = blockEntity.getLevel();
        if (level == null || level.isClientSide()) {
            return List.of();
        }
        return farSides(Sable.HELPER.getContaining(blockEntity));
    }

    /**
     * @return the far sides of the portals {@code ship} straddles (server), empty when it is null or straddles none
     */
    public static List<IPStraddle.FarSide> farSides(@Nullable final SubLevel ship) {
        if (ship == null || ship.getLevel().isClientSide() || !IPStraddle.straddles(ship)) {
            return List.of();
        }
        return IPStraddle.farSidesOf(ship);
    }

    /**
     * @param pos a block of the ship's own level (world position)
     * @return where that block is when it is past the plane of one of {@code sides}, or null when it is in the own level
     */
    @Nullable
    public static Far far(final List<IPStraddle.FarSide> sides, final BlockPos pos) {
        final double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        for (final IPStraddle.FarSide side : sides) {
            if (!side.contains(x, y, z)) {
                continue;
            }
            final BlockPos mapped = BlockPos.containing(side.map().mapPoint(new Vec3(x, y, z)));
            final ServerLevel dest = side.dest();
            // never load a chunk for this: one not loaded has nothing to break yet
            final BlockState state = dest.isLoaded(mapped) ? dest.getBlockState(mapped) : Blocks.AIR.defaultBlockState();
            return new Far(dest, mapped, state, side);
        }
        return null;
    }

    /**
     * Sends a packet about {@code blocks} of {@code level} to the players who have their chunks: as is to players in
     * {@code level}, dimension-tagged to players who see them through a portal.
     */
    public static void sendToViewers(final ServerLevel level, final Collection<BlockPos> blocks, final Packet<?> packet) {
        final LongOpenHashSet chunks = new LongOpenHashSet();
        final Set<ServerPlayer> sent = new HashSet<>();
        for (final BlockPos block : blocks) {
            final int chunkX = block.getX() >> 4, chunkZ = block.getZ() >> 4;
            if (!chunks.add(ChunkPos.asLong(chunkX, chunkZ))) {
                continue;
            }
            final var records = ImmPtlChunkTracking.getWatchRecordForChunk(level.dimension(), chunkX, chunkZ);
            if (records == null) {
                continue;
            }
            for (final ImmPtlChunkTracking.PlayerWatchRecord record : records.values()) {
                if (record.isLoadedToPlayer && sent.add(record.player)) {
                    IPShipThroughPortalSync.sendToViewer(record.player, level.dimension(), packet);
                }
            }
        }
    }
}
