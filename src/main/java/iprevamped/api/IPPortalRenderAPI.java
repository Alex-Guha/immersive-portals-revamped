/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.render.IPPortalRenderAPIImpl;

/**
 * Portal views, for mods with their own world renderers (terrain passes, LODs, effects). A view through a portal is
 * drawn by running the far world's whole level rendering again from a camera behind the far portal, clipped to the
 * portal: every hook a mod has on world rendering runs once per view, inside the player's own frame. What breaks is
 * state worked out once per frame from the player's camera or world: push it at {@link PortalViewEvent.Begin} and pop
 * it at {@link PortalViewEvent.End}, and ask {@link #currentView} where it matters. During a view,
 * {@code Minecraft.getInstance().level} is the world drawn and {@code gameRenderer.getMainCamera()} the view's camera.
 * <p>
 * Client only: every method answers on the render thread, between frames as during one.
 */
public final class IPPortalRenderAPI {
    private IPPortalRenderAPI() {
    }

    /**
     * A portal view being drawn. A record mods read and never construct.
     *
     * @param portal      the portal looked through (the innermost one, in a view inside a view)
     * @param depth       1 for a view through a portal in the player's world, 2 for a view inside that view, and so on
     * @param level       the world drawn in this view
     * @param cameraPos   the view's camera in that world
     * @param clipPoint   a point of the plane the view is clipped at (nothing on the near side of the far portal is
     *                    drawn), or null when the view has no clip plane
     * @param clipNormal  that plane's normal, pointing into what is drawn, or null
     * @param mirrored    whether an odd number of mirrors is in the chain of portals (the view is drawn mirrored)
     * @param cut         how far from the camera the far world is drawn in this view [blocks]: terrain and LODs end
     *                    there, in fog (the portal view distance option); {@link Double#POSITIVE_INFINITY} when the view
     *                    has no cut of its own and ends where the world's own rendering ends
     */
    public record View(Portal portal, int depth, Level level, Vec3 cameraPos, @Nullable Vec3 clipPoint,
                       @Nullable Vec3 clipNormal, boolean mirrored, double cut) {
    }

    /** @return the portal view being drawn now, or null in the player's own view (and outside rendering) */
    @Nullable
    public static View currentView() {
        return IPPortalRenderAPIImpl.currentView();
    }

    /**
     * @return how far from the camera {@code portal} is drawn in the player's view [blocks]: past it the portal shows
     * nothing of its far side (the player's render distance for most portals, the portal draw distance option when
     * set; further for a dimension stack's floor and ceiling with LODs; shortened by the portal's own range when its
     * mod set one, {@link IPPortalSettingsAPI#setDrawRange})
     */
    public static double drawRange(final Portal portal) {
        return IPPortalRenderAPIImpl.drawRange(portal);
    }

    /**
     * @return how much of {@code portal}'s view is drawn in the player's view now: 1 fully, falling to 0 over the last
     * quarter of its {@link #drawRange}, where its view fades into what lies behind the portal, and 0 past it. A mod
     * drawing the far side itself beyond the range (a LOD of what the portal leads to) draws it at {@code 1 - visibility}
     * there, so the two cross-fade with no gap. In a view inside a view the cut is hard: 0 or 1
     */
    public static float visibility(final Portal portal) {
        return IPPortalRenderAPIImpl.visibility(portal);
    }
}
