/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.AllPartialModels;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorPackage;
import com.simibubi.create.content.logistics.box.PackageItem;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import iprevamped.api.IPPortalLinkAPI;
import net.createmod.catnip.animation.AnimationTickHolder;
import net.createmod.catnip.math.AngleHelper;
import net.createmod.catnip.math.VecHelper;
import net.createmod.catnip.render.CachedBuffers;
import net.createmod.catnip.render.SuperByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import qouteall.imm_ptl.core.compat.IPPortalLinks;
import qouteall.imm_ptl.core.compat.mixin_create.IPChainConveyorPackagesAccessor;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Packages on a chain conveyor's chain through a portal (`MixinChainConveyorRenderer_Portals`,
 * `MixinChainConveyorVisual_Portals`). Create draws a wheel's packages until they come near the plane; from there each
 * world draws them itself, cut at the plane on its own side: its own wheel's packages until they are through, and the
 * far wheel's packages coming its way, seen back through the portal, from when they reach the plane until they arrive.
 * The two halves meet at the plane, and nothing of a package shows behind the portal.
 * <p>
 * Also ({@link #tickElsewhere}): with Flywheel on, Create swings packages only from the visuals of the player's own
 * world, and draws none that has not swung yet: in a world seen through a portal they stood still, or were not drawn.
 */
public final class IPCreateChainPortalPackages {
    /** From how far before the plane (a package's hook) packages are drawn here, cut: a package and its swing. */
    private static final double NEAR = 0.75;

    private IPCreateChainPortalPackages() {
    }

    /** With Flywheel on, a chain conveyor in a world other than the player's: its packages swing all the same. */
    public static void tickElsewhere(final ChainConveyorBlockEntity wheel) {
        final Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.level() != wheel.getLevel() && VisualizationManager.supportsVisualization(wheel.getLevel())) {
            wheel.tickBoxVisuals(); // once per tick at most (Create's own check)
        }
    }

    /** Whether {@code box}, one of {@code wheel}'s packages, is drawn by us (near or past a portal's plane), not by Create. */
    public static boolean ours(final ChainConveyorBlockEntity wheel, final ChainConveyorPackage box) {
        final Map<BlockPos, IPPortalLinkAPI.PortalTarget> links = IPCreateChainPortals.links(wheel);
        if (links.isEmpty() || box.worldPosition == null || wheel.getLevel() == null) {
            return false;
        }
        final Map<BlockPos, List<ChainConveyorPackage>> travelling = ((IPChainConveyorPackagesAccessor) wheel).ip_travellingPackages();
        for (final Map.Entry<BlockPos, IPPortalLinkAPI.PortalTarget> link : links.entrySet()) {
            final List<ChainConveyorPackage> boxes = travelling.get(link.getKey());
            if (boxes != null && boxes.contains(box)) {
                final Portal portal = IPPortalLinks.find(wheel.getLevel(), link.getValue().portal());
                final IPPortalLinks.Framed framed = portal == null ? null : IPPortalLinks.framed(portal);
                return framed != null && pastPlane(framed, wheel, box.worldPosition) >= -NEAR;
            }
        }
        return false;
    }

    /**
     * How far {@code pos} (in the wheel's frame: its ship's plot, or the world) is past {@code portal}'s plane, seen from
     * {@code wheel}'s side (negative on its side).
     */
    private static double pastPlane(final IPPortalLinks.Framed portal, final ChainConveyorBlockEntity wheel, final Vec3 pos) {
        return -pos.subtract(portal.planePoint()).dot(keptNormal(portal, wheel));
    }

    /** The portal's normal turned towards {@code wheel}'s side. */
    private static Vec3 keptNormal(final IPPortalLinks.Framed portal, final ChainConveyorBlockEntity wheel) {
        final Vec3 normal = portal.planeNormal();
        return Vec3.atCenterOf(wheel.getBlockPos()).subtract(portal.planePoint()).dot(normal) < 0 ? normal.reverse() : normal;
    }

    /** The packages of {@code wheel}'s chains through portals that are near the plane or through it, on this side. */
    public static void drawPackages(final ChainConveyorBlockEntity wheel, final PoseStack ms, final MultiBufferSource buffer) {
        final Level level = wheel.getLevel();
        if (level == null || IPCreateChainPortals.links(wheel).isEmpty()) {
            return;
        }
        final float partialTicks = AnimationTickHolder.getPartialTicks(level);
        for (final Map.Entry<BlockPos, IPPortalLinkAPI.PortalTarget> link : IPCreateChainPortals.links(wheel).entrySet()) {
            final Portal found = IPPortalLinks.find(level, link.getValue().portal());
            final IPPortalLinks.Framed portal = found == null ? null : IPPortalLinks.framed(found);
            if (portal == null) {
                continue;
            }
            // this wheel's own, from near the plane until through it
            final List<ChainConveyorPackage> own = ((IPChainConveyorPackagesAccessor) wheel).ip_travellingPackages().get(link.getKey());
            if (own != null) {
                for (final ChainConveyorPackage box : own) {
                    final double past = box.worldPosition == null ? Double.NaN : pastPlane(portal, wheel, box.worldPosition);
                    if (past >= -NEAR && past < NEAR) {
                        draw(wheel, wheel, level, UnaryOperator.identity(), portal, box, ms, buffer, partialTicks);
                    }
                }
            }
            // the far wheel's coming this way, seen back through the portal, from the plane on
            final IPPortalLinks.Linked far = IPPortalLinks.link(level, wheel.getBlockPos(), link.getValue());
            if (far == null || !(far.level().getBlockEntity(far.pos()) instanceof final ChainConveyorBlockEntity farWheel)) {
                continue;
            }
            final List<ChainConveyorPackage> coming = ((IPChainConveyorPackagesAccessor) farWheel).ip_travellingPackages()
                    .get(link.getKey().multiply(-1));
            if (coming != null) {
                for (final ChainConveyorPackage box : coming) {
                    if (box.worldPosition != null && pastPlane(portal, wheel, far.framed().toNear(box.worldPosition)) < NEAR) {
                        draw(wheel, farWheel, far.level(), far.framed()::toNear, portal, box, ms, buffer, partialTicks);
                    }
                }
            }
        }
    }

    /**
     * One package as Create's {@code ChainConveyorRenderer.renderBox} draws one, its positions taken through {@code toHere}
     * (from {@code owner}'s level to {@code wheel}'s), cut at {@code portal}'s plane on {@code wheel}'s side.
     */
    private static void draw(final ChainConveyorBlockEntity wheel, final ChainConveyorBlockEntity owner, final Level ownerLevel,
                             final UnaryOperator<Vec3> toHere, final IPPortalLinks.Framed portal, final ChainConveyorPackage box, final PoseStack ms,
                             final MultiBufferSource buffer, final float partialTicks) {
        if (box.item == null || box.item.isEmpty()) {
            return;
        }
        final ChainConveyorPackage.ChainConveyorPackagePhysicsData physics = box.physicsData(ownerLevel);
        final Vec3 position;
        final Vec3 target;
        final float yaw;
        if (physics.prevPos != null && physics.pos != null && physics.prevTargetPos != null && physics.targetPos != null) {
            position = toHere.apply(physics.prevPos.lerp(physics.pos, partialTicks));
            target = toHere.apply(physics.prevTargetPos.lerp(physics.targetPos, partialTicks));
            yaw = AngleHelper.angleLerp(partialTicks, physics.prevYaw, physics.yaw);
        } else {
            target = toHere.apply(box.worldPosition.subtract(0, 0.5625, 0));
            position = target;
            yaw = box.yaw;
        }
        final ResourceLocation key = BuiltInRegistries.ITEM.getKey(box.item.getItem());
        final PartialModel rigModel = AllPartialModels.PACKAGE_RIGGING.get(key);
        final PartialModel boxModel = AllPartialModels.PACKAGES.get(key);
        if (key == BuiltInRegistries.ITEM.getDefaultKey() || rigModel == null || boxModel == null) {
            return;
        }
        final BlockPos pos = wheel.getBlockPos();
        final Level level = wheel.getLevel();
        final BlockPos containing = BlockPos.containing(position);
        final int light = LightTexture.pack(level.getBrightness(LightLayer.BLOCK, containing), level.getBrightness(LightLayer.SKY, containing));
        final Vec3 offset = target.subtract(Vec3.atLowerCornerOf(pos));
        final Vec3 dangle = VecHelper.rotate(target.add(0, 0.5, 0).subtract(position), -yaw, Direction.Axis.Y);
        final float zRot = Mth.clamp(Mth.wrapDegrees((float) Mth.atan2(-dangle.x, dangle.y) * Mth.RAD_TO_DEG) / 2, -25, 25);
        final float xRot = Mth.clamp(Mth.wrapDegrees((float) Mth.atan2(dangle.z, dangle.y) * Mth.RAD_TO_DEG) / 2, -25, 25);

        // the plane in the space the vertices come out in: this block's pose
        final Vec3 keep = keptNormal(portal, wheel);
        final Vec3 local = portal.planePoint().subtract(Vec3.atLowerCornerOf(pos));
        final Vector3f point = ms.last().pose().transformPosition(new Vector3f((float) local.x, (float) local.y, (float) local.z));
        final Vector3f normal = ms.last().normal().transform(new Vector3f((float) keep.x, (float) keep.y, (float) keep.z));
        final IPPlaneClipConsumer cut = new IPPlaneClipConsumer(buffer.getBuffer(RenderType.cutoutMipped()), point, normal);

        for (final PartialModel model : new PartialModel[]{rigModel, boxModel}) {
            final SuperByteBuffer buf = CachedBuffers.partial(model, wheel.getBlockState());
            buf.translate(offset);
            buf.translate(0, 0.625F, 0);
            buf.rotateYDegrees(yaw);
            buf.rotateZDegrees(zRot);
            buf.rotateXDegrees(xRot);
            if (owner.reversed && model == rigModel) {
                buf.rotateYDegrees(180);
            }
            buf.uncenter();
            buf.translate(0, -PackageItem.getHookDistance(box.item) + 0.4375F, 0);
            buf.light(light).overlay(OverlayTexture.NO_OVERLAY).renderInto(ms, cut);
        }
        cut.finish();
    }
}
