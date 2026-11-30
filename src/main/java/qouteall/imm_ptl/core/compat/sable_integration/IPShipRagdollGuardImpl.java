/*
 * Immersive Portals Revamped - reconstructed and modified file.
 * Original: Immersive Aeronautics 1.1.4 by ItsSoBread (Apache License 2.0), a derivative of
 * Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0). Rebuilt as source from the
 * binary release and modified for Immersive Portals Revamped, 2026. This project's changes are
 * licensed under the PolyForm Shield License 1.0.0; the original code stays under the Apache
 * License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import com.mojang.logging.LogUtils;
import dev.leo.sableplayerragdoll.api.PlayerlessDespawnRule;
import dev.leo.sableplayerragdoll.api.PlayerlessRagdollSession;
import dev.leo.sableplayerragdoll.api.RagdollAPI;
import dev.leo.sableplayerragdoll.api.RagdollEndEvent;
import dev.leo.sableplayerragdoll.api.RagdollStartEvent;
import dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity;
import dev.leo.sableplayerragdoll.entity.RagdollSeatEntity;
import dev.leo.sableplayerragdoll.physics.RagdollAssemblyHelper;
import dev.leo.sableplayerragdoll.physics.RagdollBlockIdentity;
import dev.leo.sableplayerragdoll.physics.RagdollBlockOwnership;
import dev.leo.sableplayerragdoll.physics.RagdollOwnedBlock;
import dev.leo.sableplayerragdoll.physics.RagdollRegistry;
import dev.leo.sableplayerragdoll.physics.RagdollRelationships;
import dev.leo.sableplayerragdoll.physics.RagdollSeatingHelper;
import dev.leo.sableplayerragdoll.physics.RagdollSessionManager;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3dc;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.sable_straddle.IPPortalSimilarity;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddle;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.teleportation.ServerTeleportationManager;

/**
 * The part of {@link IPShipRagdollGuard} that touches {@code dev.leo.sableplayerragdoll} classes: cancels
 * {@link RagdollStartEvent} for players currently suppressed, answers {@link RagdollAPI#isRagdollSubLevel(SubLevel)},
 * and takes a ragdoll and its player through a hand-off.
 * <p>
 * The ragdoll mod keeps a ragdoll in its part blocks' saved data (owner, limb and parent ids, the session), so a part
 * loaded in another plot or level is still the same ragdoll. Its joints are runtime constraints it rebuilds itself, from
 * the torso's physics tick, once the parts have found each other again. Its player rides a {@link RagdollSeatEntity}
 * anchored in the torso's plot, and every tick the parts are not ridden by their player in their own level they remove
 * themselves.
 */
final class IPShipRagdollGuardImpl {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** {@code RagdollSessionManager.LAST_VELOCITIES}: each part's velocity at the last impact sample; null when not found. */
    private static Map<UUID, ?> lastVelocities;
    private static boolean lastVelocitiesResolved;

    private IPShipRagdollGuardImpl() {
    }

    static boolean isRagdollSubLevel(Object obj) {
        return obj instanceof SubLevel subLevel && RagdollAPI.isRagdollSubLevel(subLevel);
    }

    static boolean isRagdollSeat(Entity vehicle) {
        return vehicle instanceof RagdollSeatEntity;
    }

    static List<IPShipRagdollGuard.Seated> unseatForHandoff(ServerLevel level, Set<UUID> group) {
        List<IPShipRagdollGuard.Seated> seated = new ArrayList<>();
        for (ServerPlayer player : List.copyOf(level.players())) {
            if (!(player.getVehicle() instanceof RagdollSeatEntity seat)) {
                continue;
            }
            SubLevel torso = Sable.HELPER.getContaining(seat);
            if (torso == null || !group.contains(torso.getUniqueId())) {
                continue;
            }
            // the ragdoll mod's own way off its seat that it does not take as the player ending the ragdoll
            RagdollSeatingHelper.unseatOnLogout(player);
            if (player.getVehicle() != null) {
                LOGGER.warn("[IPShipRagdoll] could not take {} off ragdoll {} for its hand-off", player.getGameProfile().getName(),
                    torso.getUniqueId());
                continue;
            }
            seat.discard();
            seated.add(new IPShipRagdollGuard.Seated(player.getUUID(), torso.getUniqueId()));
        }
        return seated;
    }

