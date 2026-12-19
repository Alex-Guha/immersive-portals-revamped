/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * A vertex consumer that keeps only what lies on one side of a plane, for quads (block models' render types): each quad
 * is cut on the CPU, its texture and normal carried over, and handed on to {@code out} at {@link #finish}. The plane is in
 * the space the vertices arrive in (after the pose). A quad cut to a triangle is passed on with a vertex twice; one cut
 * to a pentagon as two quads. {@code out} is looked up only at {@link #finish}, when something is kept
 * ({@link IPPlaneClipBuffers}: a buffer source's consumer is good only until another of its render types is asked for).
 */
public final class IPPlaneClipConsumer implements VertexConsumer {
    private final Supplier<VertexConsumer> out;
    private final Vector3f point;
    private final Vector3f normal;
    private final List<float[]> vertices = new ArrayList<>();
    private float[] current;

    // x y z, r g b a, u v, overlay u v, light u v, nx ny nz
    private static final int SIZE = 18;

    /** Keeps where {@code (p - point) . normal >= 0}. */
    public IPPlaneClipConsumer(final VertexConsumer out, final Vector3f point, final Vector3f normal) {
        this(() -> out, point, normal);
    }

    /** Keeps where {@code (p - point) . normal >= 0}, handing on to the consumer {@code out} gives at {@link #finish}. */
    public IPPlaneClipConsumer(final Supplier<VertexConsumer> out, final Vector3f point, final Vector3f normal) {
        this.out = out;
        this.point = point;
        this.normal = normal;
    }

    @Override
    public VertexConsumer addVertex(final float x, final float y, final float z) {
        this.current = new float[SIZE];
        this.current[0] = x;
        this.current[1] = y;
        this.current[2] = z;
        this.current[3] = this.current[4] = this.current[5] = this.current[6] = 255;
        this.vertices.add(this.current);
        return this;
    }

    @Override
    public VertexConsumer setColor(final int red, final int green, final int blue, final int alpha) {
        this.current[3] = red;
        this.current[4] = green;
        this.current[5] = blue;
        this.current[6] = alpha;
        return this;
    }

    @Override
    public VertexConsumer setUv(final float u, final float v) {
        this.current[7] = u;
        this.current[8] = v;
        return this;
    }

    @Override
    public VertexConsumer setUv1(final int u, final int v) {
        this.current[9] = u;
        this.current[10] = v;
        return this;
    }

    @Override
    public VertexConsumer setUv2(final int u, final int v) {
        this.current[11] = u;
        this.current[12] = v;
        return this;
    }

    @Override
    public VertexConsumer setNormal(final float x, final float y, final float z) {
        this.current[13] = x;
        this.current[14] = y;
        this.current[15] = z;
        return this;
    }

    /** Cuts the quads received so far and hands on what is kept. */
    public void finish() {
        VertexConsumer target = null;
        for (int start = 0; start + 4 <= this.vertices.size(); start += 4) {
            final List<float[]> kept = clip(this.vertices.subList(start, start + 4));
            if (kept.size() < 3) {
                continue;
            }
            if (target == null) {
                target = this.out.get();
            }
            if (kept.size() == 3) {
                emit(target, kept.get(0), kept.get(1), kept.get(2), kept.get(2));
            } else if (kept.size() == 4) {
                emit(target, kept.get(0), kept.get(1), kept.get(2), kept.get(3));
            } else {
                emit(target, kept.get(0), kept.get(1), kept.get(2), kept.get(3));
                emit(target, kept.get(0), kept.get(3), kept.get(4), kept.get(4));
            }
        }
        this.vertices.clear();
        this.current = null;
    }

    private float distance(final float[] v) {
        return (v[0] - this.point.x) * this.normal.x + (v[1] - this.point.y) * this.normal.y + (v[2] - this.point.z) * this.normal.z;
    }

    private List<float[]> clip(final List<float[]> polygon) {
        final List<float[]> kept = new ArrayList<>(5);
        for (int i = 0; i < polygon.size(); i++) {
            final float[] a = polygon.get(i);
            final float[] b = polygon.get((i + 1) % polygon.size());
            final float da = distance(a);
            final float db = distance(b);
            if (da >= 0) {
                kept.add(a);
            }
            if ((da >= 0) != (db >= 0)) {
                kept.add(lerp(a, b, da / (da - db)));
            }
        }
        return kept;
    }

    private static float[] lerp(final float[] a, final float[] b, final float t) {
        final float[] v = a.clone();
        for (final int i : new int[]{0, 1, 2, 7, 8, 13, 14, 15}) {
            v[i] = a[i] + (b[i] - a[i]) * t;
        }
        return v;
    }

    private static void emit(final VertexConsumer out, final float[]... quad) {
        for (final float[] v : quad) {
            out.addVertex(v[0], v[1], v[2]).setColor((int) v[3], (int) v[4], (int) v[5], (int) v[6]).setUv(v[7], v[8])
                    .setUv1((int) v[9], (int) v[10]).setUv2((int) v[11], (int) v[12]).setNormal(v[13], v[14], v[15]);
        }
    }
}
