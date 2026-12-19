/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorPackage;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import iprevamped.api.IPPortalLinkAPI;
import net.createmod.catnip.animation.AnimationTickHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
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
    public static void drawPackages(final ChainConveyorBlockEntity wheel, final PoseStack ms, final MultiBufferSource buffer, final int overlay,
                                    final BoxRenderer renderBox) {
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
                        draw(wheel, wheel, UnaryOperator.identity(), portal, box, ms, buffer, overlay, partialTicks, renderBox);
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
                        draw(wheel, farWheel, far.framed()::toNear, portal, box, ms, buffer, overlay, partialTicks, renderBox);
                    }
                }
            }
        }
    }

    /** Create's {@code ChainConveyorRenderer.renderBox} (`MixinChainConveyorRenderer_Portals`). */
    @FunctionalInterface
    public interface BoxRenderer {
        void render(ChainConveyorBlockEntity owner, PoseStack ms, MultiBufferSource buffer, int overlay, BlockPos pos,
                    ChainConveyorPackage box, float partialTicks);
    }

    /** Where Create's light lookups for the package being drawn go: the world it is seen in, the block moved by {@code shift}. */
    public record SeenAt(Level level, BlockPos shift) {
    }

    @Nullable
    private static SeenAt seenAt;

    /** While a far wheel's package is drawn here: where its light is read (null otherwise). Render thread only. */
    @Nullable
    public static SeenAt seenAt() {
        return seenAt;
    }

    /**
     * One package, drawn by Create's own {@code renderBox} (so other mods' additions to it are drawn too: fluids in Create
     * Factory Logistics' jars, its composite packages) for {@code owner}, in a pose moved from {@code owner}'s frame to
     * {@code wheel}'s ({@code toHere}: the portals chains pass through only translate, {@code IPPortalLinks.mapsBlocks}),
     * cut at {@code portal}'s plane on {@code wheel}'s side, its light read where it is seen.
     */
    private static void draw(final ChainConveyorBlockEntity wheel, final ChainConveyorBlockEntity owner, final UnaryOperator<Vec3> toHere,
                             final IPPortalLinks.Framed portal, final ChainConveyorPackage box, final PoseStack ms, final MultiBufferSource buffer,
                             final int overlay, final float partialTicks, final BoxRenderer renderBox) {
        // the plane in the space the vertices come out in: this block's pose
        final BlockPos pos = wheel.getBlockPos();
        final Vec3 keep = keptNormal(portal, wheel);
        final Vec3 local = portal.planePoint().subtract(Vec3.atLowerCornerOf(pos));
        final Vector3f point = ms.last().pose().transformPosition(new Vector3f((float) local.x, (float) local.y, (float) local.z));
        final Vector3f normal = ms.last().normal().transform(new Vector3f((float) keep.x, (float) keep.y, (float) keep.z));
        final IPPlaneClipBuffers cut = new IPPlaneClipBuffers(buffer, point, normal);

        final Vec3 shift = owner == wheel ? Vec3.ZERO : toHere.apply(Vec3.atLowerCornerOf(owner.getBlockPos())).subtract(Vec3.atLowerCornerOf(pos));
        ms.pushPose();
        ms.translate(shift.x, shift.y, shift.z);
        seenAt = owner == wheel ? null : new SeenAt(wheel.getLevel(), BlockPos.containing(shift.add(0.5, 0.5, 0.5)).offset(pos.subtract(owner.getBlockPos())));
        try {
            renderBox.render(owner, ms, cut, overlay, owner.getBlockPos(), box, partialTicks);
        } finally {
            seenAt = null;
            ms.popPose();
        }
        cut.finish();
    }
}