    static void afterHandoff(ServerLevel source, @Nullable ServerLevel dest, Set<UUID> moved, List<IPShipRagdollGuard.Seated> seated,
                             Portal portal) {
        if (dest != null && !moved.isEmpty()) {
            rejoin(dest, moved);
            forgetVelocities(moved);
        }
        for (IPShipRagdollGuard.Seated rider : seated) {
            reseat(source.getServer(), source, dest, rider, portal);
        }
    }

    /**
     * Joins the ragdolls among {@code moved} up again now: their part blocks are new and know nothing of each other, which
     * the ragdoll mod finds out only at its next relationship check (every 10 to 20 ticks) and repairs at the torso's
     * next joint check after that.
     */
    private static void rejoin(ServerLevel level, Set<UUID> moved) {
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        Map<UUID, List<BlockEntity>> partsByOwner = new HashMap<>();
        Map<UUID, RagdollPartBlockEntity> torsoByOwner = new HashMap<>();
        Map<UUID, ServerSubLevel> torsoShip = new HashMap<>();
        for (UUID id : moved) {
            if (!(container.getSubLevel(id) instanceof ServerSubLevel ship) || ship.isRemoved()) {
                continue;
            }
            for (BlockEntity be : RagdollBlockOwnership.blocks(ship)) {
                RagdollBlockIdentity identity = ((RagdollOwnedBlock) be).ragdollIdentity();
                UUID owner = identity.owner();
                if (owner == null || identity.severed()) {
                    continue;
                }
                partsByOwner.computeIfAbsent(owner, key -> new ArrayList<>()).add(be);
                if (be instanceof RagdollPartBlockEntity part && part.bodyPart() == RagdollPartBlockEntity.BodyPart.TORSO
                        && owner.equals(identity.limb())) {
                    torsoByOwner.put(owner, part);
                    torsoShip.put(owner, ship);
                }
            }
        }
        for (Map.Entry<UUID, List<BlockEntity>> entry : partsByOwner.entrySet()) {
            UUID owner = entry.getKey();
            RagdollRelationships.wire(entry.getValue());
            RagdollPartBlockEntity torso = torsoByOwner.get(owner);
            if (torso == null) {
                LOGGER.info("[IPShipRagdoll] ragdoll {}: {} part block(s) crossed without the torso; left to the ragdoll mod", owner,
                    entry.getValue().size());
                continue;
            }
            ServerSubLevel ship = torsoShip.get(owner);
            RagdollRelationships.withBlock(torso, () -> RagdollRegistry.tryRestoreOnLoad(level, ship));
            LOGGER.info("[IPShipRagdoll] ragdoll {} crossed into {}: {} part block(s), {} joint(s) rebuilt", owner,
                level.dimension().location(), entry.getValue().size(), RagdollAssemblyHelper.joints(owner).size());
        }
    }

    /**
     * The ragdoll mod hurts the player by how much a part's velocity changed since the last sample: a velocity turned by
     * the portal would count as an impact.
     */
    @SuppressWarnings("unchecked")
    private static void forgetVelocities(Set<UUID> moved) {
        if (!lastVelocitiesResolved) {
            lastVelocitiesResolved = true;
            try {
                Field field = RagdollSessionManager.class.getDeclaredField("LAST_VELOCITIES");
                field.setAccessible(true);
                lastVelocities = (Map<UUID, ?>) field.get(null);
            } catch (Throwable e) {
                LOGGER.warn("[IPShipRagdoll] no impact sampling to reset ({}): a ragdoll through a turned portal may take impact damage",
                    e.toString());
            }
        }
        if (lastVelocities != null) {
            lastVelocities.keySet().removeAll(moved);
        }
    }

