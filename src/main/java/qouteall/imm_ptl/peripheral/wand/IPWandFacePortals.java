/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.peripheral.wand;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Wand portals drawn on a wall or floor. The wand's cursor snaps to block faces, so such a portal lies exactly in the
 * faces of the blocks behind it, and the portal's view and those faces are drawn at the same depth: they z-fight. The
 * portal is moved a hair off the faces, out of the blocks, as portal guns place theirs.
 */
public final class IPWandFacePortals {
    /**
     * How far [blocks] a side is moved off the faces: enough for the depth buffer to tell the two apart at the distances
     * a portal is seen from, too little for a player or a ship to notice (a ship resting on the blocks next to a
     * portal in a floor stays clear of the plane)
     */
    static final double OFFSET = 0.01;
    /** Samples per axis, at most (one per block of a side's width or height). */
    private static final int MAX_SAMPLES = 32;
    private static final double ON_FACE = 1.0e-4;

    private IPWandFacePortals() {
    }

    /**
     * @param leftBottom a corner of the side
     * @param axisW      the side's width (the vector from {@code leftBottom} along its bottom edge)
     * @param axisH      the side's height (from {@code leftBottom} along its left edge)
     * @return the shift that moves the side off the block faces it lies in, out of the blocks; zero when it does not
     * lie in block faces, or has blocks on both sides or neither
     */
    public static Vec3 offFaces(final ServerLevel level, final Vec3 leftBottom, final Vec3 axisW, final Vec3 axisH) {
        final Vec3 normal = axisW.cross(axisH).normalize();
        final Direction facing = Direction.getNearest(normal.x, normal.y, normal.z);
        if (Math.abs(normal.dot(Vec3.atLowerCornerOf(facing.getNormal()))) < 1.0 - 1.0e-6) {
            return Vec3.ZERO;
        }
        final double plane = leftBottom.get(facing.getAxis());
        if (Math.abs(plane - Math.rint(plane)) > ON_FACE) {
            return Vec3.ZERO;
        }
        final int samplesW = Math.max(1, Math.min(MAX_SAMPLES, (int) Math.ceil(axisW.length())));
        final int samplesH = Math.max(1, Math.min(MAX_SAMPLES, (int) Math.ceil(axisH.length())));
        int front = 0;
        int back = 0;
        for (int i = 0; i < samplesW; i++) {
            for (int j = 0; j < samplesH; j++) {
                final Vec3 point = leftBottom
                    .add(axisW.scale((i + 0.5) / samplesW))
                    .add(axisH.scale((j + 0.5) / samplesH));
                if (hasFaceAt(level, BlockPos.containing(point.add(normal.scale(0.5))), facing.getOpposite())) {
                    front++;
                }
                if (hasFaceAt(level, BlockPos.containing(point.subtract(normal.scale(0.5))), facing)) {
                    back++;
                }
            }
        }
        if (front == back) {
            return Vec3.ZERO;
        }
        return normal.scale(back > front ? OFFSET : -OFFSET);
    }

    /** @return whether the block at {@code pos} has a full face toward {@code face}, in a loaded chunk */
    private static boolean hasFaceAt(final ServerLevel level, final BlockPos pos, final Direction face) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        return level.getBlockState(pos).isFaceSturdy(level, pos, face);
    }
}
