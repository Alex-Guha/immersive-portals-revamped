/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.portal_pieces;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A block model's arm towards one of its faces, and the quad work to continue it through a portal block: tier 0 of the
 * bridge API's look (`docs/plans/api/portal-pieces.md`). Mods draw an arm only where they found a connection, so the
 * arm in the part's own model is the signal, and its slice repeated is the bridge. Client, main thread.
 */
final class IPPortalArms {
    private static final float EPS = 1.0e-4f;
    /** An arm keeps this far [blocks] from the face's edges: geometry reaching them is the block's body, not an arm. */
    private static final float EDGE = 0.5f / 16;
    private static final float MIN_LENGTH = 1.0f / 16;
    private static final int STRIDE = 8; // DefaultVertexFormat.BLOCK: x y z, colour, u v, light, normal

    /** One quad of a model with the render type it is drawn with. */
    record Drawn(RenderType type, BakedQuad quad) {
    }

    /**
     * An arm: the quads that run from the face back to {@code length} along its whole length (the sides of a pipe's arm,
     * of a hopper's spout), in the block's own coordinates.
     */
    record Arm(float length, List<Drawn> quads) {
    }

    private IPPortalArms() {
    }

    /** All quads of the block's model at {@code pos}, with its model data, by render type. */
    static List<Drawn> quadsOf(final ClientLevel world, final BlockPos pos, final BlockState state) {
        final BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        final ModelData data = model.getModelData(world, pos, state, world.getModelData(pos));
        final RandomSource random = RandomSource.create();
        final long seed = state.getSeed(pos);
        final List<Drawn> all = new ArrayList<>();
        random.setSeed(seed);
        for (final RenderType type : model.getRenderTypes(state, random, data)) {
            for (final Direction side : IPPortalSectionPieces.SIDES) {
                random.setSeed(seed);
                for (final BakedQuad quad : model.getQuads(state, side, random, data, type)) {
                    all.add(new Drawn(type, quad));
                }
            }
        }
        return all;
    }

