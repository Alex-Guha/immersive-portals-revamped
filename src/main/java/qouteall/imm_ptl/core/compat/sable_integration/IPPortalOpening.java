/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalExtension;
import qouteall.imm_ptl.core.portal.shape.PortalShape;
import qouteall.imm_ptl.core.portal.shape.SpecialFlatPortalShape;
import qouteall.q_misc_util.my_util.Mesh2D;

import java.util.ArrayList;
import java.util.List;

/**
 * The opening of a flat portal in the portal's own plane, for the ship code: a {@code width x height} rectangle, or the
 * mesh of a {@link SpecialFlatPortalShape} (round portals: {@code PortalManipulation.makePortalRound}, which nearly every
 * portal gun uses). Coordinates are portal-local, in blocks: {@code w} along the portal's width axis and {@code h} along
 * its height axis, from its origin. A rectangle answers exactly as the old width and height tests did.
 * <p>
 * The mesh is in IP's units (x and y from -1 to 1 across the width and height). Tests treat it as convex where it
 * matters (a box is inside when its corners are), which holds for every shape IP and the gun mods make.
 */
public final class IPPortalOpening {
    /** Rows of strips in a round opening's clip regions, at most. */
    private static final int MAX_STRIPS = 64;
    /** The height [blocks] of a row of strips, until a large opening reaches {@link #MAX_STRIPS} rows. */
    private static final double STRIP_ROW = 0.125;
    private static final int STRIP_SAMPLES = 128;
    private static final double POINT = 1.0e-9;

    public final double halfW;
    public final double halfH;
    @Nullable
    private final Mesh2D mesh;
    private final PortalShape shape;
    @Nullable
    private List<double[]> strips;

    private IPPortalOpening(final double halfW, final double halfH, final PortalShape shape, @Nullable final Mesh2D mesh) {
        this.halfW = halfW;
        this.halfH = halfH;
        this.shape = shape;
        this.mesh = mesh;
    }

    /** @return the opening of {@code portal} as it is now (cached while its shape and size stay the same) */
    public static IPPortalOpening of(final Portal portal) {
        final PortalShape shape = portal.getPortalShape();
        final double halfW = portal.getWidth() * 0.5;
        final double halfH = portal.getHeight() * 0.5;
        final PortalExtension extension = PortalExtension.get(portal);
        final IPPortalOpening cached = extension.opening;
        if (cached != null && cached.shape == shape && cached.halfW == halfW && cached.halfH == halfH) {
            return cached;
        }
        final IPPortalOpening opening = new IPPortalOpening(halfW, halfH, shape,
            shape instanceof final SpecialFlatPortalShape flat ? flat.mesh : null);
        extension.opening = opening;
        return opening;
    }

    /** Whether the opening is the plain rectangle (every test then is the old width and height test). */
    public boolean isRectangle() {
        return this.mesh == null;
    }

    /**
     * @return whether the point ({@code w}, {@code h}) is in the opening grown by {@code margin} blocks. A negative
     * margin shrinks the rectangle around the opening only: a mesh is then tested for the point itself, not shrunk
     */
    public boolean contains(final double w, final double h, final double margin) {
        if (Math.abs(w) > this.halfW + margin || Math.abs(h) > this.halfH + margin) {
            return false;
        }
        if (this.mesh == null) {
            return true;
        }
        final double mw = Math.max(margin, 0.0) + POINT;
        final double mh = Math.max(margin, 0.0) + POINT;
        return meshMeets(w - mw, h - mh, w + mw, h + mh);
    }

    /** @return whether the box [{@code w0}, {@code w1}] x [{@code h0}, {@code h1}] reaches into the opening */
    public boolean meetsBox(final double w0, final double h0, final double w1, final double h1) {
        if (w1 < -this.halfW || w0 > this.halfW || h1 < -this.halfH || h0 > this.halfH) {
            return false;
        }
        return this.mesh == null || meshMeets(w0, h0, w1, h1);
    }

    /** @return whether the box [{@code w0}, {@code w1}] x [{@code h0}, {@code h1}] lies wholly inside the opening */
    public boolean containsBox(final double w0, final double h0, final double w1, final double h1) {
        if (w0 < -this.halfW || w1 > this.halfW || h0 < -this.halfH || h1 > this.halfH) {
            return false;
        }
        return this.mesh == null || (meshHas(w0, h0) && meshHas(w0, h1) && meshHas(w1, h0) && meshHas(w1, h1));
    }

