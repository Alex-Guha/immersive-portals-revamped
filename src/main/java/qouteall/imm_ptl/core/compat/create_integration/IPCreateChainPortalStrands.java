/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorRenderer;
import dev.engine_room.flywheel.lib.transform.PoseTransformStack;
import dev.engine_room.flywheel.lib.transform.TransformStack;
import iprevamped.api.IPPortalLinkAPI;
import net.createmod.catnip.animation.AnimationTickHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.IPPortalLinks;
import qouteall.imm_ptl.core.portal.Portal;

import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorShape;

import java.util.List;
import java.util.Map;

/**
 * Chain conveyor strands through a portal, drawn by each wheel in its own world (`MixinChainConveyorRenderer_Portals`):
 * its own strand up to the plane, and the far wheel's strand (the other side of the same chain) from the plane back to
 * it, its texture going on where the far world's part leaves off. Each world then has both strands on its side of the
 * plane and nothing behind it; the portal's view shows the rest.
 */
public final class IPCreateChainPortalStrands {
    private static final double MIP_DISTANCE = 48;

    private IPCreateChainPortalStrands() {
    }

    /** The portal a strand of {@code wheel} with these stats goes through, in frames; null for a strand in one level. */
    @Nullable
    public static IPPortalLinks.Framed portalOf(final ChainConveyorBlockEntity wheel, final ChainConveyorBlockEntity.ConnectionStats stats) {
        final Map<BlockPos, IPPortalLinkAPI.PortalTarget> links = IPCreateChainPortals.links(wheel);
        if (links.isEmpty() || wheel.getLevel() == null) {
            return null;
        }
        wheel.prepareStats();
        for (final Map.Entry<BlockPos, ChainConveyorBlockEntity.ConnectionStats> entry : wheel.connectionStats.entrySet()) {
            if (entry.getValue() == stats) {
                final IPPortalLinkAPI.PortalTarget target = links.get(entry.getKey());
                final Portal portal = target == null ? null : IPPortalLinks.find(wheel.getLevel(), target.portal());
                return portal == null ? null : IPPortalLinks.framed(portal);
            }
        }
        return null;
    }

    /** The length of a strand through {@code portal} on this side: up to the plane. */
    public static float ownLength(final IPPortalLinks.Framed portal, final ChainConveyorBlockEntity.ConnectionStats stats, final float length) {
        final double t = portal.crossing(stats.start(), stats.end());
        return Double.isNaN(t) ? length : (float) (length * t);
    }

    /** The far wheels' strands of {@code wheel}'s chains through portals, on this side of their planes. */
    public static void drawFarStrands(final ChainConveyorBlockEntity wheel, final PoseStack ms, final MultiBufferSource buffer) {
        final Level level = wheel.getLevel();
        if (level == null) {
            return;
        }
        for (final Map.Entry<BlockPos, IPPortalLinkAPI.PortalTarget> link : IPCreateChainPortals.links(wheel).entrySet()) {
            final IPPortalLinks.Linked far = IPPortalLinks.link(level, wheel.getBlockPos(), link.getValue());
            if (far == null || !(far.level().getBlockEntity(far.pos()) instanceof final ChainConveyorBlockEntity farWheel)) {
                continue;
            }
            final ChainConveyorBlockEntity.ConnectionStats farStats = statsOf(farWheel, link.getKey().multiply(-1));
            if (farStats == null) {
                continue;
            }
            // the far strand seen back through the portal: in this level, from near the far wheel's image to this wheel
            final Vec3 start = far.framed().toNear(farStats.start());
            final Vec3 end = far.framed().toNear(farStats.end());
            final double t = far.framed().crossing(start, end);
            if (Double.isNaN(t)) {
                continue;
            }
            final Vec3 from = start.lerp(end, t);
            final float length = (float) (farStats.chainLength() * (1 - t));
            final float animation = animation(far.level(), farWheel.getSpeed()) + (float) (farStats.chainLength() * t);
            draw(wheel, ms, buffer, from, end, length, animation, link.getKey());
        }
    }

