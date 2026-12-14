/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.simibubi.create.AllSoundEvents;
import com.simibubi.create.content.equipment.blueprint.BlueprintOverlayRenderer;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlock;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity;
import net.createmod.catnip.outliner.Outliner;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.block_manipulation.BlockManipulationClient;
import qouteall.imm_ptl.core.compat.IPPortalLinks;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.q_misc_util.api.McRemoteProcedureCallClient;

/**
 * Placing a chain conveyor's chain through a portal (`MixinChainConveyorConnectionHandler_Portals`): with a wheel
 * selected, the second wheel clicked or looked at through a portal is checked as Create checks one in the same level, on
 * the far wheel seen through the portal, and joined by the server ({@link IPCreateChainPortals.RemoteCallables}).
 */
public final class IPCreateChainPortalsClient {
    private static final String SERVER = "qouteall.imm_ptl.core.compat.create_integration.IPCreateChainPortals.RemoteCallables.";
    private static final int VALID = 9817409;
    private static final int INVALID = 15359019;
    private static int lastColor = VALID;

    private IPCreateChainPortalsClient() {
    }

    /** The portal the crosshair's block is seen through, when the player is in {@code dimension}; null otherwise. */
    @Nullable
    public static Portal portalTo(final Player player, final ResourceKey<Level> dimension) {
        final Portal portal = BlockManipulationClient.remotePortal;
        if (portal == null || player.level().dimension() != dimension || !(BlockManipulationClient.remoteHitResult instanceof BlockHitResult)) {
            return null;
        }
        return portal;
    }

    /** The far wheel clicked through {@code portal}, {@code first} selected: joined when it can be. */
    public static void click(final Player player, final BlockPos first, final Portal portal, final Level farLevel, final BlockPos far,
                             final ItemStack chain) {
        final Level near = player.level();
        String refused = player.isShiftKeyDown() ? "create.chain_conveyor.selection_cleared"
                : IPCreateChainPortals.check(near, first, portal, farLevel, far);
        if (refused == null && !player.isCreative()
                && !ChainConveyorBlockEntity.getChainsFromInventory(player, chain, cost(portal, first, far), true)) {
            refused = "create.chain_conveyor.not_enough_chains";
        }
        if (refused != null) {
            player.displayClientMessage(Component.translatable(refused).withStyle(ChatFormatting.RED), true);
            AllSoundEvents.DENY.play(near, player, first);
            return;
        }
        McRemoteProcedureCallClient.tellServerToInvoke(SERVER + "connect", near.dimension(), first, portal.getUUID(),
                farLevel.dimension(), far, chain);
        player.displayClientMessage(Component.empty(), true);
        final SoundType sound = Blocks.CHAIN.defaultBlockState().getSoundType();
        near.playSound(player, first, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1) / 2, sound.getPitch() * 0.8F);
    }

    /** The wheel under the crosshair through a portal (remote), or null. */
    @Nullable
    public static BlockPos remoteWheel() {
        final Level farLevel = BlockManipulationClient.getRemotePointedWorld();
        final HitResult hit = BlockManipulationClient.remoteHitResult;
        if (farLevel == null || !(hit instanceof final BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK
                || !(farLevel.getBlockState(blockHit.getBlockPos()).getBlock() instanceof ChainConveyorBlock)) {
            return null;
        }
        return blockHit.getBlockPos();
    }

    /** The wheel under the crosshair in the player's own level (not through a portal), or null. */
    @Nullable
    public static BlockPos nearWheel(final Player player) {
        final HitResult hit = Minecraft.getInstance().hitResult;
        if (BlockManipulationClient.remotePointedDim != null || !(hit instanceof final BlockHitResult blockHit)
                || hit.getType() != HitResult.Type.BLOCK || !(player.level().getBlockState(blockHit.getBlockPos()).getBlock() instanceof ChainConveyorBlock)) {
            return null;
        }
        return blockHit.getBlockPos();
    }

    /**
     * Wheel {@code first} in the player's level and wheel {@code far} past {@code portal}, one selected and the
     * crosshair on the other: whether the chain would be valid, shown as Create shows one in the same level, the line
     * drawn up to the portal.
     */
    public static void preview(final Player player, final BlockPos first, final Portal portal, final Level farLevel, final BlockPos far,
                               final ItemStack chain) {
        final String refused = IPCreateChainPortals.check(player.level(), first, portal, farLevel, far);
        boolean valid = refused == null;
        if (valid && !player.isCreative()) {
            final int cost = cost(portal, first, far);
            final boolean enough = ChainConveyorBlockEntity.getChainsFromInventory(player, chain, cost, true);
            BlueprintOverlayRenderer.displayChainRequirements(chain.getItem(), cost, enough);
            valid = enough;
        }
        player.displayClientMessage(valid ? Component.translatable("create.chain_conveyor.valid_connection").withStyle(ChatFormatting.GREEN)
                : Component.translatable(refused != null ? refused : "create.chain_conveyor.not_enough_chains").withStyle(ChatFormatting.RED), true);
        final int color = valid ? VALID : INVALID;
        lastColor = color;
        // the two strands up to the portal (past it, the far world is drawn there), in the first wheel's frame as Create draws
        final IPPortalLinks.Framed framed = IPPortalLinks.framed(portal);
        if (framed == null) {
            return;
        }
        final Vec3 from = Vec3.atCenterOf(first);
        final Vec3 to = Vec3.atCenterOf(IPPortalLinks.unfold(framed.map(), far));
        final Vec3 diff = to.subtract(from);
        if (diff.length() >= 1) {
            final Vec3 normal = diff.cross(new Vec3(0, 1, 0)).normalize().scale(0.875);
            for (int side = -1; side <= 1; side += 2) {
                final Vec3 start = from.add(diff.normalize().scale(0.5)).add(normal.scale(side));
                final Vec3 end = to.add(normal.scale(side));
                final double t = framed.crossing(start, end);
                Outliner.getInstance().showLine("chain_connect_line" + (side < 0 ? "_1" : ""), start, Double.isNaN(t) ? end : start.lerp(end, t))
                        .lineWidth(0.0625F).colored(color);
            }
        }
    }

    private static int cost(final Portal portal, final BlockPos first, final BlockPos far) {
        final IPPortalLinks.Framed framed = IPPortalLinks.framed(portal);
        return framed == null ? 0 : ChainConveyorBlockEntity.getChainCost(IPPortalLinks.unfold(framed.map(), far).subtract(first));
    }

    /** The colour of the last {@link #preview}, for the first wheel's outline. */
    public static int lastColor() {
        return lastColor;
    }

    public static boolean isChainItem(final ItemStack stack) {
        return stack.is(Items.CHAIN);
    }

    @Nullable
    public static Level levelOf(final ResourceKey<Level> dimension) {
        return qouteall.imm_ptl.core.ClientWorldLoader.getOptionalWorld(dimension);
    }

    public static Player player() {
        return Minecraft.getInstance().player;
    }
}