    /**
     * Seats {@code rider} on its ragdoll again: through {@code portal} with it when its torso arrived in {@code dest}, on it
     * where it is when its hand-off failed.
     */
    private static void reseat(MinecraftServer server, ServerLevel source, @Nullable ServerLevel dest, IPShipRagdollGuard.Seated rider,
                               Portal portal) {
        ServerPlayer player = server.getPlayerList().getPlayer(rider.player());
        if (player == null || !player.isAlive()) {
            return;
        }
        ServerSubLevel torso = shipIn(dest, rider.torso());
        boolean through = torso != null;
        if (torso == null) {
            torso = shipIn(source, rider.torso());
        }
        if (torso == null) {
            LOGGER.warn("[IPShipRagdoll] ragdoll {} of {} is gone after its hand-off; left standing", rider.torso(),
                player.getGameProfile().getName());
            return;
        }
        ServerLevel level = torso.getLevel();
        if (through) {
            IPPortalSimilarity map = IPPortalSimilarity.of(portal);
            Vec3 look = map.mapDirection(player.getLookAngle());
            Vector3dc at = torso.logicalPose().position();
            ServerTeleportationManager.of(server).forceTeleportPlayer(player, level.dimension(), new Vec3(at.x(), at.y(), at.z()));
            setLook(player, look);
            IPShipRiderCarry.scaleThrough(player, IPShipRiderCarry.scaleFactor(portal));
        }
        RagdollSeatingHelper.trySeatEntity(level, player, torso);
        if (player.getVehicle() instanceof RagdollSeatEntity) {
            LOGGER.info("[IPShipRagdoll] {} rides ragdoll {} {} ({})", player.getGameProfile().getName(), rider.torso(),
                through ? "through portal " + portal.getUUID() : "again after a failed hand-off", level.dimension().location());
        } else {
            LOGGER.warn("[IPShipRagdoll] could not seat {} on ragdoll {} again; left standing", player.getGameProfile().getName(),
                rider.torso());
        }
    }

    /** Test hook: a ragdoll with no player at {@code pos}, thrown at {@code velocity} (m/s), never despawning. */
    static String spawnDemo(ServerLevel level, Vec3 pos, Vec3 velocity) {
        PlayerlessRagdollSession session = RagdollAPI.spawnPlayerless(level, pos, 0.0, velocity, PlayerlessDespawnRule.never());
        return session == null ? "not spawned" : "spawned " + session.id();
    }

    /** Test hook: every ragdoll on the server, by owner: where its parts are and how many of its joints are live. */
    static List<String> describe(MinecraftServer server) {
        Map<UUID, List<String>> partsByOwner = new TreeMap<>();
        Map<UUID, String> torsoAt = new HashMap<>();
        for (ServerLevel level : server.getAllLevels()) {
            SubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            for (SubLevel sub : container.getAllSubLevels()) {
                if (!(sub instanceof ServerSubLevel ship) || ship.isRemoved()) {
                    continue;
                }
                for (BlockEntity be : RagdollBlockOwnership.blocks(ship)) {
                    if (!(be instanceof RagdollPartBlockEntity part)) {
                        continue;
                    }
                    RagdollBlockIdentity identity = part.ragdollIdentity();
                    if (identity.owner() == null) {
                        continue;
                    }
                    Vector3dc p = ship.logicalPose().position();
                    partsByOwner.computeIfAbsent(identity.owner(), key -> new ArrayList<>())
                        .add(part.bodyPart().getSerializedName() + "@" + level.dimension().location().getPath());
                    if (part.bodyPart() == RagdollPartBlockEntity.BodyPart.TORSO) {
                        torsoAt.put(identity.owner(), String.format("%s %.2f %.2f %.2f", level.dimension().location().getPath(), p.x(), p.y(), p.z()));
                    }
                }
            }
        }
        List<String> lines = new ArrayList<>();
        if (partsByOwner.isEmpty()) {
            lines.add("Ragdolls: none");
        }
        for (Map.Entry<UUID, List<String>> entry : partsByOwner.entrySet()) {
            Map<RagdollPartBlockEntity.BodyPart, RagdollAssemblyHelper.RagdollJoint> joints = RagdollAssemblyHelper.joints(entry.getKey());
            long live = joints.values().stream().filter(joint -> joint.handle() != null && joint.handle().isValid()).count();
            List<String> parts = new ArrayList<>(entry.getValue());
            parts.sort(null);
            lines.add("Ragdoll " + entry.getKey().toString().substring(0, 8) + ": " + parts.size() + " parts " + parts + ", joints "
                + live + "/" + joints.size() + " live, torso at " + torsoAt.getOrDefault(entry.getKey(), "none"));
        }
        return lines;
    }

    private static @Nullable ServerSubLevel shipIn(@Nullable ServerLevel level, UUID id) {
        SubLevelContainer container = level == null ? null : SubLevelContainer.getContainer(level);
        return container != null && container.getSubLevel(id) instanceof ServerSubLevel ship && !ship.isRemoved() ? ship : null;
    }

