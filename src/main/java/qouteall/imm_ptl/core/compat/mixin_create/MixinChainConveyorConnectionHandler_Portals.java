/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorConnectionHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.jetbrains.annotations.Nullable;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.create_integration.IPCreateChainPortalsClient;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * Create's chain placing, with the second wheel through a portal (IPCreateChainPortalsClient): Create would start a new
 * selection there (another level) or join the wheel's own position in this level, never through the portal.
 */
@Mixin(value = ChainConveyorConnectionHandler.class, remap = false)
public abstract class MixinChainConveyorConnectionHandler_Portals {
    @Shadow
    private static BlockPos firstPos;
    @Shadow
    private static ResourceKey<Level> firstDim;

    @Shadow
    private static void highlightConveyor(final BlockPos pos, final int color, final String key) {
        throw new AssertionError();
    }

    /** The portal the selected wheel was clicked through, when it was; null for one in the player's own level. */
    @Unique
    @Nullable
    private static Portal ip_firstThrough;

    @Inject(method = "onItemUsedOnBlock", at = @At("HEAD"), cancellable = true)
    private static void ip_throughPortal(final PlayerInteractEvent.RightClickBlock event, final CallbackInfo ci) {
        final Level level = event.getLevel();
        final Player player = event.getEntity();
        final ItemStack stack = event.getItemStack();
        if (!level.isClientSide() || player instanceof FakePlayer || !player.mayBuild()
                || !IPCreateChainPortalsClient.isChainItem(stack) || !AllBlocks.CHAIN_CONVEYOR.has(level.getBlockState(event.getPos()))) {
            return;
        }
        final Portal remote = IPCreateChainPortalsClient.portalTo(player, player.level().dimension());
        final Portal through = remote != null && remote.getDestDim() == level.dimension() ? remote : null;
        if (firstPos == null || (ip_firstThrough != null && through != null)) {
            // a first wheel (or another one) through a portal: Create would select it, then drop it on its next tick,
            // the wheel being in another level than the player
            ip_firstThrough = through;
            if (through == null) {
                return;
            }
            firstPos = event.getPos();
            firstDim = level.dimension();
            player.swing(event.getHand());
        } else if (ip_firstThrough != null) {
            // the first wheel through a portal, this one in the player's level
            if (through != null || level != player.level() || ip_firstThrough.isRemoved()) {
                return;
            }
            final Portal portal = ip_firstThrough;
            final Level farLevel = IPCreateChainPortalsClient.levelOf(firstDim);
            final BlockPos far = firstPos;
            ip_clear();
            if (farLevel != null) {
                IPCreateChainPortalsClient.click(player, event.getPos(), portal, farLevel, far, stack);
            }
        } else {
            // the first wheel here, this one through a portal
            if (through == null || player.level().dimension() != firstDim) {
                return;
            }
            final BlockPos first = firstPos;
            ip_clear();
            IPCreateChainPortalsClient.click(player, first, through, level, event.getPos(), stack);
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.CONSUME);
        ci.cancel();
    }

    @Unique
    private static void ip_clear() {
        firstPos = null;
        firstDim = null;
        ip_firstThrough = null;
    }

    @Inject(method = "clientTick", at = @At("HEAD"), cancellable = true)
    private static void ip_previewThroughPortal(final CallbackInfo ci) {
        if (firstPos == null) {
            ip_firstThrough = null;
            return;
        }
        final Player player = IPCreateChainPortalsClient.player();
        ItemStack stack = player.getMainHandItem();
        if (!IPCreateChainPortalsClient.isChainItem(stack)) {
            stack = player.getOffhandItem();
        }
        if (ip_firstThrough != null) {
            // selected through a portal: kept while the player stays on this side and the portal is there
            final Portal portal = ip_firstThrough;
            final Level farLevel = IPCreateChainPortalsClient.levelOf(firstDim);
            if (portal.isRemoved() || portal.level() != player.level() || farLevel == null || !farLevel.isLoaded(firstPos)) {
                ip_clear();
                player.displayClientMessage(Component.translatable("create.chain_conveyor.selection_cleared"), true);
                ci.cancel();
                return;
            }
            final BlockPos near = IPCreateChainPortalsClient.isChainItem(stack) ? IPCreateChainPortalsClient.nearWheel(player) : null;
            if (near != null) {
                IPCreateChainPortalsClient.preview(player, near, portal, farLevel, firstPos, stack);
                highlightConveyor(near, IPCreateChainPortalsClient.lastColor(), "chain_connect");
            }
            ci.cancel();
            return;
        }
        final Portal portal = IPCreateChainPortalsClient.portalTo(player, firstDim);
        final BlockPos far = portal != null && IPCreateChainPortalsClient.isChainItem(stack) ? IPCreateChainPortalsClient.remoteWheel() : null;
        final Level farLevel = portal != null ? IPCreateChainPortalsClient.levelOf(portal.getDestDim()) : null;
        if (far == null || farLevel == null || !player.level().isLoaded(firstPos)) {
            return;
        }
        IPCreateChainPortalsClient.preview(player, firstPos, portal, farLevel, far, stack);
        highlightConveyor(firstPos, IPCreateChainPortalsClient.lastColor(), "chain_connect");
        ci.cancel();
    }
}
