/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddle;

import java.util.List;

/**
 * Create's drills and saws on a ship straddling a portal break the destination's blocks past the plane
 * ({@link IPFarBlocks}). On a ship, Sable picks the block such a block entity breaks
 * ({@code SubLevelBlockBreakingUtility.findBreakingPos}: the blocks in a box just ahead of its head, by world position in
 * its own level) and Create then reads, cracks and breaks it in the block entity's own level. Past the plane both look
 * at the own level's blocks behind the portal: air below a dimension stack's floor, so the drill stood idle on the
 * destination's terrain, or the ground under a portal in a floor, which it ground away instead.
 * <p>
 * {@code MixinSubLevelBlockBreakingUtility_Portals} lets the search see the destination's blocks past the plane (it
 * keeps own-level positions, so Sable's distances still hold), and {@code MixinBlockBreakingKineticBlockEntity_Portals}
 * then reads, cracks and breaks the chosen block in the destination at the mapped position.
 */
public final class IPDrillPortals {
    /** The far sides of the ship whose breaking search runs now (server thread), empty outside one. */
    private static List<IPStraddle.FarSide> searchSides = List.of();
    /** While a breaker breaks a destination block (server thread): its head's centre there, else null. */
    @Nullable
    private static Vec3 breakingFrom;

    private IPDrillPortals() {
    }

    /**
     * A breaking search for a block entity on {@code ship} begins (server thread only).
     *
     * @return the sides of the search it interrupts, for {@link #endSearch}
     */
    public static List<IPStraddle.FarSide> beginSearch(@Nullable final SubLevel ship) {
        final List<IPStraddle.FarSide> previous = searchSides;
        searchSides = IPFarBlocks.farSides(ship);
        return previous;
    }

    public static void endSearch(final List<IPStraddle.FarSide> previous) {
        searchSides = previous;
    }

    /**
     * @param pos a block of the searching ship's own level (world position)
     * @return the state the search should see there: the destination's block past a plane, else null for the own
     * level's
     */
    @Nullable
    public static BlockState searchState(final BlockPos pos) {
        final List<IPStraddle.FarSide> sides = searchSides;
        if (sides.isEmpty()) {
            return null;
        }
        final IPFarBlocks.Far far = IPFarBlocks.far(sides, pos);
        return far == null ? null : far.state();
    }

    /**
     * A breaker at {@code breakerPos} (a position of its ship's plot in {@code ownLevel}) begins breaking {@code far}.
     *
     * @return the breaking it interrupts, for {@link #endBreak}
     */
    @Nullable
    public static Vec3 beginBreak(final Level ownLevel, final BlockPos breakerPos, final IPFarBlocks.Far far) {
        final Vec3 previous = breakingFrom;
        breakingFrom = far.side().map().mapPoint(Sable.HELPER.projectOutOfSubLevel(ownLevel, Vec3.atCenterOf(breakerPos)));
        return previous;
    }

    public static void endBreak(@Nullable final Vec3 previous) {
        breakingFrom = previous;
    }

    /** @return whether a breaker is breaking a destination block now (its level and breaking position are swapped) */
    public static boolean isBreakingFar() {
        return breakingFrom != null;
    }

    /**
     * @param dropAt  where an item a saw cuts off a tree drops, in the destination
     * @param cutAt   the block the saw cut there
     * @param planned the item's motion as the saw and Sable compute it, from the plot position of the saw in a level
     *                it is not in
     * @return the item's motion away from the saw through the portal, as Create gives it beside the saw (the
     * distance to the cut block over 20, per block of the saw's offset to it), or {@code planned} outside such a break
     */
    public static Vec3 treeDropMotion(final Vec3 dropAt, final BlockPos cutAt, final Vec3 planned) {
        final Vec3 from = breakingFrom;
        if (from == null) {
            return planned;
        }
        final Vec3 cut = Vec3.atCenterOf(cutAt);
        return cut.subtract(from).scale(dropAt.distanceTo(cut) / 20.0);
    }

    /**
     * Sends a breaker's crack progress on a destination block to the players who see it, there or through a portal
     * ({@code ServerLevel.destroyBlockProgress} reaches only players in that level).
     */
    public static void sendProgress(final IPFarBlocks.Far far, final int breakerId, final int progress) {
        IPFarBlocks.sendToViewers(far.level(), List.of(far.pos()),
                new ClientboundBlockDestructionPacket(breakerId, far.pos(), progress));
    }
}
