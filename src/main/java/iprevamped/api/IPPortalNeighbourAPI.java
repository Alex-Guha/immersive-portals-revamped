/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.portal_pieces.IPPortalAcross;
import qouteall.imm_ptl.core.portal.Mirror;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * Neighbours through portals, for parts that join the part next to them by looking it up (pipes that link pipe to pipe
 * by block type, chains, wires, redstone): one call where the part looks up its neighbour. Parts that reach their
 * neighbour through a NeoForge block capability need nothing: those already reach through portals.
 * <p>
 * A face meets a portal when the next cell holds a nether portal block, or a portal laid flush on that face (a portal
 * gun's or the portal wand's on a wall or floor), or a dimension stack's floor or ceiling, block for block (same size,
 * on the block grid). Server only.
 */
public final class IPPortalNeighbourAPI {
    private IPPortalNeighbourAPI() {
    }

    /**
     * The other end of a face through a portal. A record mods read and never construct.
     *
     * @param level  the level the far block is in
     * @param pos    the far block
     * @param side   the far block's face towards the part: the one to ask about (its connections, its capabilities)
     * @param portal the portal between them
     * @param map    the portal's map (positions and directions from the part's side to the far one)
     * @param moving whether a ship carries either side or the part, so the answer can change every tick: ask again each
     *               tick rather than keeping it
     */
    public record Across(Level level, BlockPos pos, Direction side, Portal portal, PortalMap map, boolean moving) {
    }

    /**
     * The block a part at {@code pos} meets on {@code side} through a portal, or null when that face meets none (or the
     * far block is itself a portal block: never through two portals). Asking watches the face from then on: when its
     * answer changes (a portal lit, broken, moved or resized, its far chunk loaded, a ship carrying either end moving),
     * the blocks at both ends get a neighbour update on that face, as when a block next to them changes, so a part that
     * rebuilds on neighbour updates needs no polling. A repeated ask is a map read.
     */
    @Nullable
    public static Across across(final ServerLevel level, final BlockPos pos, final Direction side) {
        final IPPortalAcross.Across across = IPPortalAcross.across(level, pos, side);
        if (across == null || across.through() instanceof Mirror) {
            return null;
        }
        return new Across(across.level(), across.pos(), across.side(), across.through(), PortalMap.of(across.through()),
                across.shipInvolved());
    }
}
