/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;

/**
 * Vista 6.0.5 skips updating televisions and mirrors whose screen fails {@code ScreenOcclusion}'s frustum or line-of-sight
 * check against the player's main camera. A screen seen through a portal (in another dimension or behind a wall on the
 * far side of a same-dimension portal) sits outside the main camera's frustum or line of sight even while visible through
 * the portal. Skip the main-camera occlusion cull while rendering a portal view or when the screen belongs to another
 * client world.
 * <p>
 * {@code @Pseudo} with {@code require = 0} so Vista 6.0.0–6.0.4 (which lack {@code ScreenOcclusion}) stay compatible.
 */
@Pseudo
@Mixin(targets = "net.mehvahdjukaar.vista.client.renderer.ScreenOcclusion", remap = false)
public class MixinVistaScreenOcclusion_PortalViews {

    @Inject(method = "isScreenOutsideView", at = @At("HEAD"), cancellable = true, require = 0)
    private static void ip_skipOutsideViewForPortalScreen(
        BlockEntity owner, AABB box, float partialTick, CallbackInfoReturnable<Boolean> cir
    ) {
        if (ip_isPortalScreen(owner)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isScreenHiddenFrom", at = @At("HEAD"), cancellable = true, require = 0)
    private static void ip_skipHiddenCheckForPortalScreen(
        BlockEntity owner, AABB box, Direction facing, float partialTick, CallbackInfoReturnable<Boolean> cir
    ) {
        if (ip_isPortalScreen(owner)) {
            cir.setReturnValue(false);
        }
    }

    @Unique
    private static boolean ip_isPortalScreen(BlockEntity owner) {
        if (PortalRendering.isRendering() || ClientWorldLoader.getIsWorldSwitched()) {
            return true;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        return owner != null && player != null && owner.getLevel() != player.level();
    }
}