    /** The far wheels' strands of {@code wheel} on this side of their planes, as pick shapes (IPChainFarStrandShape). */
    public static void addFarStrandShapes(final ChainConveyorBlockEntity wheel, final List<ChainConveyorShape> shapes) {
        final Level level = wheel.getLevel();
        if (level == null) {
            return;
        }
        final Vec3 corner = Vec3.atLowerCornerOf(wheel.getBlockPos());
        for (final Map.Entry<BlockPos, IPPortalLinkAPI.PortalTarget> link : IPCreateChainPortals.links(wheel).entrySet()) {
            final IPPortalLinks.Linked far = IPPortalLinks.link(level, wheel.getBlockPos(), link.getValue());
            if (far == null || !(far.level().getBlockEntity(far.pos()) instanceof final ChainConveyorBlockEntity farWheel)) {
                continue;
            }
            final ChainConveyorBlockEntity.ConnectionStats farStats = statsOf(farWheel, link.getKey().multiply(-1));
            if (farStats == null) {
                continue;
            }
            final Vec3 start = far.framed().toNear(farStats.start());
            final Vec3 end = far.framed().toNear(farStats.end());
            final double t = far.framed().crossing(start, end);
            if (!Double.isNaN(t)) {
                shapes.add(new IPChainFarStrandShape(link.getKey(), start.lerp(end, t).subtract(corner), end.subtract(corner),
                        far.level().dimension(), far.pos(), link.getKey().multiply(-1), (float) (farStats.chainLength() * t)));
            }
        }
    }

    /** A wheel's strand stats for {@code connection}: Create works them out on first use (a wheel just loaded has none). */
    @Nullable
    static ChainConveyorBlockEntity.ConnectionStats statsOf(final ChainConveyorBlockEntity wheel, final BlockPos connection) {
        wheel.prepareStats();
        return wheel.connectionStats == null ? null : wheel.connectionStats.get(connection);
    }

    private static float animation(final Level level, final float speed) {
        float time = AnimationTickHolder.getRenderTime(level) / (360.0F / Math.abs(speed));
        time %= 1.0F;
        if (time < 0) {
            time++;
        }
        return time - 0.5F;
    }

    /** One strand from {@code from} towards {@code to}, {@code length} long, as Create draws one from its start. */
    private static void draw(final ChainConveyorBlockEntity wheel, final PoseStack ms, final MultiBufferSource buffer, final Vec3 from,
                             final Vec3 to, final float length, final float animation, final BlockPos connection) {
        final Level level = wheel.getLevel();
        final BlockPos tilePos = wheel.getBlockPos();
        final Vec3 diff = to.subtract(from);
        final double yaw = Mth.RAD_TO_DEG * Mth.atan2(diff.x, diff.z);
        final double pitch = Mth.RAD_TO_DEG * Mth.atan2(diff.y, diff.multiply(1, 0, 1).length());
        ms.pushPose();
        final PoseTransformStack chain = TransformStack.of(ms);
        chain.center();
        chain.translate(from.subtract(Vec3.atCenterOf(tilePos)));
        chain.rotateYDegrees((float) yaw);
        chain.rotateXDegrees(90.0F - (float) pitch);
        chain.rotateYDegrees(45.0F);
        chain.translate(0.0F, 0.5F, 0.0F);
        chain.uncenter();
        final int light = LightTexture.pack(level.getBrightness(LightLayer.BLOCK, tilePos), level.getBrightness(LightLayer.SKY, tilePos));
        final boolean lod = Minecraft.getInstance().level == level && !Minecraft.getInstance().getBlockEntityRenderDispatcher().camera
                .getPosition().closerThan(IPPortalLinks.inWorld(level,
                Vec3.atCenterOf(tilePos).add(connection.getX() / 2.0, connection.getY() / 2.0, connection.getZ() / 2.0)), MIP_DISTANCE);
        ChainConveyorRenderer.renderChain(ms, buffer, animation, length, light, light, lod);
        ms.popPose();
    }
}
