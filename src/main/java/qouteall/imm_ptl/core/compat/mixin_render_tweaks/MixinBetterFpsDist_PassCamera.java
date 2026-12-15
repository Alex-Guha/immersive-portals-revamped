/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo;

/**
 * Better FPS - Render Distance (betterfpsdist) hides every Sodium section outside a stretched sphere around the
 * player ({@code OcclusionCuller.isWithinRenderDistance} at HEAD), measured by {@code ClientEventHandler.adjustedDistance}
 * from {@code Minecraft.player}'s position. A portal pass draws another place, often another dimension, from a camera
 * that is not at the player, and the player stays where it is in its own world: the far side kept only the sections
 * that happened to lie near the player's coordinates, a ragged cut along section borders through the view.
 * <p>
 * In a portal pass (and a Vista camera's), the distance is measured from that pass's camera instead, so the far side
 * is culled as it would be for a player standing there. Its entity hook already passes the renderer's camera
 * position, which in a pass is that same camera, so this changes nothing there.
 */
@Mixin(targets = "com.betterfpsdist.event.ClientEventHandler", remap = false)
public class MixinBetterFpsDist_PassCamera {
    @ModifyVariable(method = "adjustedDistance(IIIDDD)D", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private static double ip_passCameraX(double x) {
        return WorldRenderInfo.isRendering() ? WorldRenderInfo.getCameraPos().x : x;
    }

    @ModifyVariable(method = "adjustedDistance(IIIDDD)D", at = @At("HEAD"), argsOnly = true, ordinal = 1, require = 0)
    private static double ip_passCameraY(double y) {
        return WorldRenderInfo.isRendering() ? WorldRenderInfo.getCameraPos().y : y;
    }

    @ModifyVariable(method = "adjustedDistance(IIIDDD)D", at = @At("HEAD"), argsOnly = true, ordinal = 2, require = 0)
    private static double ip_passCameraZ(double z) {
        return WorldRenderInfo.isRendering() ? WorldRenderInfo.getCameraPos().z : z;
    }
}
