/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.elevator.ElevatorColumn;
import com.simibubi.create.content.contraptions.elevator.ElevatorContraption;
import com.simibubi.create.content.contraptions.elevator.ElevatorPulleyBlockEntity;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.IntAttached;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.IPPortalLookup;
import qouteall.imm_ptl.core.compat.access.IPPortalAccess;
import qouteall.imm_ptl.core.compat.access.IPPortalAccessMessages;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalExtension;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Access rules for Create elevators through portals ({@link IPPortalAccess}): a car with a player aboard who may not
 * go into the dimension past a portal on its way does not leave for that floor. The call is refused as it is made
 * ({@code ElevatorColumn.target}), so the car stays at its floor, everyone still aboard, and they are told who keeps
 * it there, as a train stops in front of the portal ({@link IPCreateTrainAccess}) and a ship flies through the frame.
 * Refusing a rider mid-ride instead would carry them on in the car past the portal's plane, into the ground hidden
 * behind it. Asked: our rules (the portal's own where it can be found, a dimension stack's floor included) and
 * NeoForge's travel event, for every player seated in the car or standing in it. A car with nobody aboard goes where
 * it is called. A player who gets in once the car has left is caught on the way ({@link #guardRide}): the car turns
 * back to the nearest floor on its side of the portal before it gets there. Server only.
 */
public final class IPElevatorAccess {
    /** How far [blocks] from a seated rider's eye the portal they cross is looked for. */
    private static final double RIDER_REACH = 3.0;

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Above the car's box [blocks] a player still counts as standing in it. */
    private static final double STANDING_HEIGHT = 2.0;
    /** How far ahead of a moving car [blocks, plus two ticks of its motion] a plane its riders are kept out of turns it back. */
    private static final double RIDE_LOOKAHEAD = 2.0;
    /** How long [ticks] an answer for a rider of a moving car holds (NeoForge's travel event is not asked every tick). */
    private static final int RIDE_ASK_TICKS = 20;

    private record Asked(BlockPos pulley, UUID player, ResourceKey<Level> target) {
    }

    private record Answer(long tick, @Nullable Component refusal) {
    }

    /** Server thread only. */
    private static final Map<Asked, Answer> ASKED = new HashMap<>();
    /** Set while a car is sent back: the call is ours, past the gate. */
    private static boolean turningBack;

    private IPElevatorAccess() {
    }

    /**
     * While {@code car} moves: a plane of its shaft coming up within reach (or one the car already straddles) that a
     * rider is kept out of sends the car back to the nearest floor on this side of it, and the riders are told. A call
     * is checked as it is made ({@link #refusesTarget}), but a player can sit down in a car that has already left; this
     * catches them before the car takes them through. Every tick on the server, cheap until a plane is near.
     */
    static void guardRide(final ServerLevel level, final ElevatorPulleyBlockEntity pulley, final AbstractContraptionEntity car,
                          final ElevatorContraption contraption, final List<IPElevatorShaft> chain) {
        if (car.tickCount < 3) {
            return;
        }
        final double motion = car.getY() - car.yo;
        if (Math.abs(motion) < 1.0e-4) {
            return;
        }
        final boolean down = motion < 0;
        final double reach = RIDE_LOOKAHEAD + 2 * Math.abs(motion);
        final AABB box = car.getBoundingBox();
        for (int i = 0; i < chain.size(); i++) {
            final double plane = chain.get(i).planeY();
            final boolean ahead = down ? plane <= box.maxY && plane >= box.minY - reach : plane >= box.minY && plane <= box.maxY + reach;
            if (!ahead) {
                continue;
            }
            final ResourceKey<Level> target = down ? chain.get(i).farDim() : i == 0 ? level.dimension() : chain.get(i - 1).farDim();
            final List<ServerPlayer> aboard = aboard(level, pulley);
            final long now = level.getGameTime();
            for (final ServerPlayer player : aboard) {
                if (player.level().dimension().equals(target)) {
                    continue;
                }
                final Asked key = new Asked(pulley.getBlockPos().immutable(), player.getUUID(), target);
                Answer answer = ASKED.get(key);
                if (answer == null || !IPPortalAccess.within(now - answer.tick(), RIDE_ASK_TICKS)) {
                    final Portal portal = crossed(level.getServer(), chain.get(i).portalId(), down, target);
                    answer = new Answer(now, refusal(player, portal, target));
                    ASKED.put(key, answer);
                }
                if (answer.refusal() != null) {
                    turnBack(level, pulley, car, contraption, plane, down, player, aboard, target, answer.refusal());
                    return;
                }
            }
        }
        if (ASKED.size() > 64) {
            final long now = level.getGameTime();
            ASKED.values().removeIf(a -> !IPPortalAccess.within(now - a.tick(), RIDE_ASK_TICKS));
        }
    }

    /** Sends {@code car} to the floor nearest it whose stop keeps the whole car on its own side of {@code plane}. */
    private static void turnBack(final ServerLevel level, final ElevatorPulleyBlockEntity pulley, final AbstractContraptionEntity car,
                                 final ElevatorContraption contraption, final double plane, final boolean down, final ServerPlayer refused,
                                 final List<ServerPlayer> aboard, final ResourceKey<Level> target, final Component message) {
        final AABB box = car.getBoundingBox();
        final double below = box.minY - car.getY();
        final double above = box.maxY - car.getY();
        Integer best = null;
        for (final IntAttached<Couple<String>> floor : contraption.namesList) {
            final int y = floor.getFirst();
            final boolean thisSide = down ? y + below >= plane - 1.0e-3 : y + above <= plane + 1.0e-3;
            if (thisSide && (best == null || Math.abs(y - car.getY()) < Math.abs(best - car.getY()))) {
                best = y;
            }
        }
        final ElevatorColumn column = ElevatorColumn.get(level, contraption.getGlobalColumn());
        if (best == null || column == null || column.getTargetedYLevel() == best) {
            return;
        }
        LOGGER.info("[IPAccess] elevator {} in {} turns back to y {}: {} may not go to {}", pulley.getBlockPos().toShortString(),
            level.dimension().location(), best, refused.getName().getString(), target.location());
        IPPortalAccessMessages.tellVehicleRefused(refused, aboard, target, message, "immersive_portals_revamped.access.elevator_turned");
        turningBack = true;
        try {
            column.target(best);
        } finally {
            turningBack = false;
        }
    }

    /** Whether the call of {@code column} to {@code y} (in its own frame) must be refused (and the riders were told). */
    public static boolean refusesTarget(final ElevatorColumn column, final int y) {
        if (turningBack || IPElevatorPortals.isMirroring()) {
            return false; // a call already let through, passed on to the linked columns
        }
        final IPElevatorPortals.Link link = IPElevatorPortals.linkOf(column);
        if (link == null || !(link.pulleyLevel().getBlockEntity(link.pulley()) instanceof final ElevatorPulleyBlockEntity pulley)
            || pulley.movedContraption == null) {
            return false;
        }
        final List<IPElevatorShaft> chain = ((IPElevatorPulley) pulley).ip$chain();
        if (chain.isEmpty()) {
            return false;
        }
        // the target in the pulley's frame: this column's offset from the pulley's own column
        int dy = 0;
        for (final IPElevatorPortals.Member member : link.others()) {
            if (member.home()) {
                dy = member.dy();
            }
        }
        final double targetY = y + dy;
        final AbstractContraptionEntity car = pulley.movedContraption;
        final AABB box = car.getBoundingBox();
        final double delta = targetY - car.getY();
        if (Math.abs(delta) < 0.5) {
            return false;
        }
        final List<ServerPlayer> aboard = aboard(link.pulleyLevel(), pulley);
        if (aboard.isEmpty()) {
            return false;
        }
        final MinecraftServer server = link.pulleyLevel().getServer();
        for (int i = 0; i < chain.size(); i++) {
            final IPElevatorShaft shaft = chain.get(i);
            final double plane = shaft.planeY();
            final boolean down = delta < 0;
            // the planes the car's box sweeps through on its way: past one going down is the shaft's far side; going
            // up, the level on its near side
            final boolean crosses = down ? plane > box.minY + delta && plane < box.maxY : plane > box.minY && plane < box.maxY + delta;
            if (!crosses) {
                continue;
            }
            final ResourceKey<Level> target = down ? shaft.farDim() : i == 0 ? link.pulleyLevel().dimension() : chain.get(i - 1).farDim();
            final Portal portal = crossed(server, shaft.portalId(), down, target);
            for (final ServerPlayer player : aboard) {
                if (player.level().dimension().equals(target)) {
                    continue; // already there
                }
                final Component closed = refusal(player, portal, target);
                if (closed != null) {
                    LOGGER.info("[IPAccess] elevator {} in {} stays: {} may not go to {} (called to y {})", link.pulley().toShortString(),
                        link.pulleyLevel().dimension().location(), player.getName().getString(), target.location(), y);
                    IPPortalAccessMessages.tellVehicleRefused(player, aboard, target, closed,
                        "immersive_portals_revamped.access.elevator_refused");
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether {@code player}, seated in a car, may not be handed to its copy in {@code target} (they are told why). The
     * seated crossing is the rider's own crossing, made on their client and followed by the server, or by the server
     * alone: without this, a car turned back while partly through still handed a refused rider to the far copy.
     */
    static boolean refusesRider(final ServerPlayer player, final ResourceKey<Level> target) {
        // the rider is at the plane they cross: its portal, so rules about that kind of portal or stack side hold too
        final Portal portal = nearestInto(player, target);
        final Component closed = refusal(player, portal, target);
        if (closed == null) {
            return false;
        }
        IPPortalAccess.refused(player, target, portal, closed);
        return true;
    }

    /** The portal into {@code target} nearest {@code player}'s eye, within {@value #RIDER_REACH} blocks, or null. */
    @Nullable
    private static Portal nearestInto(final ServerPlayer player, final ResourceKey<Level> target) {
        final Vec3 eye = player.getEyePosition();
        Portal nearest = null;
        double best = Double.MAX_VALUE;
        for (final Portal portal : IPPortalLookup.touching(player.level(), new AABB(eye, eye).inflate(RIDER_REACH),
                p -> target.equals(p.getDestDim()))) {
            final double distance = portal.getDistanceToNearestPointInPortal(eye);
            if (distance < best) {
                best = distance;
                nearest = portal;
            }
        }
        return nearest;
    }

    @Nullable
    private static Component refusal(final ServerPlayer player, @Nullable final Portal portal, final ResourceKey<Level> target) {
        return IPPortalAccess.refusalAhead(player, portal, target);
    }

    /**
     * The portal a car crosses at a shaft whose portal is {@code shaftPortal} (leading down): that portal going down;
     * going up, the one leading back up from below, its reverse portal, or for a dimension stack the lower dimension's
     * ceiling into {@code target}. Null when not loaded (the rules are then asked about the dimension).
     */
    @Nullable
    private static Portal crossed(final MinecraftServer server, final UUID shaftPortal, final boolean down,
                                  final ResourceKey<Level> target) {
        final Portal portal = findPortal(server, shaftPortal);
        if (down || portal == null) {
            return portal;
        }
        final UUID reverse = PortalExtension.get(portal).reversePortalId;
        final Portal up = reverse == null ? null : findPortal(server, reverse);
        if (up != null && target.equals(up.getDestDim())) {
            return up;
        }
        final ServerLevel below = portal.getDestDim() == null ? null : server.getLevel(portal.getDestDim());
        if (portal instanceof VerticalConnectingPortal && below != null) {
            for (final Portal global : GlobalPortalStorage.getGlobalPortals(below)) {
                if (global instanceof VerticalConnectingPortal && target.equals(global.getDestDim()) && global.getNormal().y < 0) {
                    return global;
                }
            }
        }
        return null;
    }

    /** Players seated in the car or its far copies, or standing in them. */
    private static List<ServerPlayer> aboard(final ServerLevel home, final ElevatorPulleyBlockEntity pulley) {
        final List<ServerPlayer> aboard = new ArrayList<>(2);
        for (final AbstractContraptionEntity copy : IPElevatorPortals.carAndCopies(home, pulley)) {
            for (final Entity passenger : copy.getPassengers()) {
                if (passenger instanceof final ServerPlayer player && !aboard.contains(player)) {
                    aboard.add(player);
                }
            }
            if (!(copy.level() instanceof final ServerLevel level)) {
                continue;
            }
            final AABB standing = copy.getBoundingBox().expandTowards(0.0, STANDING_HEIGHT, 0.0);
            for (final ServerPlayer player : level.players()) {
                if (!player.isSpectator() && !aboard.contains(player) && standing.contains(player.position())) {
                    aboard.add(player);
                }
            }
        }
        return aboard;
    }

    /** The portal {@code id}, as an entity in any level or a global portal (a dimension stack's floor is not an entity). */
    @Nullable
    private static Portal findPortal(final MinecraftServer server, final UUID id) {
        for (final ServerLevel level : server.getAllLevels()) {
            if (level.getEntity(id) instanceof final Portal portal) {
                return portal;
            }
            for (final Portal global : GlobalPortalStorage.getGlobalPortals(level)) {
                if (global.getUUID().equals(id)) {
                    return global;
                }
            }
        }
        return null;
    }
}