    /**
     * A ragdoll that ends while partly through a portal lets its player off at its torso in its own level, where the torso
     * may be past the portal's plane (its parts cross only together, so one caught on the frame keeps the rest from
     * crossing): the player then stood behind the portal in the world they had fallen out of. When the torso's centre is
     * past the plane of a portal the torso straddles, inside the opening, the player is taken through to where the torso
     * is seen, keeping their look and the velocity the ragdoll gave them, both turned through the portal.
     */
    private static void onEnded(RagdollEndEvent event) {
        ServerPlayer player = event.player();
        if (player == null || !player.isAlive() || event.reason() == RagdollEndEvent.Reason.PLAYER_LOGOUT) {
            return;
        }
        ServerLevel level = player.serverLevel();
        UUID owner = RagdollBlockOwnership.ownerForPlayer(level, player.getUUID());
        ServerSubLevel torso = owner == null ? null : RagdollBlockOwnership.root(level, owner);
        BlockEntity torsoBlock = owner == null ? null : RagdollBlockOwnership.findLimb(level, owner);
        if (torso == null || torsoBlock == null) {
            return;
        }
        Vec3 centre = Sable.HELPER.projectOutOfSubLevel(level, Vec3.atCenterOf(torsoBlock.getBlockPos()));
        for (IPStraddle.FarSide side : IPStraddle.farSidesOf(torso)) {
            if (!side.contains(centre.x, centre.y, centre.z)) {
                continue;
            }
            // the seat goes first, as at a hand-off: its removal is what tells the client the player got off it. The
            // ragdoll mod removes it only after this event, and a client taken to another dimension while it still
            // thinks its player rides carries the vehicle along and seats them on it again (IP's
            // ClientTeleportationManager.changePlayerDimension): stuck on a seat no server knows, hidden as a ragdoll rider
            discardSeats(level, torso, owner);
            IPPortalSimilarity map = side.map();
            // where the ragdoll mod lets the player off (half a block above the torso's centre), on the far side
            Vec3 target = map.mapPoint(centre).add(0.0, 0.5, 0.0);
            Vec3 look = map.mapDirection(player.getLookAngle());
            Vec3 velocity = map.mapDirection(event.exitVelocity());
            ServerTeleportationManager.of(player.server).forceTeleportPlayer(player, side.dest().dimension(), target);
            setLook(player, look);
            player.setDeltaMovement(velocity);
            player.hurtMarked = true;
            LOGGER.info("[IPShipRagdoll] {} got up from ragdoll {} with its torso past a portal: stands in {} at {}",
                player.getGameProfile().getName(), owner, side.dest().dimension().location(), target);
            return;
        }
    }

    /** Removes the seats of ragdoll {@code owner}, in its torso's plot, as the ragdoll mod does when a ragdoll ends. */
    private static void discardSeats(ServerLevel level, ServerSubLevel torso, UUID owner) {
        AABB around = new AABB(torso.getPlot().getCenterBlock()).inflate(4.0);
        for (RagdollSeatEntity seat : level.getEntitiesOfClass(RagdollSeatEntity.class, around)) {
            CompoundTag tag = seat.getPersistentData();
            if (tag.hasUUID("sable_player_ragdoll_session") && owner.equals(tag.getUUID("sable_player_ragdoll_session"))) {
                seat.ejectPassengers();
                seat.discard();
            }
        }
    }

    private static void setLook(ServerPlayer player, Vec3 look) {
        double horizontal = Math.sqrt(look.x * look.x + look.z * look.z);
        player.setYRot((float) Math.toDegrees(Math.atan2(-look.x, look.z)));
        player.setXRot((float) Math.toDegrees(Math.atan2(-look.y, horizontal)));
    }

    static void register() {
        NeoForge.EVENT_BUS.addListener(RagdollEndEvent.class, event -> {
            try {
                onEnded(event);
            } catch (Throwable e) {
                LOGGER.warn("[IPShipRagdoll] could not place a player whose ragdoll ended at a portal: {}", e.toString());
            }
        });
        NeoForge.EVENT_BUS.addListener(RagdollStartEvent.class, event -> {
            try {
                ServerPlayer player = event.player();
                if (player == null) {
                    return;
                }

                long nowTick = player.server.getTickCount();
                if (IPShipRagdollGuard.isSuppressed(player.getUUID(), nowTick)) {
                    event.setCanceled(true);
                    LOGGER.debug("[IPShipRagdoll] vetoed ragdoll for {} (mid ship portal crossing)", player.getUUID());
                }
            } catch (Throwable ignored) {
            }
        });
    }
}
