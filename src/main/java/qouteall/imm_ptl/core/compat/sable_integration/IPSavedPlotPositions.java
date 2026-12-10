/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.Tag;

/**
 * Shifts every block position a ship's saved block entities hold into the ship's own plot, when a move gives the ship
 * another plot: any mod's (a multiblock's master, a linked block on the same ship, a rope anchor), not only the few
 * forms we know. Plot space lies far outside the world (from chunk 100,000), and plots do not overlap, so a value that
 * falls inside the ship's old plot is a position into it; an ordinary number lands there by chance with odds near
 * 1e-12.
 * <p>
 * Forms: an {@code int[3]}; a compound's three ints {@code X}/{@code Y}/{@code Z} or {@code x}/{@code y}/{@code z} (a
 * block entity's own position is one); a long that decodes ({@link BlockPos#of}) into the plot. Not doubles (world
 * positions), not keys with a prefix ({@code linkedX}). Everything nested is walked: item stacks, lists, compounds.
 * Positions into another ship's plot are left alone: that ship's shift is known only once it has loaded. When the ship
 * changes dimension, a dimension saved beside such a position ({@code GlobalPos}: {@code dimension} and {@code pos}; and
 * the keys of {@link #DIMENSION_KEYS}) that names the dimension it left is set to the one it arrives in.
 */
final class IPSavedPlotPositions {
    private final int minX;
    private final int maxX;
    private final int minZ;
    private final int maxZ;
    private final int dx;
    private final int dy;
    private final int dz;
    /** The dimension the ship left, as saved beside a position ({@code GlobalPos}); null when it stays in its dimension. */
    @Nullable
    private final String fromDimension;
    private final String toDimension;
    /** Keys a dimension is saved under beside a position. */
    private static final String[] DIMENSION_KEYS = {"dimension", "Dimension", "dim", "Dim", "level", "world"};

    /**
     * @param minX the ship's old plot's first block along x (and {@code minZ} along z); {@code size} blocks wide
     */
    IPSavedPlotPositions(final int minX, final int minZ, final int size, final BlockPos shift, @Nullable final String fromDimension,
                         final String toDimension) {
        this.fromDimension = fromDimension;
        this.toDimension = toDimension;
        this.minX = minX;
        this.maxX = minX + size - 1;
        this.minZ = minZ;
        this.maxZ = minZ + size - 1;
        this.dx = shift.getX();
        this.dy = shift.getY();
        this.dz = shift.getZ();
    }

    /** Shifts the positions in every block entity of the saved plot. @return how many were shifted */
    int shiftBlockEntities(final CompoundTag plotTag) {
        int shifted = 0;
        final CompoundTag chunks = plotTag.getCompound("chunks");
        for (final String chunkKey : chunks.getAllKeys()) {
            final ListTag blockEntities = chunks.getCompound(chunkKey).getList("block_entities", Tag.TAG_COMPOUND);
            for (int i = 0; i < blockEntities.size(); i++) {
                shifted += this.walk(blockEntities.getCompound(i));
            }
        }
        return shifted;
    }

    private boolean inPlot(final int x, final int z) {
        return x >= this.minX && x <= this.maxX && z >= this.minZ && z <= this.maxZ;
    }

    private int walk(final CompoundTag compound) {
        int shifted = 0;
        // positions held by this compound itself: a dimension beside one names where it is
        int here = this.shiftXyz(compound, "x", "y", "z") + this.shiftXyz(compound, "X", "Y", "Z");
        for (final String key : compound.getAllKeys()) {
            final Tag tag = compound.get(key);
            if (tag instanceof final CompoundTag child) {
                shifted += this.walk(child);
            } else if (tag instanceof final ListTag list) {
                shifted += this.walkList(list);
            } else if (tag instanceof final IntArrayTag array) {
                here += this.shiftArray(array);
            } else if (tag instanceof final LongTag value) {
                if (this.inPlot(BlockPos.getX(value.getAsLong()), BlockPos.getZ(value.getAsLong()))) {
                    compound.putLong(key, this.shiftLong(value.getAsLong()));
                    here++;
                }
            }
        }
        if (here > 0 && this.fromDimension != null) {
            for (final String key : DIMENSION_KEYS) {
                if (compound.contains(key, Tag.TAG_STRING) && compound.getString(key).equals(this.fromDimension)) {
                    compound.putString(key, this.toDimension);
                }
            }
        }
        return shifted + here;
    }

    private int walkList(final ListTag list) {
        int shifted = 0;
        for (int i = 0; i < list.size(); i++) {
            final Tag tag = list.get(i);
            if (tag instanceof final CompoundTag child) {
                shifted += this.walk(child);
            } else if (tag instanceof final ListTag inner) {
                shifted += this.walkList(inner);
            } else if (tag instanceof final IntArrayTag array) {
                shifted += this.shiftArray(array);
            } else if (tag instanceof final LongTag value) {
                final long moved = this.shiftLong(value.getAsLong());
                if (moved != value.getAsLong()) {
                    list.set(i, LongTag.valueOf(moved));
                    shifted++;
                }
            }
        }
        return shifted;
    }

    private int shiftXyz(final CompoundTag compound, final String kx, final String ky, final String kz) {
        if (!compound.contains(kx, Tag.TAG_INT) || !compound.contains(ky, Tag.TAG_INT) || !compound.contains(kz, Tag.TAG_INT)
                || !this.inPlot(compound.getInt(kx), compound.getInt(kz))) {
            return 0;
        }
        compound.putInt(kx, compound.getInt(kx) + this.dx);
        compound.putInt(ky, compound.getInt(ky) + this.dy);
        compound.putInt(kz, compound.getInt(kz) + this.dz);
        return 1;
    }

    private int shiftArray(final IntArrayTag array) {
        if (array.size() != 3 || !this.inPlot(array.get(0).getAsInt(), array.get(2).getAsInt())) {
            return 0;
        }
        final int[] values = array.getAsIntArray();
        values[0] += this.dx;
        values[1] += this.dy;
        values[2] += this.dz;
        return 1;
    }

    private long shiftLong(final long value) {
        final int x = BlockPos.getX(value);
        final int z = BlockPos.getZ(value);
        if (!this.inPlot(x, z)) {
            return value;
        }
        return BlockPos.asLong(x + this.dx, BlockPos.getY(value) + this.dy, z + this.dz);
    }
}
