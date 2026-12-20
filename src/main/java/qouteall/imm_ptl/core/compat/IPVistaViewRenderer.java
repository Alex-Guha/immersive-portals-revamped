/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import net.mehvahdjukaar.vista.api.VistaClientApi;
import net.mehvahdjukaar.vista.api.client.IExtraViewRenderer;
import net.mehvahdjukaar.vista.api.client.VistaPass;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.joml.Matrix4f;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo;

/**
 * IP's part in Vista's offscreen renders (camera feeds and mirror reflections), through Vista's client API (Vista 7).
 * Registered at client setup, after Vista's own wrappers (registered in its constructor), so it wraps them: the world
 * is switched before Vista's Iris wrapper saves and restores the level renderer's pipeline.
 */
@OnlyIn(Dist.CLIENT)
public final class IPVistaViewRenderer implements IExtraViewRenderer {
    private IPVistaViewRenderer() {
    }

    public static void register() {
        VistaClientApi.registerExtraViewRenderer(new IPVistaViewRenderer());
    }

    /**
     * A viewfinder or mirror in another dimension is drawn with that dimension's client world (Vista skips a pass whose
     * owner is not in {@code mc.level}). Vista has already passed its dimension-change debounce here, outside the
     * switch.
     */
    @Override
    public void wrapPassRenderer(VistaPass pass, Runnable passRenderer) {
        IPVistaFeeds.beginFeed(pass.id(), pass.canvas());
        try {
            BlockEntity owner = pass.owner();
            Minecraft mc = Minecraft.getInstance();
            if (owner != null
                && owner.getLevel() instanceof ClientLevel feedWorld
                && feedWorld != mc.level
                && ClientWorldLoader.getOptionalWorld(feedWorld.dimension()) == feedWorld
            ) {
                ClientWorldLoader.withSwitchedWorld(feedWorld, passRenderer);
            }
            else {
                passRenderer.run();
            }
        }
        finally {
            IPVistaFeeds.endFeed();
        }
    }

    /** The feed becomes an IP world render from the feed camera, so portals in it show the view from that camera. */
    @Override
    public void wrapLevelRenderer(
        VistaPass pass, Camera camera, Matrix4f view, Matrix4f projection, Runnable levelRenderer
    ) {
        IPVistaFeeds.drawFeedLevel(camera, view, projection, levelRenderer);
    }

    /**
     * Vista's main-view shortcuts assume one world and one camera: it skips televisions and mirrors that the main
     * camera's frustum or line of sight misses, and saves the main view's fog and sky colour for mirrors of the main
     * view. In a portal pass or another dimension's world none of that holds.
     */
    @Override
    public boolean isRenderingExtraView() {
        return PortalRendering.isRendering() || ClientWorldLoader.getIsWorldSwitched();
    }

    /**
     * Vista cancels {@code Camera.setup} while a viewfinder is controlled, which skips IP's hooks that move a portal
     * pass's camera to the view's position: move it here.
     */
    @Override
    public void onViewFinderCameraSetup(Camera camera) {
        if (WorldRenderInfo.isRendering()) {
            WorldRenderInfo.adjustCameraPos(camera);
        }
    }
}