    /**
     * The arms of {@code quads} towards {@code toward}: groups of geometry touching that face, clear of its edges, no
     * deeper than half a block. None for a full block side, a body reaching the face (a hopper's bowl) or a flat decal.
     */
    static List<Arm> armsOf(final List<Drawn> quads, final Direction toward) {
        final int axis = toward.getAxis().ordinal();
        final boolean positive = toward.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        final int a = axis == 0 ? 1 : 0;
        final int b = axis == 2 ? 1 : 2;
        // the quads touching the face, each with its depth and its footprint on the face
        final List<float[]> boxes = new ArrayList<>(); // minA, maxA, minB, maxB, minDepth, maxDepth
        final List<Drawn> touching = new ArrayList<>();
        for (final Drawn drawn : quads) {
            final int[] v = drawn.quad().getVertices();
            if (v.length != STRIDE * 4) {
                continue;
            }
            final float[] box = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
            for (int i = 0; i < 4; i++) {
                final float pa = coord(v, i, a);
                final float pb = coord(v, i, b);
                final float depth = positive ? 1 - coord(v, i, axis) : coord(v, i, axis);
                box[0] = Math.min(box[0], pa);
                box[1] = Math.max(box[1], pa);
                box[2] = Math.min(box[2], pb);
                box[3] = Math.max(box[3], pb);
                box[4] = Math.min(box[4], depth);
                box[5] = Math.max(box[5], depth);
            }
            if (box[4] < EPS && box[4] > -EPS) {
                touching.add(drawn);
                boxes.add(box);
            }
        }
        // group overlapping footprints (union-find)
        final int n = touching.size();
        final int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                final float[] p = boxes.get(i);
                final float[] q = boxes.get(j);
                if (p[0] <= q[1] + EPS && q[0] <= p[1] + EPS && p[2] <= q[3] + EPS && q[2] <= p[3] + EPS) {
                    parent[root(parent, i)] = root(parent, j);
                }
            }
        }
        final List<Arm> arms = new ArrayList<>();
        final boolean[] done = new boolean[n];
        for (int i = 0; i < n; i++) {
            final int group = root(parent, i);
            if (done[group]) {
                continue;
            }
            done[group] = true;
            final float[] bounds = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
            float length = 0;
            for (int j = 0; j < n; j++) {
                if (root(parent, j) == group) {
                    final float[] box = boxes.get(j);
                    bounds[0] = Math.min(bounds[0], box[0]);
                    bounds[1] = Math.max(bounds[1], box[1]);
                    bounds[2] = Math.min(bounds[2], box[2]);
                    bounds[3] = Math.max(bounds[3], box[3]);
                    length = Math.max(length, box[5]);
                }
            }
            if (bounds[0] < EDGE || bounds[1] > 1 - EDGE || bounds[2] < EDGE || bounds[3] > 1 - EDGE
                || length < MIN_LENGTH || length > 0.5f + EPS) {
                continue;
            }
            final List<Drawn> sides = new ArrayList<>();
            for (int j = 0; j < n; j++) {
                if (root(parent, j) == group && Math.abs(boxes.get(j)[5] - length) < EPS) {
                    sides.add(touching.get(j));
                }
            }
            if (!sides.isEmpty()) {
                arms.add(new Arm(length, List.copyOf(sides)));
            }
        }
        return arms;
    }

    private static int root(final int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    /**
     * The arm repeated from the part's face across the portal block and on, as quads in the portal block's own
     * coordinates, cut to the distance {@code from}..{@code to} from that face (the near half: 0 to 0.5, the plane; the
     * far half: 0.5 to 1). Repeated, not stretched, so its texture keeps its scale.
     */
    static List<Drawn> repeated(final Arm arm, final Direction toward, final float from, final float to) {
        final List<Drawn> out = new ArrayList<>();
        final int copies = (int) Math.ceil(to / arm.length() - EPS);
        for (int k = 0; k < copies; k++) {
            // the slice at depth 0..length behind the face, moved (k + 1) lengths out of it, in the portal block's terms
            final float shift = (k + 1) * arm.length() - 1;
            for (final Drawn drawn : arm.quads()) {
                final BakedQuad moved = translate(drawn.quad(), toward, shift);
                final BakedQuad cut = cut(moved, toward, from, to);
                if (cut != null) {
                    out.add(new Drawn(drawn.type(), cut));
                }
            }
        }
        return out;
    }

    /** {@code quads} of a whole block standing in the portal block, cut to {@code from}..{@code to} from the part's face. */
    static List<Drawn> wholeBlock(final List<Drawn> quads, final Direction toward, final float from, final float to) {
        final List<Drawn> out = new ArrayList<>();
        for (final Drawn drawn : quads) {
            final BakedQuad cut = cut(drawn.quad(), toward, from, to);
            if (cut != null) {
                out.add(new Drawn(drawn.type(), cut));
            }
        }
        return out;
    }

    /** {@code quads} in the near portal block's terms, turned into the far portal block's (about the block's centre). */
    static List<Drawn> turned(final List<Drawn> quads, final Quaternionf turn) {
        final List<Drawn> out = new ArrayList<>(quads.size());
        final Matrix4f matrix = new Matrix4f().rotation(turn);
        for (final Drawn drawn : quads) {
            final int[] v = drawn.quad().getVertices().clone();
            final Vector3f p = new Vector3f();
            for (int i = 0; i < 4; i++) {
                p.set(coord(v, i, 0) - 0.5f, coord(v, i, 1) - 0.5f, coord(v, i, 2) - 0.5f);
                turn.transform(p);
                set(v, i, 0, p.x + 0.5f);
                set(v, i, 1, p.y + 0.5f);
                set(v, i, 2, p.z + 0.5f);
                final int normal = v[i * STRIDE + 7];
                p.set((byte) normal, (byte) (normal >> 8), (byte) (normal >> 16));
                turn.transform(p);
                v[i * STRIDE + 7] = (normal & 0xFF000000) | (Math.round(p.z) & 0xFF) << 16 | (Math.round(p.y) & 0xFF) << 8 | Math.round(p.x) & 0xFF;
            }
            final BakedQuad quad = drawn.quad();
            out.add(new Drawn(drawn.type(), new BakedQuad(v, quad.getTintIndex(), Direction.rotate(matrix, quad.getDirection()),
                quad.getSprite(), quad.isShade(), quad.hasAmbientOcclusion())));
        }
        return out;
    }

    private static BakedQuad translate(final BakedQuad quad, final Direction toward, final float distance) {
        final int[] v = quad.getVertices().clone();
        for (int i = 0; i < 4; i++) {
            set(v, i, 0, coord(v, i, 0) + toward.getStepX() * distance);
            set(v, i, 1, coord(v, i, 1) + toward.getStepY() * distance);
            set(v, i, 2, coord(v, i, 2) + toward.getStepZ() * distance);
        }
        return new BakedQuad(v, quad.getTintIndex(), quad.getDirection(), quad.getSprite(), quad.isShade(), quad.hasAmbientOcclusion());
    }

    /** The part of {@code quad} (portal block coordinates) {@code from}..{@code to} from the face the part meets. */
    private static @Nullable BakedQuad cut(final BakedQuad quad, final Direction toward, final float from, final float to) {
        final int axis = toward.getAxis().ordinal();
        final boolean positive = toward.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        // the part's face is at 0 in the portal block when it lies on the negative side, else at 1
        final float low = positive ? from : 1 - to;
        final float high = positive ? to : 1 - from;
        final BakedQuad above = clip(quad, axis, low, true);
        return above == null ? null : clip(above, axis, high, false);
    }

    /** The part of {@code quad} with coordinate {@code axis} at least ({@code keepAbove}) or at most {@code value}. */
    private static @Nullable BakedQuad clip(final BakedQuad quad, final int axis, final float value, final boolean keepAbove) {
        final int[] vertices = quad.getVertices();
        final float[] along = new float[4];
        final boolean[] inside = new boolean[4];
        boolean all = true;
        boolean none = true;
        for (int v = 0; v < 4; v++) {
            along[v] = coord(vertices, v, axis);
            inside[v] = keepAbove ? along[v] >= value - EPS : along[v] <= value + EPS;
            all &= inside[v];
            none &= !inside[v];
        }
        if (all) {
            return quad;
        }
        if (none) {
            return null;
        }
        final List<int[]> kept = new ArrayList<>(5);
        for (int v = 0; v < 4; v++) {
            final int next = (v + 1) % 4;
            if (inside[v]) {
                kept.add(Arrays.copyOfRange(vertices, v * STRIDE, v * STRIDE + STRIDE));
            }
            if (inside[v] != inside[next]) {
                final float t = (value - along[v]) / (along[next] - along[v]);
                final int[] vertex = Arrays.copyOfRange(vertices, v * STRIDE, v * STRIDE + STRIDE);
                for (final int i : new int[]{0, 1, 2, 4, 5}) { // position, texture coordinates
                    final float x = Float.intBitsToFloat(vertices[v * STRIDE + i]);
                    final float y = Float.intBitsToFloat(vertices[next * STRIDE + i]);
                    vertex[i] = Float.floatToRawIntBits(x + (y - x) * t);
                }
                vertex[axis] = Float.floatToRawIntBits(value);
                kept.add(vertex);
            }
        }
        if (kept.size() < 3 || kept.size() > 4) {
            return null;
        }
        while (kept.size() < 4) {
            kept.add(kept.get(kept.size() - 1));
        }
        final int[] clipped = new int[STRIDE * 4];
        for (int v = 0; v < 4; v++) {
            System.arraycopy(kept.get(v), 0, clipped, v * STRIDE, STRIDE);
        }
        return new BakedQuad(clipped, quad.getTintIndex(), quad.getDirection(), quad.getSprite(), quad.isShade(), quad.hasAmbientOcclusion());
    }

    private static float coord(final int[] vertices, final int vertex, final int axis) {
        return Float.intBitsToFloat(vertices[vertex * STRIDE + axis]);
    }

    private static void set(final int[] vertices, final int vertex, final int axis, final float value) {
        vertices[vertex * STRIDE + axis] = Float.floatToRawIntBits(value);
    }
}
