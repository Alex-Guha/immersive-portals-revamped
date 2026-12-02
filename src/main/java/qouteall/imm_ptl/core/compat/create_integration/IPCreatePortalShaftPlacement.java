/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import qouteall.imm_ptl.core.compat.portal_pieces.IPPortalPieceTargets;
import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock;
import com.simibubi.create.content.kinetics.simpleRelays.AbstractSimpleShaftBlock;
import com.simibubi.create.content.kinetics.simpleRelays.ShaftBlock;
import java.util.function.Predicate;
import net.createmod.catnip.placement.IPlacementHelper;
import net.createmod.catnip.placement.PlacementHelpers;
import net.createmod.catnip.placement.PlacementOffset;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalPlaceholderBlock;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;

/**
 * Create's shaft placement helper for a half shaft coming out of a portal ({@link IPPortalPieceTargets}): with a
 * shaft in hand, clicking any face of the piece places the shaft where it continues, and Create's ghost shows it there
 * first, as on a shaft ({@code ShaftBlock.PlacementHelper}). Create's own helper never sees the piece: the block hit is
 * the portal block.
 * <p>
 * The spot is worked out from the portal block alone, so the server, which has no pieces, agrees with the client: the
 * piece lies in the half of the portal block on the side of the hit, and its spot is the block next to that half
 * when a shaft across the portal faces it ({@link IPCreatePortalShafts#preferredAxis}'s test).
 */
public final class IPCreatePortalShaftPlacement implements IPlacementHelper {
    private static int id = -1;
    /** How far past a stack's plane a line of blocks is followed to its end (Create's default placement assist range). */
    private static final int ACROSS_RANGE = 12;

    private IPCreatePortalShaftPlacement() {
    }

    /** Once, on the main thread after mods are constructed. */
    public static void register() {
        if (id < 0) {
            id = PlacementHelpers.register(new IPCreatePortalShaftPlacement());
        }
    }

    /** {@code PortalPlaceholderBlock.useItemOn}: places the shaft as Create's {@code ShaftBlock.useItemOn} does; null passes. */
    public static @Nullable ItemInteractionResult useItemOn(
        final ItemStack stack, final BlockState state, final Level level, final BlockPos pos, final Player player,
        final InteractionHand hand, final BlockHitResult hit
    ) {
        if (id < 0 || player.isShiftKeyDown() || !player.mayBuild()) {
            return null;
        }
        final IPlacementHelper helper = PlacementHelpers.get(id);
        if (!helper.matchesItem(stack)) {
            return null;
        }
        final PlacementOffset offset = helper.getOffset(player, level, state, pos, hit);
        if (!offset.isSuccessful()) {
            return null;
        }
        final ItemInteractionResult result = offset.placeInWorld(level, (BlockItem) stack.getItem(), player, hand, hit);
        return result == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION ? null : result;
    }

    /** Where a placement helper's spot lies when a dimension stack's plane is in the way; {@code level} null: nowhere. */
    public record Across(@Nullable Level level, BlockPos pos) {
    }

    /**
     * Create's placement helpers ({@code PlacementOffset.placeInWorld}) continue a line of blocks in the clicked block's
     * own world. Past a dimension stack's floor or ceiling that is the space hidden behind it, or outside the world:
     * the line goes on where it is seen, on the other side, at the first free spot past the blocks of {@code placing}
     * already continuing it there (within {@link #ACROSS_RANGE}); a spot deeper behind the plane is nowhere. Null when
     * no plane is in the way.
     */
    public static @Nullable Across acrossStackPlane(final Level level, final BlockPos pos, final Block placing) {
        final Vec3 centre = Vec3.atCenterOf(pos);
        for (final Portal portal : GlobalPortalStorage.getGlobalPortals(level)) {
            if (!(portal instanceof VerticalConnectingPortal) || !portal.isTeleportable()) {
                continue;
            }
            final double distance = portal.getDistanceToPlane(centre);
            if (distance >= 0) {
                continue;
            }
            if (distance < -1) {
                return new Across(null, pos);
            }
            final Level far = portal.getDestWorld();
            final Vec3 into = portal.transformLocalVecNonScale(portal.getNormal().scale(-1));
            final Direction along = Direction.getNearest(into.x, into.y, into.z);
            BlockPos spot = BlockPos.containing(portal.transformPoint(centre));
            for (int i = 0; i < ACROSS_RANGE && far != null && !far.isOutsideBuildHeight(spot); i++, spot = spot.relative(along)) {
                final BlockState there = far.getBlockState(spot);
                if (there.canBeReplaced()) {
                    return new Across(far, spot);
                }
                if (there.getBlock() != placing) {
                    break;
                }
            }
            return new Across(null, pos);
        }
        return null;
    }

    @Override
    public Predicate<ItemStack> getItemPredicate() {
        return stack -> stack.getItem() instanceof final BlockItem item && item.getBlock() instanceof AbstractSimpleShaftBlock;
    }

    @Override
    public Predicate<BlockState> getStatePredicate() {
        return state -> state.getBlock() == PortalPlaceholderBlock.instance;
    }

    @Override
    public PlacementOffset getOffset(final Player player, final Level world, final BlockState state, final BlockPos pos, final BlockHitResult ray) {
        final Direction.Axis axis = state.getValue(PortalPlaceholderBlock.AXIS);
        final Vec3 local = ray.getLocation().subtract(Vec3.atCenterOf(pos));
        final double along = axis.choose(local.x, local.y, local.z);
        if (Math.abs(along) < 1.0e-4) {
            return PlacementOffset.fail(); // on the plane: no side
        }
        final Direction out = Direction.get(along > 0 ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE, axis);
        final BlockPos spot = pos.relative(out);
        if (!world.getBlockState(spot).canBeReplaced() || !IPCreatePortalShafts.shaftAcross(world, spot, out.getOpposite())) {
            return PlacementOffset.fail();
        }
        return PlacementOffset.success(spot, s -> {
            final BlockState placed = s.setValue(RotatedPillarKineticBlock.AXIS, axis);
            return world.isClientSide() ? placed : ShaftBlock.pickCorrectShaftType(placed, world, spot);
        });
    }
}
