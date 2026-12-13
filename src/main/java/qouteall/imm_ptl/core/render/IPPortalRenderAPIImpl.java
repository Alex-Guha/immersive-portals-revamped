/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.render;

import com.mojang.logging.LogUtils;
import iprevamped.api.IPPortalRenderAPI;
import iprevamped.api.PortalViewEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.CHelper;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.compat.IPModEvents;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;
import qouteall.q_misc_util.my_util.Plane;
import org.slf4j.Logger;

/** The implementation of {@code iprevamped.api.IPPortalRenderAPI} (no promise: only the API class is one). Client only. */
public final class IPPortalRenderAPIImpl {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Test hook ({@code /imm_ptl_client_debug api_views}): log the views of the next frame that has any. */
    private static boolean logNext;
    private static boolean logging;

    private IPPortalRenderAPIImpl() {
    }

    public static void logNextFrame() {
        logNext = true;
        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null && minecraft.player != null) {
            for (final Portal portal : CHelper.getClientNearbyPortals(256).toList()) {
                LOGGER.info("[IPRenderAPI] portal {} to {}: draw range {}, visibility {}, {} blocks away", portal.getUUID(),
                        portal.getDestDim().location(), String.format("%.1f", drawRange(portal)), String.format("%.3f", visibility(portal)),
                        String.format("%.1f", portal.getDistanceToNearestPointInPortal(minecraft.player.getEyePosition())));
            }
        }
    }

    /** At the start of each frame: the views of a frame armed by {@link #logNextFrame} are logged, then it disarms. */
    public static void onFrameStart() {
        if (logging) {
            logging = false;
        } else if (logNext) {
            logNext = false;
            logging = true;
        }
    }

    @Nullable
    public static IPPortalRenderAPI.View currentView() {
        if (!PortalRendering.isRendering()) {
            return null;
        }
        final Portal portal = PortalRendering.getRenderingPortal();
        final Plane clip = PortalRendering.getActiveClippingPlane();
        final double cut = IPPortalViewDistance.currentCut();
        final Minecraft minecraft = Minecraft.getInstance();
        return new IPPortalRenderAPI.View(portal, PortalRendering.getPortalLayer(),
                minecraft.level != null && minecraft.level.dimension() == portal.getDestDim() ? minecraft.level
                        : ClientWorldLoader.getWorld(portal.getDestDim()),
                PortalRendering.getRenderingCameraPos(),
                clip == null ? null : clip.pos(), clip == null ? null : clip.normal(),
                PortalRendering.isRenderingOddNumberOfMirrors(),
                Double.isNaN(cut) ? Double.POSITIVE_INFINITY : cut);
    }

    public static double drawRange(final Portal portal) {
        return IPPortalDrawDistance.viewRange(portal);
    }

    public static float visibility(final Portal portal) {
        final Vec3 camera = TransformationManager.getIsometricAdjustedCameraPos();
        return portal.getDistanceToNearestPointInPortal(camera) > drawRange(portal) ? 0f : IPPortalDrawDistance.visibility(portal);
    }

    /** Around a portal's view ({@code PortalRenderer.renderPortalContent}): the view's begin, @return it for {@link #end} */
    @Nullable
    public static IPPortalRenderAPI.View begin() {
        final IPPortalRenderAPI.View view = currentView();
        if (view != null) {
            if (logging) {
                LOGGER.info("[IPRenderAPI] begin {}", view);
            }
            IPModEvents.post(new PortalViewEvent.Begin(view));
        }
        return view;
    }

    public static void end(@Nullable final IPPortalRenderAPI.View view) {
        if (view != null) {
            if (logging) {
                LOGGER.info("[IPRenderAPI] end, depth {}; current view now {}", view.depth(), currentView());
            }
            IPModEvents.post(new PortalViewEvent.End(view));
        }
    }
}
