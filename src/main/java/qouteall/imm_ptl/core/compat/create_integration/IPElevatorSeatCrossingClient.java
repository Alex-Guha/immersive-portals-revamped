/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.elevator.ElevatorPulleyBlockEntity;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.compat.mixin_create.IPControlledContraptionAccessor;
import qouteall.imm_ptl.core.render.context_management.RenderStates;
import qouteall.imm_ptl.core.teleportation.ClientTeleportationManager;
import qouteall.q_misc_util.api.McRemoteProcedureCallClient;

/**
 * Client: a player seated on an elevator car or far copy is moved onto the next copy the frame their eyes pass the plane
 * between them, as IP moves a walking player the frame their eyes pass a portal, and the server is told
 * ({@link IPElevatorPortals#onClientSeatedCrossing}), which follows. Left to the server, the hand-over reached the
 * client a few ticks after the eyes had passed the plane, and the camera showed what is behind the portal in the old
 * level meanwhile. The rider sits on the same seat of the other copy, at the same place in the shaft, and their view
 * turns as the car does between the two copies (a portal turned by a disassembled ship, a copy on a turned ship), so
 * they keep facing the same way in the car.
 */
public final class IPElevatorSeatCrossingClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SERVER = "qouteall.imm_ptl.core.compat.create_integration.IPElevatorPortals.RemoteCallables.";
    /** How far past the plane the eyes must be: a car standing at a plane does not hand its rider to and fro. */
    private static final double MARGIN = 0.01;
    /**
     * Straight back the way they just came, the eyes must be this far past the plane: the copy a rider lands on can be a
     * little ahead of or behind the one they left (each level ticks on its own), and a rider set on its seat could find
     * their eyes just over its plane and be handed to and fro.
     */
    private static final double BACK_MARGIN = 0.35;
    private static final long BACK_NANOS = 250_000_000L;
    private static int lastFromId = -1;
    private static int lastToId = -1;
    private static long lastCrossNanos;

    private IPElevatorSeatCrossingClient() {
    }

    /** Each frame before rendering, from IP's client teleportation, while the player sits on a contraption we carry. */
    public static void manage(final float partialTick) {
        final Minecraft mc = Minecraft.getInstance();
        final LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !(player.getVehicle() instanceof AbstractContraptionEntity from)
            || from.getContraption() == null) {
            return;
        }
        final Integer seat = from.getContraption().getSeatMapping().get(player.getUUID());
        final IPElevatorPortals.Keep keep = IPElevatorPortals.keep(from);
        if (seat == null || keep == null) {
            return;
        }
        final Vec3 n = IPElevatorFramesClient.normalToWorld(from, new Vec3(0, keep.above() ? 1 : -1, 0));
        final Vec3 point = IPElevatorFramesClient.pointToWorld(from, new Vec3(from.getX(), keep.planeY(), from.getZ()));
        final double past = -n.dot(player.getEyePosition(partialTick).subtract(point));
        if (past <= MARGIN) {
            return; // the eyes are on the copy's side of its plane
        }
        final IPElevatorFarCopy.FarInfo far = IPElevatorPortals.farInfo(from);
        final ResourceKey<Level> homeDim;
        final BlockPos pulleyPos;
        final int fromIndex;
        if (far != null) {
            homeDim = far.homeDim();
            pulleyPos = far.pulleyPos();
            fromIndex = far.index();
        } else if (from instanceof IPControlledContraptionAccessor controlled && controlled.ip_getControllerPos() != null) {
            homeDim = from.level().dimension();
            pulleyPos = controlled.ip_getControllerPos();
            fromIndex = -1;
        } else {
            return;
        }
        // past a plane kept above, the copy below; past one kept below, the copy above
        final int toIndex = keep.above() ? fromIndex + 1 : fromIndex - 1;
        final ClientLevel homeLevel = ClientWorldLoader.getOptionalWorld(homeDim);
        if (homeLevel == null || !homeLevel.isLoaded(pulleyPos) || !(homeLevel.getBlockEntity(pulleyPos) instanceof ElevatorPulleyBlockEntity pulley)) {
            return;
        }
        final List<IPElevatorShaft> chain = ((IPElevatorPulley) pulley).ip$chain();
        if (toIndex < -1 || toIndex >= chain.size() || fromIndex >= chain.size()) {
            return;
        }
        final AbstractContraptionEntity to = IPElevatorPortals.clientCopy(homeLevel, pulleyPos, toIndex);
        if (to == null || to.isRemoved() || to.getContraption() == null || !(to.level() instanceof ClientLevel toWorld)) {
            return; // not here yet: the server hands the rider over
        }
        if (to.getId() == lastFromId && from.getId() == lastToId && System.nanoTime() - lastCrossNanos < BACK_NANOS && past <= BACK_MARGIN) {
            return;
        }
        final IPElevatorShaft fromShaft = fromIndex < 0 ? null : chain.get(fromIndex);
        final IPElevatorShaft toShaft = toIndex < 0 ? null : chain.get(toIndex);
        final ClientLevel fromWorld = mc.level;
        final float turn = yawTurn(from, to, fromShaft, toShaft);
        // a client's seat mapping is the packet's map, which cannot be changed: each gets a changed copy
        final Map<UUID, Integer> toSeats = new HashMap<>(to.getContraption().getSeatMapping());
        toSeats.put(player.getUUID(), seat);
        to.getContraption().setSeatMapping(toSeats);
        // where the copy they land on seats them, this tick and the one before: mapped from the copy they leave, the
        // rider was off the new seat by however far the two copies were apart, until the next tick sat them on it
        final Vec3[] seatPlaces = seatPlaces(to, player);
        if (seatPlaces == null) {
            final Map<UUID, Integer> undo = new HashMap<>(to.getContraption().getSeatMapping());
            undo.remove(player.getUUID());
            to.getContraption().setSeatMapping(undo);
            return;
        }
        final Vec3 newPos = seatPlaces[0];
        final Vec3 newLastPos = seatPlaces[1];

        // the look in the frame of what they ride (a ship's, or the world's): Sable turns it into the world's as they get
        // off a copy on a ship and into the ship's as they get on one, each by its ship's logical pose, so between two
        // ships the view jolted by how the ships stand to each other; the car's frame turns only by the shafts' turn
        final float yRot = player.getYRot(), yRotO = player.yRotO, xRot = player.getXRot(), xRotO = player.xRotO;
        final float headRot = player.getYHeadRot(), headRotO = player.yHeadRotO, bodyRot = player.yBodyRot, bodyRotO = player.yBodyRotO;

        player.stopRiding();
        final Map<UUID, Integer> fromSeats = new HashMap<>(from.getContraption().getSeatMapping());
        fromSeats.remove(player.getUUID());
        from.getContraption().setSeatMapping(fromSeats);
        if (fromWorld != toWorld) {
            ClientTeleportationManager.changePlayerDimension(player, fromWorld, toWorld, newPos.add(McHelper.getEyeOffset(player)));
        }
        McHelper.setPosAndLastTickPos(player, newPos, newLastPos);
        McHelper.updateBoundingBox(player);
        player.startRiding(to, true);
        // Sable seats a player who gets on an entity on a ship again and sets their previous place to their place (no
        // movement), so for the rest of the tick they stood still while the copy moved
        if (IPElevatorFrames.isOnShip(to)) {
            McHelper.setPosAndLastTickPos(player, newPos, newLastPos);
            McHelper.updateBoundingBox(player);
        }
        player.setYRot(yRot + turn);
        player.yRotO = yRotO + turn;
        player.setXRot(xRot);
        player.xRotO = xRotO;
        player.setYHeadRot(headRot + turn);
        player.yHeadRotO = headRotO + turn;
        player.yBodyRot = bodyRot + turn;
        player.yBodyRotO = bodyRotO + turn;
        RenderStates.updatePreRenderInfo(partialTick);

        McRemoteProcedureCallClient.tellServerToInvoke(SERVER + "seatedCrossed", homeDim, pulleyPos, fromIndex, toIndex);
        lastFromId = from.getId();
        lastToId = to.getId();
        lastCrossNanos = System.nanoTime();
        LOGGER.info("[IPElevator] client: seated, crossed from {} {} to {} {} at the plane{}", fromWorld.dimension().location(), from.getId(),
            toWorld.dimension().location(), to.getId(), turn == 0 ? "" : String.format(java.util.Locale.ROOT, ", view turned %.1f degrees", turn));
    }

    /**
     * How far the car turns about the vertical, in yaw degrees, from {@code from} to {@code to} in their own frames: the
     * shafts' quarter turns. Not the turns of ships carrying the copies: while a player rides an entity on a ship, Sable
     * turns their camera with the ship (their yaw counts in the ship's frame), so counted here too the view jolted by the
     * ship's turn at the crossing. One axis of the car, mapped, gives it.
     */
    private static float yawTurn(final AbstractContraptionEntity from, final AbstractContraptionEntity to,
                                 final IPElevatorShaft fromShaft, final IPElevatorShaft toShaft) {
        final Vec3 x = new Vec3(1, 0, 0);
        final Vec3 inPulleyFrame = fromShaft == null ? x : fromShaft.unturn(x);
        final Vec3 inTo = toShaft == null ? inPulleyFrame : toShaft.turn(inPulleyFrame);
        final double turn = yawOf(inTo) - yawOf(x);
        final double wrapped = net.minecraft.util.Mth.wrapDegrees(turn);
        return Math.abs(wrapped) < 1.0e-3 ? 0f : (float) wrapped;
    }

    /**
     * Where {@code vehicle} seats {@code rider} in the world this tick, as Create's {@code positionRider} does, and the
     * tick before by the vehicle's own move since (its {@code xo} to its place): the rider's step from one to the other is
     * then the vehicle's, and the rider stays on the seat in every frame between. Null without a seat.
     */
    static Vec3 @org.jetbrains.annotations.Nullable [] seatPlaces(final AbstractContraptionEntity vehicle, final net.minecraft.world.entity.Entity rider) {
        final Vec3 seat = vehicle.getPassengerPosition(rider, 1.0f);
        if (seat == null) {
            return null;
        }
        final Vec3 now = seat.add(0, riderOffset(rider), 0);
        final Vec3 before = now.subtract(vehicle.position().subtract(vehicle.xo, vehicle.yo, vehicle.zo));
        // on a ship, through its pose as drawn, which the vehicle is drawn with; Sable seats a rider of an entity on a ship
        // by the eye ({@code kickRidingEntity}: the eye in the ship's frame, the eye height then taken off upright in the
        // world), so on a tilted ship the feet mapped through the pose put the eye off the seat by the tilt
        final Vec3 eye = new Vec3(0, rider.getEyeHeight(), 0);
        return new Vec3[]{IPElevatorFramesClient.pointToWorld(vehicle, now.add(eye)).subtract(eye),
            IPElevatorFramesClient.pointToWorld(vehicle, before.add(eye)).subtract(eye)};
    }

    /** What Create's {@code AbstractContraptionEntity.positionRider} adds to a rider's seat place, in the frame's y. */
    static double riderOffset(final net.minecraft.world.entity.Entity rider) {
        return com.simibubi.create.content.contraptions.actors.seat.SeatEntity.getCustomEntitySeatOffset(rider)
            + (rider instanceof AbstractContraptionEntity ? 0.0 : -1.0 / 8.0);
    }

    /** Minecraft's yaw of a direction: 0 faces +z, 90 faces -x. */
    private static double yawOf(final Vec3 v) {
        return Math.toDegrees(Math.atan2(-v.x, v.z));
    }

}