    /**
     * @return whether the points ({@code ws[i]}, {@code hs[i]}), each moved {@code inset} blocks towards their centre
     * ({@code w}, {@code h}), all lie inside the opening: for a convex opening, whether their convex hull does (a tilted
     * box's footprint, which its bounding box overstates)
     */
    public boolean containsPoints(final double w, final double h, final double[] ws, final double[] hs, final double inset) {
        for (int i = 0; i < ws.length; i++) {
            final double dw = ws[i] - w, dh = hs[i] - h;
            final double r = Math.sqrt(dw * dw + dh * dh);
            final double s = r > inset ? (r - inset) / r : 0.0;
            final double pw = w + dw * s, ph = h + dh * s;
            if (Math.abs(pw) > this.halfW || Math.abs(ph) > this.halfH || (this.mesh != null && !meshHas(pw, ph))) {
                return false;
            }
        }
        return true;
    }

    /**
     * @return whether a world box's projection on the portal's plane reaches into a mesh opening (a round portal's
     * circle); true for a rectangle, untested: callers test the portal's bounding box first, which is the rectangle's
     */
    public boolean meshMeetsProjection(final Portal portal, final AABB box) {
        if (this.mesh == null) {
            return true;
        }
        final Vec3 origin = portal.getOriginPos();
        final Vec3 axisW = portal.getAxisW();
        final Vec3 axisH = portal.getAxisH();
        final Vec3 centre = box.getCenter().subtract(origin);
        final double hx = box.getXsize() * 0.5, hy = box.getYsize() * 0.5, hz = box.getZsize() * 0.5;
        final double w = centre.dot(axisW);
        final double h = centre.dot(axisH);
        final double sw = Math.abs(axisW.x) * hx + Math.abs(axisW.y) * hy + Math.abs(axisW.z) * hz;
        final double sh = Math.abs(axisH.x) * hx + Math.abs(axisH.y) * hy + Math.abs(axisH.z) * hz;
        return meetsBox(w - sw, h - sh, w + sw, h + sh);
    }

    /**
     * @return boxes inscribed in the opening that together nearly cover it, each {@code {w, h, halfW, halfH}} (centre and
     * half extents): the opening itself for a rectangle, horizontal strips for a mesh. What the strips leave out stays
     * solid, which is what players see there: no cut beyond the opening
     */
    public List<double[]> strips() {
        if (this.strips != null) {
            return this.strips;
        }
        final List<double[]> result = new ArrayList<>();
        if (this.mesh == null) {
            result.add(new double[]{0.0, 0.0, this.halfW, this.halfH});
        } else {
            final int rows = stripRows();
            for (int row = 0; row < rows; row++) {
                final double y0 = -1.0 + 2.0 * row / rows;
                final double y1 = -1.0 + 2.0 * (row + 1) / rows;
                int runStart = -1;
                for (int i = 0; i <= STRIP_SAMPLES; i++) {
                    final double x = -1.0 + 2.0 * i / STRIP_SAMPLES;
                    final boolean inside = meshHasNormalized(x, y0) && meshHasNormalized(x, y1);
                    if (inside && runStart < 0) {
                        runStart = i;
                    }
                    if ((!inside || i == STRIP_SAMPLES) && runStart >= 0) {
                        final int runEnd = inside ? i : i - 1;
                        if (runEnd > runStart) {
                            final double x0 = -1.0 + 2.0 * runStart / STRIP_SAMPLES;
                            final double x1 = -1.0 + 2.0 * runEnd / STRIP_SAMPLES;
                            result.add(new double[]{(x0 + x1) * 0.5 * this.halfW, (y0 + y1) * 0.5 * this.halfH,
                                (x1 - x0) * 0.5 * this.halfW, (y1 - y0) * 0.5 * this.halfH});
                        }
                        runStart = -1;
                    }
                }
            }
        }
        this.strips = List.copyOf(result);
        return this.strips;
    }

    /**
     * @return how far [blocks] each strip is grown for the clip regions of a round opening: one row's height, so the
     * strips (inscribed, in steps) reach the circle and pass it by no more than a row. The rectangle's margin (half a
     * block) would make a small round opening a block wider than players see it, a 3-block circle letting a 3-wide ship
     * through. Not used for a rectangle.
     */
    public double stripMargin() {
        return 2.0 * this.halfH / stripRows();
    }

    private int stripRows() {
        return Math.max(2, Math.min(MAX_STRIPS, (int) Math.ceil(2.0 * this.halfH / STRIP_ROW)));
    }

    private boolean meshHas(final double w, final double h) {
        return meshMeets(w - POINT, h - POINT, w + POINT, h + POINT);
    }

    private boolean meshHasNormalized(final double x, final double y) {
        if (this.mesh == null) {
            return false;
        }
        synchronized (this.mesh) {
            return this.mesh.boxIntersects(x - POINT, y - POINT, x + POINT, y + POINT);
        }
    }

    private boolean meshMeets(final double w0, final double h0, final double w1, final double h1) {
        if (this.halfW <= 0.0 || this.halfH <= 0.0 || this.mesh == null) {
            return false;
        }
        synchronized (this.mesh) {
            return this.mesh.boxIntersects(w0 / this.halfW, h0 / this.halfH, w1 / this.halfW, h1 / this.halfH);
        }
    }
}
