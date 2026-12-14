/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorRidingHandler;
import iprevamped.api.IPPortalLinkAPI;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.compat.IPPortalLinks;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.Map;

/**
 * Riding a chain conveyor's chain through a portal (`MixinChainConveyorRidingHandler_Portals`). Create keeps the wheel
 * being ridden by its position and looks it up in the player's world; past the plane the player is in the other world
 * (Immersive Portals moves them through as they are pulled along). Here the ridden wheel's world is kept beside
 * Create's state, Create's lookups of the wheel go to that world, the point the player is pulled to is seen through the
 * portal when the player is on its other side, the hand-over at the end of a chain through a portal goes to the far
 * wheel, and the riding packet names a wheel of the player's own world (the server looks it up there).
 */
public final class IPCreateChainRiding {
    /** The world of {@code ChainConveyorRidingHandler.ridingChainConveyor}. */
    @Nullable
    private static ResourceKey<Level> ridingLevel;
    /** At the head of {@code updateTargetPosition}: the wheel and chain ridden then (a reversal hands over by offset). */
    @Nullable
    private static BlockPos wheelBefore;
    @Nullable
    private static BlockPos connectionBefore;

    private IPCreateChainRiding() {
    }

    public static void onEmbark() {
        final Minecraft mc = Minecraft.getInstance();
        ridingLevel = mc.level == null ? null : mc.level.dimension();
    }

    /** After Create's embark: a ride started off a far strand's piece starts on the far wheel's strand, in its world. */
    public static void onEmbarked(final BlockPos lift, @Nullable final BlockPos connection) {
        if (!(com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorInteractionHandler.selectedShape instanceof final IPChainFarStrandShape far)
                || connection == null || !connection.equals(far.connection()) || !lift.equals(
                com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorInteractionHandler.selectedLift)) {
            return;
        }
        final Level world = ClientWorldLoader.getOptionalWorld(far.farDimension);
        if (world == null || !(world.getBlockEntity(far.farWheel) instanceof final ChainConveyorBlockEntity farWheel)) {
            return;
        }
        ChainConveyorRidingHandler.ridingChainConveyor = far.farWheel;
        ChainConveyorRidingHandler.ridingConnection = far.farConnection;
        ChainConveyorRidingHandler.flipped = farWheel.getSpeed() < 0;
        ridingLevel = far.farDimension;
    }

    @Nullable
    private static Level ridingWorld() {
        final Minecraft mc = Minecraft.getInstance();
        if (ridingLevel == null || mc.level == null || mc.level.dimension() == ridingLevel) {
            return mc.level;
        }
        return ClientWorldLoader.getOptionalWorld(ridingLevel);
    }

    @Nullable
    private static ChainConveyorBlockEntity riddenWheel() {
        final Level world = ridingWorld();
        final BlockPos pos = ChainConveyorRidingHandler.ridingChainConveyor;
        return world != null && pos != null && world.getBlockEntity(pos) instanceof final ChainConveyorBlockEntity wheel ? wheel : null;
    }

    /**
     * Create's lookup of a block entity while riding ({@code mc.level.getBlockEntity(pos)}): the ridden wheel in its
     * own world; the next wheel at the end of a chain through a portal (the far wheel, whose world becomes the ridden
     * one); anything else as Create asked. Null for "as Create asked".
     */
    @Nullable
    public static BlockEntity lookup(final BlockPos pos) {
        final BlockPos ridden = ChainConveyorRidingHandler.ridingChainConveyor;
        if (ridden == null) {
            return null;
        }
        final ChainConveyorBlockEntity wheel = riddenWheel();
        if (pos.equals(ridden)) {
            return wheel;
        }
        final BlockPos connection = ChainConveyorRidingHandler.ridingConnection;
        if (wheel != null && connection != null && pos.equals(ridden.offset(connection))) {
            final IPPortalLinkAPI.PortalTarget target = IPCreateChainPortals.links(wheel).get(connection);
            if (target != null) {
                final IPPortalLinks.Linked far = IPPortalLinks.link(wheel.getLevel(), wheel.getBlockPos(), target);
                if (far != null && far.level().getBlockEntity(far.pos()) instanceof final ChainConveyorBlockEntity farWheel) {
                    ridingLevel = far.level().dimension();
                    return farWheel;
                }
            }
        }
        return null;
    }

