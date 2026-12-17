/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0), with changes from
 * Immersive Aeronautics 1.1.4 by ItsSoBread (Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code and ItsSoBread's changes stay under the
 * Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.teleportation;

import com.mojang.logging.LogUtils;
import de.nick1st.imm_ptl.events.DimensionEvents;
import de.nick1st.imm_ptl.events.ServerPortalTickEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.apache.commons.lang3.Validate;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.IPMcHelper;
import qouteall.imm_ptl.core.IPPerServerInfo;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.ScaleUtils;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTracking;
import qouteall.imm_ptl.core.chunk_loading.WorldInfoSender;
import qouteall.imm_ptl.core.collision.PortalCollisionHandler;
import qouteall.imm_ptl.core.compat.GravityChangerInterface;
import qouteall.imm_ptl.core.ducks.IEEntity;
import qouteall.imm_ptl.core.ducks.IEServerPlayNetworkHandler;
import qouteall.imm_ptl.core.ducks.IEServerPlayerEntity;
import qouteall.imm_ptl.core.mc_utils.ServerTaskList;
import qouteall.imm_ptl.core.platform_specific.IPConfig;
import qouteall.imm_ptl.core.platform_specific.O_O;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.q_misc_util.MiscHelper;
import qouteall.q_misc_util.api.McRemoteProcedureCall;
import qouteall.q_misc_util.my_util.MyTaskList;
import qouteall.q_misc_util.my_util.WithDim;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import qouteall.imm_ptl.core.compat.sable_integration.IPSableCompatHelper;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipPortalTraversal;

public class ServerTeleportationManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    
    // Immersive Aeronautics: by identity, as entities are equal by id. A vehicle taken across is a new entity with the old
    // one's id, and by id the new one counted as teleporting too: removed in the same tick (a Create seat away from its
    // seat block discards itself), its removal was never sent, and the rider's client kept riding it, unable to move.
    private final Set<Entity> teleportingEntities = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private final WeakHashMap<Entity, Long> lastTeleportGameTime = new WeakHashMap<>();
    public boolean isFiringMyChangeDimensionEvent = false;
    /**
     * Immersive Portals Revamped: the portals that ticked this tick, whose crossings are looked for after their level's
     * entities have all moved. Looked for in the portal's own tick, as IP did, a portal ticking before an entity saw that
     * entity's move of the tick before: a mob was carried across a tick late, and a fast one fell a whole tick past
     * the plane first, onto what lies behind it (the far side of a dimension stack's floor under a floor portal: dead
     * of the fall) or through a second portal there.
     */
    private final List<Portal> tickedPortals = new ArrayList<>();
    /**
     * Immersive Portals Revamped: entities whose crossing is queued this tick. Another path starting the same crossing in
     * the same tick (Create's belts carrying a rider through) queued it twice, and the second found it gone.
     */
    private final Set<Entity> queuedCrossings = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    public final WeakHashMap<ServerPlayer, WithDim<Vec3>> lastPosition = new WeakHashMap<>();
    
    public static ServerTeleportationManager of(MinecraftServer server) {
        return IPPerServerInfo.of(server).teleportationManager;
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> {
            of(event.getServer()).tick(event.getServer());
        });

        // Immersive Portals Revamped: a portal's tick only notes the portal; what crossed it is looked for once every
        // entity of its level has moved this tick (see tickedPortals)
        NeoForge.EVENT_BUS.addListener(ServerPortalTickEvent.class, event -> {
            Portal portal = event.portal;
            of(portal.getServer()).tickedPortals.add(portal);
        });

        // lowest priority: after the portals that mods ticking entities on worker threads have deferred to this event
        // (IPParallelEntityTicks)
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, LevelTickEvent.Post.class, event -> {
            if (event.getLevel() instanceof ServerLevel level) {
                of(level.getServer()).startCrossingsOfTickedPortals(level);
            }
        });

        NeoForge.EVENT_BUS.addListener(DimensionEvents.BeforeRemovingDimensionEvent.class,
                beforeRemovingDimensionEvent -> of(beforeRemovingDimensionEvent.getServer()).evacuatePlayersFromDimension(beforeRemovingDimensionEvent.dimension));
    }
    
    public ServerTeleportationManager() {

    }

    private void tick(MinecraftServer server) {
        teleportingEntities.clear();
        
        manageGlobalPortalTeleportation();
        
        // Immersive Aeronautics: Sable ships through portals
        IPShipPortalTraversal.tick(server);
        // the levels have ticked: nothing left to look at (a portal of a level that did not finish its tick)
        tickedPortals.clear();
        queuedCrossings.clear();
    }
    
    public static boolean shouldEntityTeleport(Portal portal, Entity entity) {
        if (entity.level() != portal.level()) {return false;}
        // Immersive Aeronautics: entities another mod moves through portals itself (Create's carriage copies)
        if (entity instanceof qouteall.imm_ptl.core.compat.IPPortalTeleportExempt) {return false;}
        if (!portal.canTeleportEntity(entity)) {return false;}
        Vec3 lastEyePos = entity.getEyePosition(0);
        Vec3 nextEyePos = entity.getEyePosition(1);
        
        if (entity instanceof Projectile) {
            nextEyePos = nextEyePos.add(McHelper.getWorldVelocity(entity));
        }
        
        // Immersive Aeronautics: a portal moved by its animation (a driver, a ship carrying it) is crossed by what moves
        // through it relative to the portal, a thing standing still that it sweeps over included
        if (animatedCrossing(portal, lastEyePos, nextEyePos) != null) {
            return true;
        }
        boolean movedThroughPortal = portal.isMovedThroughPortal(lastEyePos, nextEyePos);
        return movedThroughPortal;
    }
    
    /**
     * Immersive Aeronautics: where a thing whose eye went from {@code lastEyePos} to {@code nextEyePos} crossed
     * {@code portal} while the portal moved from its last tick's animated pose to this tick's (in the portal's own
     * frame, as {@code TeleportationUtil.checkDynamicTeleportation} does for players), or null when the portal is not
     * moving by an animation or it did not cross. The point is in the portal's local frame.
     */
    private static final double ON_PLANE = 1.0e-6;
    
    @Nullable
    static Vec3 animatedCrossing(Portal portal, Vec3 lastEyePos, Vec3 nextEyePos) {
        qouteall.imm_ptl.core.portal.PortalState last = portal.animation.lastTickAnimatedState;
        qouteall.imm_ptl.core.portal.PortalState now = portal.animation.thisTickAnimatedState;
        if (last == null || now == null) {
            return null;
        }
        Vec3 lastLocal = last.worldPosToPortalLocalPos(lastEyePos);
        // a step that ends exactly on the plane counts as crossing (the next one starts on it, and so does not count
        // again): a thing and a portal both on block halves meet the plane exactly, and strictly in front then strictly
        // behind would miss it
        Vec3 nowLocal = now.worldPosToPortalLocalPos(nextEyePos).subtract(0, 0, ON_PLANE);
        qouteall.q_misc_util.my_util.RayTraceResult hit = portal.getPortalShape()
            .raytracePortalShapeByLocalPos(portal.getThisSideState(), lastLocal, nowLocal, 0);
        return hit == null ? null : hit.hitPos();
    }
    
    /**
     * Immersive Portals Revamped: whether no other portal the entity's eye went through in its last move lies before
     * {@code portal} along it. A fast mob falling into a floor portal close above another (a dimension stack's floor
     * under the ground) passes both planes in one move, and whichever was handled first took it.
     */
    private static boolean isCrossedFirst(Portal portal, Entity entity) {
        Vec3 from = entity.getEyePosition(0);
        Vec3 to = entity.getEyePosition(1);
        double own = crossingDistance(portal, from, to);
        if (Double.isNaN(own)) {
            return true;
        }
        List<Portal> others = new ArrayList<>(GlobalPortalStorage.getGlobalPortals(entity.level()));
        others.addAll(McHelper.findEntitiesByBox(
            Portal.class, entity.level(), new net.minecraft.world.phys.AABB(from, to).inflate(0.5),
            IPGlobal.maxNormalPortalRadius, p -> true
        ));
        for (Portal other : others) {
            if (other == portal || !other.isTeleportable() || !other.canTeleportEntity(entity)
                || !other.isMovedThroughPortal(from, to)) {
                continue;
            }
            double distance = crossingDistance(other, from, to);
            if (!Double.isNaN(distance) && distance < own - 1.0e-6) {
                return false;
            }
        }
        return true;
    }
    
    private static double crossingDistance(Portal portal, Vec3 from, Vec3 to) {
        Vec3 hit = portal.rayTrace(from, to);
        return hit == null ? Double.NaN : hit.distanceTo(from);
    }
    
    /** Immersive Aeronautics: the portal's own motion where {@code entity} crosses it, zero for a portal not moving. */
    static TeleportationUtil.PortalPointVelocity crossingPortalVelocity(Portal portal, Entity entity) {
        Vec3 local = animatedCrossing(portal, entity.getEyePosition(0), entity.getEyePosition(1));
        if (local == null) {
            return TeleportationUtil.PortalPointVelocity.ZERO;
        }
        return TeleportationUtil.getPortalPointVelocity(
            portal.animation.lastTickAnimatedState, portal.animation.thisTickAnimatedState, local);
    }
    
    public void startTeleportingRegularEntity(Portal portal, Entity entity) {
        if (entity instanceof ServerPlayer) {
            return;
        }
        if (entity instanceof Portal) {
            return;
        }
        if (entity.getVehicle() != null || doesEntityClusterContainPlayer(entity)) {
            return;
        }
        if (entity.isRemoved()) {
            return;
        }
        if (!entity.canChangeDimensions(entity.level(), portal.getDestinationWorld())) {
            return;
        }
        if (isJustTeleported(entity, 1)) {
            return;
        }
        //a new born entity may have last tick pos 0 0 0
        if (entity.xo == 0 && entity.yo == 0 && entity.zo == 0) {
            LOGGER.warn("Trying to teleport a fresh new entity {}", entity);
            return;
        }
        
        double motion = McHelper.lastTickPosOf(entity).distanceToSqr(entity.position());
        if (motion > 20) {
            return;
        }
        if (!isCrossedFirst(portal, entity)) {
            return;
        }
        // Immersive Aeronautics: who may cross (our access query, our crossing event, then NeoForge's travel event, as
        // vanilla's changeDimension posts it); a refused entity stays, and the portal is closed for it a while
        if (!qouteall.imm_ptl.core.compat.access.IPPortalAccess.mayCross(entity, portal)) {
            return;
        }
        // Immersive Aeronautics: the portal's motion where it is crossed, measured now (the task runs after the portal
        // has moved on): what goes through keeps its motion relative to the portal
        TeleportationUtil.PortalPointVelocity portalVelocity = crossingPortalVelocity(portal, entity);
        if (!queuedCrossings.add(entity)) {
            return;
        }
        ServerTaskList.of(portal.getServer()).addTask(() -> {
            try {
                teleportRegularEntity(entity, portal, portalVelocity);
            }
            catch (Throwable e) {
                LOGGER.error("", e);
            }
            return true;
        });
    }
    
    /** Immersive Portals Revamped: starts the crossings of the portals that ticked in {@code level} this tick. */
    private void startCrossingsOfTickedPortals(ServerLevel level) {
        if (tickedPortals.isEmpty()) {
            return;
        }
        List<Portal> portals = new ArrayList<>();
        tickedPortals.removeIf(portal -> {
            if (portal.level() != level) {
                return false;
            }
            portals.add(portal);
            return true;
        });
        for (Portal portal : portals) {
            if (portal.isRemoved()) {
                continue;
            }
            getEntitiesToTeleport(portal).forEach(entity -> startTeleportingRegularEntity(portal, entity));
        }
    }
    
    private static Stream<Entity> getEntitiesToTeleport(Portal portal) {
        return portal.level().getEntitiesOfClass(
            Entity.class,
            // Immersive Portals Revamped: 4.5, not 2: a falling mob's eye can be 3.9 past the plane by the end of the
            // tick it crosses
            portal.getBoundingBox().inflate(4.5),
            e -> true
        ).stream().filter(
            e -> !(e instanceof Portal)
        ).filter(
            entity -> shouldEntityTeleport(portal, entity)
        );
    }
    
    public void onPlayerTeleportedInClient(
        ServerPlayer player,
        ResourceKey<Level> dimensionBefore,
        Vec3 eyePosBeforeTeleportation,
        UUID portalId
    ) {
        if (player.getRemovalReason() != null) {
            LOGGER.error("Trying to teleport a removed player {}", player);
            return;
        }

        Portal portal = findPortal(player.server, dimensionBefore, portalId);

        if (portal == null) {
            LOGGER.error(
                "Unable to find portal {} in {} to teleport {}",
                portalId, dimensionBefore.location(), player
            );
            return;
        }

        lastTeleportGameTime.put(player, McHelper.getServerGameTime());
        
        Vec3 oldFeetPos = eyePosBeforeTeleportation.subtract(McHelper.getEyeOffset(player));
        
        String failReason = validatePlayerTeleportationAndGetReason(
            player, dimensionBefore, oldFeetPos, portal
        );
        // Immersive Aeronautics: who may cross (our access query, our crossing event, then NeoForge's travel event, as
        // vanilla's changeDimension posts it), once the crossing is otherwise valid; a refusal snaps the player back
        // like an invalid crossing but is no error (IPPortalAccess has told the player and logged it)
        boolean refusedByAccess = failReason == null
            && !qouteall.imm_ptl.core.compat.access.IPPortalAccess.mayCross(player, portal);
        if (failReason == null && !refusedByAccess) {
            if (isTeleporting(player)) {
                LOGGER.info("{} is teleporting frequently", player);
            }
            
            notifyChasersForPlayer(player, portal);
            
            ResourceKey<Level> dimensionTo = portal.getDestDim();
            Vec3 newEyePos = portal.transformPoint(eyePosBeforeTeleportation);
            
            recordLastPosition(player, dimensionBefore, oldFeetPos);
            
            teleportPlayer(player, dimensionTo, newEyePos);
            
            // Immersive Aeronautics: a physics staff drag keeps its goal where it was (its frame now starts here)
            qouteall.imm_ptl.core.compat.sable_integration.IPPhysicsStaffHooks.onServerPlayerTeleported(player, dimensionBefore, portal);
            
            portal.onEntityTeleportedOnServer(player);
            
            ScaleUtils.onServerEntityTeleported(player, portal);
            
            if (portal.getTeleportChangesGravity()) {
                Direction oldGravityDir = GravityChangerInterface.invoker.getGravityDirection(player);
                GravityChangerInterface.invoker.setBaseGravityDirectionServer(
                    player, portal.getTransformedGravityDirection(oldGravityDir)
                );
            }
            
        }
        else {
            if (!refusedByAccess) {
                LOGGER.error(
                    "Player {} {} {} cannot teleport through portal {}\nReason: {}",
                    player, player.level().dimension().location(), player.position(),
                    portal, failReason
                );
            }
            teleportEntityGeneral(player, player.position(), ((ServerLevel) player.level()));
            ScaleUtils.setBaseScale(player, ScaleUtils.getBaseScale(player));
            GravityChangerInterface.invoker.setBaseGravityDirectionServer(
                player, GravityChangerInterface.invoker.getGravityDirection(player)
            );
        }
    }
    
    private @Nullable Portal findPortal(
        MinecraftServer server,
        ResourceKey<Level> dimensionBefore, UUID portalId
    ) {
        ServerLevel originalWorld = server.getLevel(dimensionBefore);

        if (originalWorld == null) {
            LOGGER.error("Missing world {} when finding portal", dimensionBefore.location());
            return null;
        }

        Entity portalEntity = originalWorld.getEntity(portalId);
        if (portalEntity == null) {
            portalEntity = GlobalPortalStorage.get(originalWorld).data
                .stream().filter(
                    p -> p.getUUID().equals(portalId)
                ).findFirst().orElse(null);
        }
        if (portalEntity == null) {
            return null;
        }
        if (portalEntity instanceof Portal) {
            return ((Portal) portalEntity);
        }
        return null;
    }
    
    public void recordLastPosition(ServerPlayer player, ResourceKey<Level> dim, Vec3 pos) {
        lastPosition.put(
            player, new WithDim<>(dim, pos)
        );
    }
    
    /**
     * @return null if valid. if invalid, it's the reason
     */
    private @Nullable String validatePlayerTeleportationAndGetReason(
        ServerPlayer player,
        ResourceKey<Level> dimensionBefore,
        Vec3 posBefore,
        Portal portal
    ) {
        // Immersive Aeronautics: a player seated on a Sable ship crosses with the ship, never on their own
        if (IPSableCompatHelper.isRidingOnShip(player)) {
            return "seated on a ship (the ship carries its riders through portals)";
        }

        // Immersive Aeronautics: a player riding another player (Carry On) crosses with the carrier, never on their own:
        // a player cannot be recreated in another world as a vehicle is
        if (player.getVehicle() instanceof Player) {
            return "riding another player (the carrier takes them through portals)";
        }

        if (player.getVehicle() != null) {
            return null;
        }

        // cannot teleport if having awaiting teleport
        if (((IEServerPlayNetworkHandler) player.connection).ip_hasAwaitingTeleport()) {
            return "has awaiting teleport";
        }

        if (!portal.canTeleportEntity(player)) {
            return "portal cannot teleport player";
        }

        if (player.level().dimension() != dimensionBefore) {
            return "player is not in the dimensionBefore in packet";
        }

        if (player.position().distanceToSqr(posBefore) > 16 * 16) {
            return "player is too far from the posBefore in packet";
        }
        
        if (portal.getDistanceToNearestPointInPortal(posBefore) > 20) {
            return "posBefore is too far from portal";
        }
        
        return null;
    }
    
    public static boolean canPlayerReachPos(
        ServerPlayer player,
        ResourceKey<Level> dimension,
        Vec3 pos
    ) {
        Vec3 playerPos = player.position();
        if (player.level().dimension() == dimension) {
            if (playerPos.distanceToSqr(pos) < 256) {
                return true;
            }
        }
        return IPMcHelper.getNearbyPortals(player, 20)
            .filter(portal -> portal.getDestDim() == dimension)
            .filter(portal -> portal.canTeleportEntity(player))
            .map(portal -> portal.transformPoint(playerPos))
            .anyMatch(mappedPos -> mappedPos.distanceToSqr(pos) < 256);
    }
    
    public static boolean canPlayerReachBlockEntity(
        ServerPlayer player, BlockEntity blockEntity
    ) {
        Level world = blockEntity.getLevel();
        if (world == null) {
            return false;
        }
        return canPlayerReachPos(
            player, world.dimension(),
            Vec3.atCenterOf(blockEntity.getBlockPos())
        );
    }
    
    public void teleportPlayer(
        ServerPlayer player,
        ResourceKey<Level> dimensionTo,
        Vec3 newEyePos
    ) {
        MinecraftServer server = player.server;
        server.getProfiler().push("portal_teleport");
        
        ServerLevel fromWorld = (ServerLevel) player.level();
        ServerLevel toWorld = server.getLevel(dimensionTo);
        
        if (player.level().dimension() == dimensionTo) {
            McHelper.setEyePos(player, newEyePos, newEyePos);
            McHelper.updateBoundingBox(player);
        }
        else {
            changePlayerDimension(player, fromWorld, toWorld, newEyePos);
        }
        
        McHelper.adjustVehicle(player);
        
        // reset the "authentic" player position as the current position
        player.connection.resetPosition();

        PortalCollisionHandler.updateCollidingPortalAfterTeleportation(
            player, newEyePos, newEyePos, 1
        );
        
        server.getProfiler().pop();
    }

    public void forceTeleportPlayer(
        ServerPlayer player, ResourceKey<Level> dimensionTo, Vec3 newPos
    ) {
        forceTeleportPlayer(
            player, dimensionTo, newPos, true
        );
    }

    public void forceTeleportPlayer(
        ServerPlayer player, ResourceKey<Level> dimensionTo, Vec3 newPos,
        boolean sendPacket
    ) {
        if (IPConfig.getConfig().serverTeleportLogging) {
            LOGGER.info(
                "Force teleporting {} to {} {}",
                player, dimensionTo.location(), newPos
            );
        }

        ServerLevel fromWorld = (ServerLevel) player.level();
        ServerLevel toWorld = player.server.getLevel(dimensionTo);

        if (toWorld == null) {
            LOGGER.error(
                "Cannot teleport player {} to non-existing dimension {}",
                player, dimensionTo.location()
            );
            return;
        }
        
        if (player.level().dimension() == dimensionTo) {
            player.setPos(newPos.x, newPos.y, newPos.z);
        }
        else {
            changePlayerDimension(player, fromWorld, toWorld, newPos.add(McHelper.getEyeOffset(player)));
        }
        
        if (sendPacket) {
            player.connection.teleport(
                newPos.x,
                newPos.y,
                newPos.z,
                player.getYRot(),
                player.getXRot()
            );
        }
        
        // reset the "authentic" player position as the current position
        player.connection.resetPosition();
        
        Vec3 newEyePos = McHelper.getEyePos(player);
        PortalCollisionHandler.updateCollidingPortalAfterTeleportation(
            player, newEyePos, newEyePos, 1
        );

        ImmPtlChunkTracking.immediatelyUpdateForPlayer(player);
    }
    
    /**
     * {@link ServerPlayer#changeDimension}
     */
    private void changePlayerDimension(
        ServerPlayer player,
        ServerLevel fromWorld,
        ServerLevel toWorld,
        Vec3 newEyePos
    ) {
        // avoid the player from untracking all entities when removing from the old world
        // see MixinChunkMap_E
        teleportingEntities.add(player);
        
        Entity vehicle = player.getVehicle();
        if (vehicle != null) {
            ((IEServerPlayerEntity) player).ip_stopRidingWithoutTeleportRequest();
        }

        // Immersive Aeronautics: players riding this one (Carry On) come along and keep riding. Removing the player
        // from its world would drop them with their vehicle already removed, which skips the vehicle's dismount hook
        // (Carry On then keeps its carrier carrying nobody, its hotbar locked). Detaching with removeVehicle skips that
        // hook too, on purpose: the ride goes on in the new world.
        List<ServerPlayer> riders = new ArrayList<>();
        for (Entity passenger : player.getPassengers()) {
            if (passenger instanceof ServerPlayer rider) {
                rider.removeVehicle();
                if (rider.getVehicle() == null) {
                    riders.add(rider);
                }
            }
        }

        Vec3 oldPos = player.position();

        fromWorld.removePlayerImmediately(player, Entity.RemovalReason.CHANGED_DIMENSION);
        ((IEEntity) player).ip_unsetRemoved();
        
        McHelper.setEyePos(player, newEyePos, newEyePos);
        McHelper.updateBoundingBox(player);
        
        player.setServerLevel(toWorld);
        
        // adds the player
        toWorld.addDuringTeleport(player);

        // Immersive Aeronautics: the ships of fromWorld the player still sees stay synced to them, before their entity
        // tracking is updated below (an entity on such a ship was otherwise sent a removal and sent again a tick later)
        qouteall.imm_ptl.core.compat.sable_integration.IPShipBlockInteraction.onPlayerLeftLevel(player, fromWorld);
        
        if (vehicle != null) {
            Vec3 offset = McHelper.getVehicleOffsetFromPassenger(vehicle, player);
            Vec3 vehiclePos = player.position().add(offset);
            vehicle = teleportVehicleAcrossDimensions(
                vehicle,
                toWorld.dimension(),
                vehiclePos.add(McHelper.getEyeOffset(vehicle))
            );
            McHelper.setPosAndLastTickPos(
                vehicle,
                player.position().add(offset),
                McHelper.lastTickPosOf(player).add(offset)
            );
            ((IEServerPlayerEntity) player).ip_startRidingWithoutTeleportRequest(vehicle);
            McHelper.adjustVehicle(player);
        }

        for (ServerPlayer rider : riders) {
            if (rider.isRemoved() || rider.hasDisconnected()) {
                continue;
            }
            // at the carrier's feet, a place it can stand; riding puts the rider where the vehicle wants it
            forceTeleportPlayer(rider, toWorld.dimension(), player.position());
            ((IEServerPlayerEntity) rider).ip_startRidingWithoutTeleportRequest(player);
            LOGGER.info("{} keeps riding {} across to {}", rider.getName().getString(), player.getName().getString(), toWorld.dimension().location());
        }
        if (!riders.isEmpty()) {
            // the carrier's own client is not among its trackers, so the passenger change the tracker sends next tick
            // never reaches it; its client dropped the riders when it changed dimension
            McHelper.sendToTrackers(player, new net.minecraft.network.protocol.game.ClientboundSetPassengersPacket(player));
        }

        // Immersive Aeronautics: vanilla's changeDimension sends the selected hotbar slot after adding the player to
        // the new world (PlayerList.sendAllPlayerInfo). Mods that sync a slot of their own when a player joins a world
        // (Carry On sends the one it stored with its own data) would otherwise leave the client on that older slot.
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(player.getInventory().selected));

        if (IPConfig.getConfig().serverTeleportLogging) {
            LOGGER.info(
                "{} :: ({} {} {} {})->({} {} {} {})",
                player.getName().getContents(),
                fromWorld.dimension().location(),
                oldPos.x(), oldPos.y(), oldPos.z(),
                toWorld.dimension().location(),
                (int) player.getX(), (int) player.getY(), (int) player.getZ()
            );
        }
        
        O_O.onPlayerTravelOnServer(
            player,
            fromWorld,
            toWorld
        );

        // Immersive Aeronautics: the client keeps its world of toWorld, with the weather it had when the player left
        WorldInfoSender.sendWeather(player, toWorld);
        // Immersive Aeronautics: and the world's synced attachments, which vanilla's dimension change sends in sendLevelInfo
        qouteall.imm_ptl.core.chunk_loading.IPLevelAttachments.sendAll(player, toWorld);

        //update advancements
        ((IEServerPlayerEntity) player).portal_worldChanged(fromWorld, oldPos);

        // Immersive Aeronautics: as vanilla's changeDimension ends; mods resync their data to the client on it, and the
        // Aether puts back on it the Aerbunny it took off the player on the travel event
        net.neoforged.neoforge.event.EventHooks.firePlayerChangedDimensionEvent(
            player, fromWorld.dimension(), toWorld.dimension());
    }
    
    private void manageGlobalPortalTeleportation() {
        for (ServerLevel world : MiscHelper.getServer().getAllLevels()) {
            List<Portal> globalPortals = GlobalPortalStorage.getGlobalPortals(world);
            for (Entity entity : world.getAllEntities()) {
                if (!(entity instanceof ServerPlayer)) {
                    Portal collidingPortal = ((IEEntity) entity).ip_getCollidingPortal();
                    
                    if (collidingPortal != null && collidingPortal.getIsGlobal()) {
                        if (shouldEntityTeleport(collidingPortal, entity)) {
                            startTeleportingRegularEntity(collidingPortal, entity);
                        }
                    } else if (!globalPortals.isEmpty() && !qouteall.imm_ptl.core.compat.sable_integration.IPSableCompatHelper.isPlotSpacePosition(entity.getX(), entity.getZ())) {
                        // Immersive Aeronautics: an entity whose eye passed a global portal within one move never
                        // touched it (a mob carried by a fast ship through a dimension stack's plane): test the move
                        for (Portal global : globalPortals) {
                            if (shouldEntityTeleport(global, entity)) {
                                startTeleportingRegularEntity(global, entity);
                                break;
                            }
                        }
                    }
                }
            }
        }
    }
    
    public boolean isTeleporting(Entity entity) {
        return teleportingEntities.contains(entity);
    }
    
    private void teleportRegularEntity(Entity entity, Portal portal, TeleportationUtil.PortalPointVelocity portalVelocity) {
        Validate.isTrue(!(entity instanceof ServerPlayer));
        if (entity.getRemovalReason() != null) {
            LOGGER.error(
                "Trying to teleport an entity that is already removed {} {}",
                entity, portal
            );
            return;
        }
        
        if (entity.level() != portal.level()) {
            LOGGER.error("Cannot teleport {} from {} through {}", entity, entity.level().dimension(), portal);
            return;
        }
        
        if (portal.getDistanceToNearestPointInPortal(entity.getEyePosition()) > 5) {
            LOGGER.error("Entity is too far to teleport {} {}", entity, portal);
            return;
        }
        
        long currGameTime = McHelper.getServerGameTime();
        Long lastTeleportGameTime = this.lastTeleportGameTime.getOrDefault(entity, 0L);
        if (currGameTime - lastTeleportGameTime <= 0) {
            return;
        }
        this.lastTeleportGameTime.put(entity, currGameTime);
        
        if (entity.isPassenger() || doesEntityClusterContainPlayer(entity)) {
            return;
        }
        
        Vec3 velocity = entity.getDeltaMovement();
        Vec3 oldPos = entity.position();

        List<Entity> passengerList = entity.getPassengers();
        
        Vec3 newEyePos = getRegularEntityTeleportedEyePos(entity, portal);
        
        TeleportationUtil.transformEntityVelocity(
            portal, entity, portalVelocity, oldPos
        );
        
        if (portal.getDestDim() != entity.level().dimension()) {
            entity = changeEntityDimension(entity, portal.getDestDim(), newEyePos, true);
            
            Entity newEntity = entity;
            
            passengerList.stream().map(
                e -> changeEntityDimension(e, portal.getDestDim(), newEyePos, true)
            ).collect(Collectors.toList()).forEach(e -> {
                e.startRiding(newEntity, true);
            });
        }
        
        McHelper.setEyePos(entity, newEyePos, newEyePos);
        McHelper.updateBoundingBox(entity);

        // Immersive Aeronautics: without its portals for the next move, a mob stepping up through a dimension stack's
        // floor dropped through the blocks on the other side, and with no portal to take it back fell out of the world
        PortalCollisionHandler.updateCollidingPortalAfterTeleportation(entity, newEyePos, newEyePos, 1);

        // living entities do position interpolation
        // it may interpolate into unloaded chunks and stuck
        // avoid position interpolation
        McHelper.sendToTrackers(
            entity,
            McRemoteProcedureCall.createPacketToSendToClient(
                "qouteall.imm_ptl.core.teleportation.ClientTeleportationManager.RemoteCallables.updateEntityPos",
                entity.level().dimension(),
                entity.getId(),
                entity.position()
            )
        );
        
        portal.onEntityTeleportedOnServer(entity);

        // Immersive Aeronautics: its velocity, transformed above, keeps the portal's scaling once with Pehkui
        ScaleUtils.onTeleportedWithVelocity(entity, portal);

        // a new entity may be created
        this.lastTeleportGameTime.put(entity, currGameTime);
    }
    
    private static Vec3 getRegularEntityTeleportedEyePos(Entity entity, Portal portal) {
        // the teleportation is delayed by 1 tick
        // the entity may be behind the portal or in front of the portal at this time
        
        Vec3 eyePosThisTick = McHelper.getEyePos(entity);
        Vec3 eyePosLastTick = McHelper.getLastTickEyePos(entity);
        
        Vec3 deltaMovement = eyePosThisTick.subtract(eyePosLastTick);
        Vec3 deltaMovementDirection = deltaMovement.normalize();
        
        Vec3 collidingPoint = portal.rayTrace(
            eyePosThisTick.subtract(deltaMovementDirection.scale(5)),
            eyePosThisTick.add(deltaMovementDirection)
        );
        
        if (collidingPoint == null) {
            collidingPoint = eyePosLastTick;
        }
        
        // Immersive Portals Revamped: the step past the plane follows the movement as the portal turns it. Untransformed,
        // a pair of floor portals (one entered falling, the other left rising) put the eye 0.05 behind the exit, out of
        // its collision: the body arrived in the floor under it, and a ship deck there pushed it out as a landing.
        Vec3 result = portal.transformPoint(collidingPoint)
            .add(portal.transformLocalVecNonScale(deltaMovementDirection).scale(0.05));
        return result;
    }
    
    /**
     * {@link Entity#changeDimension}
     * Sometimes resuing the same entity object is problematic
     * because entity's AI related things may have world reference inside
     */
    @SuppressWarnings({"resource", "UnnecessaryLocalVariable"})
    public Entity changeEntityDimension(
        Entity entity,
        ResourceKey<Level> toDimension,
        Vec3 newEyePos,
        boolean recreateEntity
    ) {
        if (entity.getRemovalReason() != null) {
            LOGGER.error("Trying to teleport a removed entity {}", entity, new Throwable());
            return entity;
        }
        
        MinecraftServer server = entity.getServer();
        Validate.notNull(server, "server is null");

        ServerLevel fromWorld = (ServerLevel) entity.level();
        ServerLevel toWorld = server.getLevel(toDimension);

        if (toWorld == null) {
            LOGGER.error(
                "Invalid dest dimension {} to teleport entity {} to",
                toDimension.location(), entity
            );
            return entity;
        }

        entity.unRide();
        
        if (recreateEntity) {
            Entity oldEntity = entity;
            Entity newEntity;
            newEntity = entity.getType().create(toWorld);
            if (newEntity == null) {
                return oldEntity;
            }
            
            newEntity.restoreFrom(oldEntity);
            newEntity.setId(oldEntity.getId());
            McHelper.setEyePos(newEntity, newEyePos, newEyePos);
            McHelper.updateBoundingBox(newEntity);
            newEntity.setYHeadRot(oldEntity.getYHeadRot());
            
            // TODO check minecart item duplication
            oldEntity.remove(Entity.RemovalReason.CHANGED_DIMENSION);
            
            toWorld.addDuringTeleport(newEntity);
            
            return newEntity;
        }
        else {
            entity.remove(Entity.RemovalReason.CHANGED_DIMENSION);
            ((IEEntity) entity).ip_unsetRemoved();
            
            McHelper.setEyePos(entity, newEyePos, newEyePos);
            McHelper.updateBoundingBox(entity);
            
            ((IEEntity) entity).ip_setWorld(toWorld);
            
            toWorld.addDuringTeleport(entity);
            
            Validate.isTrue(!entity.isRemoved());
            
            return entity;
        }
    }
    
    public Entity teleportVehicleAcrossDimensions(
        Entity entity,
        ResourceKey<Level> toDimension,
        Vec3 newEyePos
    ) {
        // avoid sending the remove entity packet
        teleportingEntities.add(entity);
        
        ServerLevel fromWorld = (ServerLevel) entity.level();
        ServerLevel toWorld = MiscHelper.getServer().getLevel(toDimension);
        
        Entity oldEntity = entity;
        Entity newEntity;
        newEntity = entity.getType().create(toWorld);
        Validate.isTrue(newEntity != null);
        
        newEntity.restoreFrom(oldEntity);
        newEntity.setId(oldEntity.getId());
        McHelper.setEyePos(newEntity, newEyePos, newEyePos);
        McHelper.updateBoundingBox(newEntity);
        newEntity.setYHeadRot(oldEntity.getYHeadRot());
        
        oldEntity.remove(Entity.RemovalReason.CHANGED_DIMENSION);
        ((IEEntity) oldEntity).ip_unsetRemoved();
        
        toWorld.addDuringTeleport(newEntity);
        
        return newEntity;
    }
    
    private boolean doesEntityClusterContainPlayer(Entity entity) {
        if (entity instanceof Player) {
            return true;
        }
        List<Entity> passengerList = entity.getPassengers();
        if (passengerList.isEmpty()) {
            return false;
        }
        return passengerList.stream().anyMatch(this::doesEntityClusterContainPlayer);
    }
    
    public boolean isJustTeleported(Entity entity, long valveTickTime) {
        long currGameTime = McHelper.getServerGameTime();
        Long lastTeleportGameTime = this.lastTeleportGameTime.getOrDefault(entity, -100000L);
        return currGameTime - lastTeleportGameTime < valveTickTime;
    }
    
    public static Entity teleportEntityGeneral(Entity entity, Vec3 targetPos, ServerLevel targetWorld) {
        if (entity instanceof ServerPlayer serverPlayer) {
            of(serverPlayer.server).forceTeleportPlayer(
                serverPlayer, targetWorld.dimension(), targetPos
            );
            return entity;
        }
        else {
            return teleportRegularEntityTo(entity, targetWorld.dimension(), targetPos);
        }
    }
    
    @SuppressWarnings("unchecked")
    public static <E extends Entity> E teleportRegularEntityTo(
        E entity, ResourceKey<Level> targetDim, Vec3 targetPos
    ) {
        if (entity.level().dimension() == targetDim) {
            entity.moveTo(
                targetPos.x,
                targetPos.y,
                targetPos.z,
                entity.getYRot(),
                entity.getXRot()
            );
            entity.setYHeadRot(entity.getYRot());
            return entity;
        }
        
        return (E) of(entity.getServer()).changeEntityDimension(
            entity,
            targetDim,
            targetPos.add(McHelper.getEyeOffset(entity)),
            true
        );
    }
    
    // make the mobs chase the player through portal
    // (only works in simple cases)
    private static void notifyChasersForPlayer(
        ServerPlayer player,
        Portal portal
    ) {
        List<Mob> chasers = McHelper.findEntitiesRough(
            Mob.class,
            player.level(),
            player.position(),
            1,
            e -> e.getTarget() == player
        );
        
        for (Mob chaser : chasers) {
            chaser.setTarget(null);
            notifyChaser(player, portal, chaser);
        }
    }
    
    private static void notifyChaser(
        ServerPlayer player,
        Portal portal,
        Mob chaser
    ) {
        Vec3 targetPos = player.position().add(portal.getNormal().scale(-0.1));
        
        UUID chaserId = chaser.getUUID();
        ServerLevel destWorld = ((ServerLevel) portal.getDestinationWorld());
        
        ServerTaskList.of(player.server).addTask(MyTaskList.withRetryNumberLimit(
            140,
            () -> {
                if (chaser.isRemoved()) {
                    // the chaser teleported
                    Entity newChaser = destWorld.getEntity(chaserId);
                    if (newChaser instanceof Mob) {
                        ((Mob) newChaser).setTarget(player);
                        return true;
                    }
                    else {
                        return false;
                    }
                }
                
                if (chaser.position().distanceTo(targetPos) < 2) {
                    chaser.getMoveControl().setWantedPosition(
                        targetPos.x, targetPos.y, targetPos.z, 1
                    );
                }
                else {
                    @Nullable
                    Path path = chaser.getNavigation().createPath(
                        BlockPos.containing(targetPos), 0
                    );
                    chaser.getNavigation().moveTo(path, 1);
                }
                return false;
            },
            () -> {}
        ));
    }
    
    private void evacuatePlayersFromDimension(ServerLevel world) {
        // teleportation modifies the player list
        List<ServerPlayer> players = new ArrayList<>(
            MiscHelper.getServer().getPlayerList().getPlayers()
        );
        for (ServerPlayer player : players) {
            if (player.level().dimension() == world.dimension()) {
                ServerLevel overWorld = McHelper.getOverWorldOnServer();
                BlockPos spawnPos = overWorld.getSharedSpawnPos();
                
                forceTeleportPlayer(
                    player, Level.OVERWORLD, Vec3.atCenterOf(spawnPos)
                );
                
                player.sendSystemMessage(Component.literal(
                    "Teleported to spawn pos because dimension %s had been removed".formatted(world.dimension().location())
                ));
            }
        }
    }
}
