/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.joml.Matrix4f;
import qouteall.imm_ptl.core.IPCGlobal;
import qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;
import qouteall.imm_ptl.core.render.context_management.RenderStates;
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo;
import qouteall.imm_ptl.core.render.renderer.RendererUsingStencil;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;

/**
 * Vista's camera feeds (televisions showing a viewfinder's view) as world renders of their own, like IP's offscreen
 * renders ({@code GuiPortalRendering}). Vista draws a feed by calling {@code LevelRenderer.renderLevel} with its own
 * camera, projection and canvas, and IP draws the portals in view from inside that call. A portal view takes its camera
 * position from {@link RenderStates#originalCamera}, its projection from {@link RenderStates#basicProjectionMatrix}
 * and its rotation from the player's camera, all the player's: the view through a portal on a television was the
 * player's own view through that portal. While a feed is drawn, those are the feed camera's, and a render info at the
 * bottom of the stack replaces the camera rotation with the feed's, so the portal views build on the feed camera.
 * <p>
 * Portal views in a feed need the stencil renderer (the canvas is given a stencil buffer). Under the other renderers
 * (shader packs, the framebuffer renderer) they are dropped: the portal shows the nether portal texture over what is
 * behind it, as for a view dropped for the frame rate.
 */
@OnlyIn(Dist.CLIENT)
public final class IPVistaFeeds {
    private IPVistaFeeds() {
    }

    private static final Deque<UUID> FEEDS = new ArrayDeque<>();
    // true for each feed being drawn whose portal views are dropped
    private static final Deque<Boolean> DROPS = new ArrayDeque<>();

    public static boolean isDrawingFeed() {
        return !FEEDS.isEmpty();
    }

    /** Whether portal views are dropped in the feed being drawn. */
    public static boolean dropsPortalViews() {
        return !DROPS.isEmpty() && DROPS.peek();
    }

    private static boolean drawsPortalViews() {
        return IPCGlobal.renderer instanceof RendererUsingStencil && !IrisInterface.invoker.isShaders();
    }

    /**
     * Around Vista's whole feed render ({@link IPVistaViewRenderer#wrapPassRenderer}), before Vista binds and clears
     * the canvas: gives the canvas a stencil buffer when portal views will be drawn in it, which rebuilds its buffers.
     */
    public static void beginFeed(UUID feedId, RenderTarget canvas) {
        FEEDS.push(feedId);
        if (drawsPortalViews() && !IPPortingLibCompat.getIsStencilEnabled(canvas)) {
            IPPortingLibCompat.setIsStencilEnabled(canvas, true);
        }
    }

    public static void endFeed() {
        FEEDS.pop();
    }

    /**
     * Around Vista's {@code LevelRenderer.renderLevel} call for a feed ({@link IPVistaViewRenderer#wrapLevelRenderer}),
     * with the feed's camera, view rotation and projection. The canvas is {@code Minecraft.getMainRenderTarget()} by
     * then.
     */
    public static void drawFeedLevel(Camera camera, Matrix4f view, Matrix4f projection, Runnable draw) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel world = mc.level;
        UUID feedId = FEEDS.peek();
        if (world == null || feedId == null) {
            draw.run();
            return;
        }

        // a feed drawn inside a portal pass (a Vista mirror seen through a portal) does not nest portal views
        boolean drop = !drawsPortalViews()
            || PortalRendering.isRendering()
            || !IPPortingLibCompat.getIsStencilEnabled(mc.getMainRenderTarget());

        Camera oldCamera = RenderStates.originalCamera;
        Matrix4f oldProjection = RenderStates.basicProjectionMatrix;

        WorldRenderInfo info = new WorldRenderInfo.Builder()
            .setWorld(world)
            .setCameraPos(camera.getPosition())
            .setCameraTransformation(new Matrix4f(view))
            .setOverwriteCameraTransformation(true)
            .setDescription(feedId)
            .setRenderDistance(mc.options.getEffectiveRenderDistance())
            .setDoRenderHand(false)
            .setEnableViewBobbing(false)
            .build();

        RenderStates.originalCamera = camera;
        RenderStates.basicProjectionMatrix = new Matrix4f(projection);
        WorldRenderInfo.pushRenderInfo(info);
        DROPS.push(drop);
        if (!drop) {
            // the canvas's stencil starts clear, the test on, as the screen's does each frame
            RendererUsingStencil.resetStencilForFrame();
        }
        try {
            draw.run();
        }
        finally {
            DROPS.pop();
            WorldRenderInfo.popRenderInfo();
            RenderStates.originalCamera = oldCamera;
            RenderStates.basicProjectionMatrix = oldProjection;
        }
    }
}