    /** Whether {@link #lookup} has an answer for {@code pos} (the ridden wheel in another world, or a far wheel). */
    public static boolean redirects(final BlockPos pos) {
        final Minecraft mc = Minecraft.getInstance();
        final BlockPos ridden = ChainConveyorRidingHandler.ridingChainConveyor;
        if (ridden == null) {
            return false;
        }
        if (pos.equals(ridden)) {
            return ridingLevel != null && mc.level != null && mc.level.dimension() != ridingLevel;
        }
        final ChainConveyorBlockEntity wheel = riddenWheel();
        final BlockPos connection = ChainConveyorRidingHandler.ridingConnection;
        return wheel != null && connection != null && pos.equals(ridden.offset(connection))
                && IPCreateChainPortals.links(wheel).containsKey(connection);
    }

    public static void beforeUpdate() {
        wheelBefore = ChainConveyorRidingHandler.ridingChainConveyor;
        connectionBefore = ChainConveyorRidingHandler.ridingConnection;
    }

    /** A reversal on a chain through a portal: Create hands the rider to the other wheel by offset, here the far wheel. */
    public static void afterUpdate() {
        final BlockPos before = wheelBefore;
        final BlockPos connection = connectionBefore;
        wheelBefore = null;
        connectionBefore = null;
        if (before == null || connection == null || !before.offset(connection).equals(ChainConveyorRidingHandler.ridingChainConveyor)
                || !connection.multiply(-1).equals(ChainConveyorRidingHandler.ridingConnection)) {
            return;
        }
        final Level world = ridingWorld();
        if (world == null || !(world.getBlockEntity(before) instanceof final ChainConveyorBlockEntity wheel)) {
            return;
        }
        final IPPortalLinkAPI.PortalTarget target = IPCreateChainPortals.links(wheel).get(connection);
        if (target != null) {
            ChainConveyorRidingHandler.ridingChainConveyor = target.pos();
            ridingLevel = target.dimension();
        }
    }

    /**
     * The point the rider is pulled to (in the ridden wheel's frame: its ship's plot, or the world), where the player
     * sees it: through the ridden wheel's portal when the player is on its other side (in another world, or past a
     * portal within one), whichever is nearest the player. A point in a ship's plot is left there: Create's own pull
     * (with Sable's redirect) maps it out of the plot.
     */
    public static Vec3 toPlayer(final Vec3 target) {
        final Minecraft mc = Minecraft.getInstance();
        final ChainConveyorBlockEntity wheel = riddenWheel();
        if (mc.player == null || wheel == null || IPCreateChainPortals.links(wheel).isEmpty()) {
            return target;
        }
        final Level playerLevel = mc.player.level();
        final Vec3 player = mc.player.position();
        final boolean sameWorld = wheel.getLevel() == playerLevel;
        Vec3 best = sameWorld ? target : null;
        double bestDistance = sameWorld ? IPPortalLinks.inWorld(playerLevel, target).distanceToSqr(player) : Double.POSITIVE_INFINITY;
        for (final Map.Entry<BlockPos, IPPortalLinkAPI.PortalTarget> link : IPCreateChainPortals.links(wheel).entrySet()) {
            if (link.getValue().dimension() != playerLevel.dimension()) {
                continue;
            }
            final Portal portal = IPPortalLinks.find(wheel.getLevel(), link.getValue().portal());
            final IPPortalLinks.Framed framed = portal == null ? null : IPPortalLinks.framed(portal);
            if (framed == null) {
                continue;
            }
            final Vec3 seen = framed.toFar(target);
            final double distance = IPPortalLinks.inWorld(playerLevel, seen).distanceToSqr(player);
            if (distance < bestDistance) {
                best = seen;
                bestDistance = distance;
            }
        }
        return best == null ? target : best;
    }

    /**
     * The wheel the riding packet names: the server looks it up in the player's world, near the player. The ridden
     * wheel, or the wheel it is joined to through a portal in the player's world, whichever is nearest.
     */
    public static BlockPos packetWheel(final BlockPos ridden) {
        final Minecraft mc = Minecraft.getInstance();
        final ChainConveyorBlockEntity wheel = riddenWheel();
        if (mc.player == null || wheel == null || !ridden.equals(wheel.getBlockPos())) {
            return ridden;
        }
        final Vec3 player = mc.player.position();
        final Level playerLevel = mc.player.level();
        BlockPos best = wheel.getLevel() == playerLevel ? ridden : null;
        for (final IPPortalLinkAPI.PortalTarget link : IPCreateChainPortals.links(wheel).values()) {
            if (link.dimension() == playerLevel.dimension() && (best == null
                    || IPPortalLinks.inWorld(playerLevel, Vec3.atCenterOf(link.pos())).distanceToSqr(player)
                    < IPPortalLinks.inWorld(playerLevel, Vec3.atCenterOf(best)).distanceToSqr(player))) {
                best = link.pos();
            }
        }
        return best == null ? ridden : best;
    }
}
