/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleRender;

import java.util.ArrayList;
import java.util.List;

/**
 * Drawing ships that straddle portals or are seen through them. Client only. Requires Sable.
 * <p>
 * We draw a ship more than once per frame: in its own world, as its far half in the destination of each portal it
 * straddles, and inside a portal's view when it is in front of the portal. In the draws other than the first, the ship
 * is <em>projected</em>: {@code Minecraft.getInstance().level} is the world being drawn, not the ship's, and the ship's
 * {@code renderPose()} is its pose mapped into that world. So for anything on the ship, read the block's own level
 * ({@code blockEntity.getLevel()}), never {@code Minecraft.level}, and take positions in the ship's own world from
 * {@link #realPose}.
 * <p>
 * Ordinary block entity renderers and Flywheel visuals are cut at the portal plane for you: what a block entity renderer
 * draws into the {@code MultiBufferSource} it is given in {@code render}. The helpers below are for the rest: parts drawn
 * outside that buffer source ({@link #clipped}), drawn at once with a shader of your own ({@link #clipPlanes}), or that
 * should only show whole or not at all ({@link #isDrawn(BlockEntity)}). Every answer is for the draw happening now: ask
 * during it, each time.
 */
public final class IPStraddleRenderAPI {
    private IPStraddleRenderAPI() {
    }

    /** Without Sable no ship exists: the calls a mod may make without it answer as for a world with no ships. */
    private static final boolean SABLE = net.neoforged.fml.ModList.get().isLoaded("sable");

    /**
     * @return whether {@code ship} is being drawn now in a world other than its own: as the far half of a portal it
     * straddles, or inside a portal's view. While it is, {@code renderPose()} is the pose in the world being drawn.
     */
    public static boolean isProjected(final ClientSubLevel ship) {
        return IPStraddleRender.overridePose(ship) != null;
    }

    /**
     * @return the pose {@code ship} has in its own world as drawn this frame, also while it is {@linkplain #isProjected
     * projected}; otherwise its {@code renderPose()}
     */
    public static Pose3dc realPose(final ClientSubLevel ship) {
        return IPStraddleRender.realRenderPose(ship);
    }

    /**
     * @return false when nothing of {@code ship} can be seen in the draw happening now (in some portal views only a sliver
     * along the portal would be left of it): skip drawing it at all
     */
    public static boolean isDrawn(final ClientSubLevel ship) {
        return !IPStraddleRender.rejectsInPortalPass(ship);
    }

    /**
     * @return whether {@code blockEntity} is drawn in the draw happening now, judged by its block's centre: false when it
     * is on a straddling ship and its centre is past the cut, or on the hidden side of the portal in a portal view. For
     * parts that should show whole or not at all
     */
    public static boolean isDrawn(final BlockEntity blockEntity) {
        return !SABLE || IPStraddleRender.keepsByCentre(blockEntity);
    }

    /**
     * @return {@code source} with what goes through it clipped on the CPU at the cut of {@code blockEntity}'s straddling
     * ship and, for a block on a ship in a portal view, at the portal: for a renderer drawing into a buffer source other than the one {@code render} was
     * given. {@code poseStack} is the block entity's (its block's corner at the origin); returns {@code source} itself
     * when nothing is cut
     */
    public static MultiBufferSource clipped(final BlockEntity blockEntity, final PoseStack poseStack, final MultiBufferSource source) {
        return SABLE ? IPStraddleRender.clippingSource(blockEntity, poseStack, source, true, true) : source;
    }

    /**
     * The planes to cut {@code blockEntity}'s own drawing at, for one drawn at once with its own shader (neither the
     * buffer source cut nor the portal view's clip reaches that): its straddling ship's cut, and in a portal view the
     * portal's plane for a block on a ship. In {@code poseStack}'s drawing space, where {@code poseStack.last().pose()}
     * puts the block's vertices: pass them to your shader as clip planes, or clip on the CPU.
     *
     * @return 0 to 2 planes; empty when nothing is cut
     */
    public static List<ClipPlane> clipPlanes(final BlockEntity blockEntity, final PoseStack poseStack) {
        if (!SABLE) {
            return List.of();
        }
        final List<org.joml.Vector3f[]> planes = IPStraddleRender.immediateClipPlanes(blockEntity, poseStack);
        final List<ClipPlane> result = new ArrayList<>(planes.size());
        for (final org.joml.Vector3f[] plane : planes) {
            result.add(new ClipPlane(new Vec3(plane[1].x, plane[1].y, plane[1].z), new Vec3(plane[0].x, plane[0].y, plane[0].z)));
        }
        return result;
    }

    /**
     * A clip plane: points {@code p} with {@code normal . (p - point) >= 0} are kept. {@code normal} has length 1. A
     * record mods read and never construct.
     */
    public record ClipPlane(Vec3 point, Vec3 normal) {
        /** @return the signed distance of {@code p} from this plane, positive on the kept side */
        public double distance(final Vec3 p) {
            return this.normal.dot(p.subtract(this.point));
        }

        public boolean keeps(final Vec3 p) {
            return this.distance(p) >= 0.0;
        }
    }
}
