/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.mehvahdjukaar.vista.client.renderer.SceneCameraSetup;
import net.mehvahdjukaar.vista.client.textures.perspective.PerspectiveTexture;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.compat.IPVistaFeeds;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;
import qouteall.imm_ptl.core.render.context_management.RenderStates;

/**
 * Vista's camera feeds under IP ({@link IPVistaFeeds}).
 * <p>
 * Vista draws a feed with {@code Minecraft.levelRenderer} and {@code Minecraft.level}, the player's world, since vanilla
 * has only one client world. Under IP the client also holds the worlds seen through portals, and Vista finds a
 * viewfinder in any of them ({@code VistaModClient.getLocalLevelByDimension}): a viewfinder in another dimension was
 * drawn by the player's world's renderer, its terrain and entities (the player included) seen from the viewfinder's
 * coordinates. The feed is drawn with the viewfinder's own world and renderer, switched in as for a portal view.
 * <p>
 * The portals the feed camera sees are drawn from that camera, not the player's.
 */
@Mixin(targets = "net.mehvahdjukaar.vista.client.renderer.VistaLevelRenderer", remap = false)
public class MixinVistaLevelRenderer_FeedWorld {
    @WrapMethod(method = "doRender", require = 0)
    private static void ip_renderInViewfinderWorld(
        Minecraft mc, PerspectiveTexture texture, BlockEntity owner, SceneCameraSetup cameraSetup, float fov,
        boolean applyPostChain, Matrix4f customProjection, Vec3 cameraBfsPosOverride, Integer renderDistanceOverride,
        Operation<Void> original
    ) {
        Runnable render = () -> original.call(
            mc, texture, owner, cameraSetup, fov, applyPostChain, customProjection, cameraBfsPosOverride,
            renderDistanceOverride
        );
        IPVistaFeeds.beginFeed(texture.getAssociatedUUID(), texture.getRenderTarget());
        try {
            if (owner != null
                && owner.getLevel() instanceof ClientLevel feedWorld
                && feedWorld != mc.level
                && ClientWorldLoader.getOptionalWorld(feedWorld.dimension()) == feedWorld
            ) {
                ClientWorldLoader.withSwitchedWorld(feedWorld, render);
            }
            else {
                render.run();
            }
        }
        finally {
            IPVistaFeeds.endFeed();
        }
    }

    @WrapOperation(
        method = "renderLevel",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V"
        ),
        require = 0
    )
    private static void ip_drawFeedFromItsCamera(
        LevelRenderer levelRenderer, DeltaTracker deltaTracker, boolean renderBlockOutline, Camera camera,
        GameRenderer gameRenderer, LightTexture lightTexture, Matrix4f view, Matrix4f projection,
        Operation<Void> original
    ) {
        IPVistaFeeds.drawFeedLevel(camera, view, projection, () -> original.call(
            levelRenderer, deltaTracker, renderBlockOutline, camera, gameRenderer, lightTexture, view, projection
        ));
    }

    /**
     * Vista 6.0.5 caches the main view's fog and sky color whenever {@code !isRenderingLiveFeed()} and reuses them
     * while {@code isRenderingMirrorOfMainView()} is true. Portal passes also run with {@code !isRenderingLiveFeed()},
     * overwriting Vista's static {@code vista$mainFogColor} (and the level's {@code vista$mainSkyColor} on
     * same-dimension portals), and mirrors seen in a portal pass or switched world render a different world or
     * vantage point. Compute fresh fog and sky whenever a portal pass is active, the client world is switched, or any
     * portal rendered earlier in the frame.
     */
    @ModifyReturnValue(method = "isRenderingMirrorOfMainView", at = @At("RETURN"), require = 0)
    private static boolean ip_noMainViewFogInPortalWorld(boolean mainViewMirror) {
        if (mainViewMirror && (
            PortalRendering.isRendering()
                || ClientWorldLoader.getIsWorldSwitched()
                || RenderStates.portalsRenderedThisFrame > 0
        )) {
            return false;
        }
        return mainViewMirror;
    }
}
