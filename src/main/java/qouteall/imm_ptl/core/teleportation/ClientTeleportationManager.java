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
import de.nick1st.imm_ptl.events.ClientCleanupEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import org.apache.commons.lang3.Validate;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.IPMcHelper;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.ScaleUtilsClient;
import qouteall.imm_ptl.core.api.PortalAPI;
import qouteall.imm_ptl.core.collision.CollisionHelper;
import qouteall.imm_ptl.core.collision.PortalCollisionHandler;
import qouteall.imm_ptl.core.compat.GravityChangerInterface;
import qouteall.imm_ptl.core.compat.sable_integration.IPSableCompatHelper;
import qouteall.imm_ptl.core.ducks.IEAbstractClientPlayer;
import qouteall.imm_ptl.core.ducks.IEClientPlayNetworkHandler;
import qouteall.imm_ptl.core.ducks.IEEntity;
import qouteall.imm_ptl.core.ducks.IEGameRenderer;
import qouteall.imm_ptl.core.ducks.IEMinecraftClient;
import qouteall.imm_ptl.core.ducks.IEParticleManager;
import qouteall.imm_ptl.core.network.ImmPtlNetworking;
import qouteall.imm_ptl.core.network.PacketRedirectionClient;
import qouteall.imm_ptl.core.platform_specific.O_O;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalExtension;
import qouteall.imm_ptl.core.portal.animation.ClientPortalAnimationManagement;
import qouteall.imm_ptl.core.portal.animation.StableClientTimer;
import qouteall.imm_ptl.core.render.FrontClipping;
import qouteall.imm_ptl.core.render.MyGameRenderer;
import qouteall.imm_ptl.core.render.TransformationManager;
import qouteall.imm_ptl.core.render.context_management.FogRendererContext;
import qouteall.imm_ptl.core.render.context_management.RenderStates;
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.my_util.Plane;
import qouteall.q_misc_util.my_util.Vec2d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

//@OnlyIn(Dist.CLIENT)
public class ClientTeleportationManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    
    public static final Minecraft client = Minecraft.getInstance();
    
    public static long tickTimeForTeleportation = 0;
    private static long lastTeleportGameTime = 0;
    private static long teleportTickTimeLimit = 0;
    
    private static Vec3 lastPlayerEyePos = null;
    private static long lastRecordStableTickTime = 0;
    private static float lastRecordStablePartialTicks = 0;
    
    // for debug
    public static boolean isTeleportingTick = false;
    public static boolean isTeleportingFrame = false;
    public static boolean isTicking = false;
    
    private static final int teleportLimitPerFrame = 3;
    
    private static long teleportationCounter = 0;
    
    public static void init() {
        NeoForge.EVENT_BUS.addListener(IPGlobal.PostClientTickEvent.class, postClientTickEvent -> ClientTeleportationManager.tick());

        NeoForge.EVENT_BUS.addListener(ClientCleanupEvent.class, e -> {
            lastPlayerEyePos = null;
//            disableTeleportFor(2);
        });
    }
    
    private static void tick() {
        tickTimeForTeleportation++;
        changePlayerMotionIfCollidingWithPortal();
        
        isTeleportingTick = false;
    }
    
    public static void acceptSynchronizationDataFromServer(
        ResourceKey<Level> dimension,
        Vec3 pos,
        boolean forceAccept
    ) {
        if (!forceAccept) {
            if (isTeleportingFrequently()) {
                return;
            }
            // newly teleported by vanilla means
            if (client.player.tickCount < 200) {
                return;
            }
        }
        if (client.player.level().dimension() != dimension) {
            forceTeleportPlayer(dimension, pos);
        }
    }
    
    public static void manageTeleportation(boolean isTicking_) {
        if (IPGlobal.disableTeleportation) {
            return;
        }
        
        isTicking = isTicking_;
        
        teleportationCounter++;
        
        isTeleportingFrame = false;
        
        if (client.level == null || client.player == null) {
            lastPlayerEyePos = null;
            return;
        }
        
        // not initialized
        if (client.player.xo == 0 && client.player.yo == 0 && client.player.zo == 0) {
            return;
        }
        
        client.getProfiler().push("ip_teleport");
        
        ClientPortalAnimationManagement.foreachCustomAnimatedPortals(
            portal -> {
                // update teleportation-related data
                PortalExtension.forClusterPortals(
                    portal, p -> p.animation.updateClientState(p, teleportationCounter)
                );
            }
        );

//        ClientPortalAnimationManagement.debugCheck();
        
        // the real partial ticks (not from stable timer)
        float realPartialTicks = RenderStates.getPartialTick();
        
        TeleportationUtil.Teleportation lastTeleportation = null;
        ResourceKey<Level> originalDim = client.player.level().dimension();

        // Immersive Aeronautics: a player seated on a ship goes through onto their seat proxy here, when the server says
        // so (the flag is set only with Sable present)
        if (qouteall.imm_ptl.core.compat.sable_straddle.IPSeatProxiesClientAccess.pendingCross) {
            qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleSeatsClient.performCross(realPartialTicks);
        }
        if (qouteall.imm_ptl.core.compat.sable_straddle.IPSeatProxiesClientAccess.pendingLook) {
            qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleSeatsClient.restoreLook();
        }
        // Immersive Aeronautics: a player seated on an elevator car moves onto its far copy the frame their eyes pass
        // the plane (IPSeatedCrossingHandled vehicles exist only with Create, so the class is loaded only then)
        if (client.player.getVehicle() instanceof qouteall.imm_ptl.core.compat.IPSeatedCrossingHandled) {
            qouteall.imm_ptl.core.compat.create_integration.IPElevatorSeatCrossingClient.manage(realPartialTicks);
        }

        if (lastPlayerEyePos != null) {
            for (int i = 0; i <= teleportLimitPerFrame; i++) {
                TeleportationUtil.Teleportation teleportation = tryTeleport(realPartialTicks);
                if (teleportation == null) {
                    break;
                }
                else {
                    lastTeleportation = teleportation;
                    if (i != 0) {
                        LOGGER.info("The client player made a combo-teleport");
                        if (i == teleportLimitPerFrame) {
                            // we should reject combo teleportation of too many layers
                            // if not, the player can escape a fractal scale box from the portal that overlaps its two sides
                            LOGGER.info("Combo teleport out of limit. Reject teleportation!");
                            Vec3 oldPos =
                                lastPlayerEyePos.subtract(McHelper.getEyeOffset(client.player));
                            forceTeleportPlayer(
                                originalDim,
                                oldPos.add(teleportation.worldSurfaceNormal().scale(-0.001))
                            );
                            client.player.setDeltaMovement(
                                teleportation.worldSurfaceNormal().scale(-0.1)
                            );
                            lastTeleportation = null;
                            break;
                        }
                    }
                }
            }
        }
        
        if (lastTeleportation != null) {
            // Immersive Aeronautics: the main camera's offset was measured in the world left behind
            qouteall.imm_ptl.core.render.CrossPortalViewRendering.onClientCrossed();
            if (PortalExtension.get(lastTeleportation.portal()).adjustPositionAfterTeleport) {
                adjustPlayerPosition(client.player);
            }
        }
        
        lastPlayerEyePos = getPlayerEyePos(realPartialTicks);
        lastRecordStableTickTime = StableClientTimer.getStableTickTime();
        lastRecordStablePartialTicks = StableClientTimer.getStablePartialTicks();
        
        client.getProfiler().pop();
    }
    
    private static record TeleportationRec(
        Portal portal, Vec2d portalLocalXY, Vec3 collisionPos
    ) {}
    
    // return null if failed
    @Nullable
    private static TeleportationUtil.Teleportation tryTeleport(float partialTicks) {
        LocalPlayer player = client.player;
        assert player != null;

        // Immersive Aeronautics: a player seated on a Sable ship crosses with the ship, never on their own
        if (IPSableCompatHelper.isRidingOnShip(player)) {
            return null;
        }

        // Immersive Aeronautics: a player seated on an elevator car is handed over at the plane by the server
        if (player.getVehicle() instanceof qouteall.imm_ptl.core.compat.IPSeatedCrossingHandled) {
            return null;
        }

        // Immersive Aeronautics: a player riding another player (Carry On) crosses with the carrier, never on their own
        if (player.getVehicle() instanceof net.minecraft.world.entity.player.Player) {
            return null;
        }

        Vec3 thisFrameEyePos = getPlayerEyePos(partialTicks);

        if (lastPlayerEyePos.distanceToSqr(thisFrameEyePos) > 1600) {
            // when the player is moving too fast, don't do teleportation
            return null;
        }
        
        assert client.level != null;
        long currentGameTime = client.level.getGameTime();
        
        Vec3 lastTickEyePos = McHelper.getLastTickEyePos(player);
        Vec3 thisTickEyePos = McHelper.getEyePos(player);
        
        ArrayList<TeleportationUtil.Teleportation> teleportationCandidates = new ArrayList<>();
        IPMcHelper.traverseNearbyPortals(
            player.level(),
            thisFrameEyePos,
            IPGlobal.maxNormalPortalRadius + 1,
            portal -> {
                if (!portal.canTeleportEntity(player)) {
                    return;
                }
                
                // Separately handle dynamic teleportation and static teleportation.
                // Although the dynamic teleportation code can handle static teleportation.
                // I want the dynamic teleportation bugs to not affect static teleportation.
                if (portal.animation.clientLastFramePortalStateCounter == teleportationCounter - 1
                    && portal.animation.clientLastFramePortalState != null
                    && portal.animation.lastTickAnimatedState != null
                    && portal.animation.thisTickAnimatedState != null
                ) {
                    // the portal is running a real animation
                    assert portal.animation.clientCurrentFramePortalState != null;
                    
                    TeleportationUtil.Teleportation teleportation =
                        TeleportationUtil.checkDynamicTeleportation(
                            portal,
                            portal.animation.clientLastFramePortalState,
                            portal.animation.clientCurrentFramePortalState,
                            lastPlayerEyePos,
                            thisFrameEyePos,
                            portal.animation.lastTickAnimatedState,
                            portal.animation.thisTickAnimatedState,
                            lastTickEyePos,
                            thisTickEyePos,
                            partialTicks
                        );
                    
                    if (teleportation != null) {
                        teleportationCandidates.add(teleportation);
                    }
                }
                else {
                    // the portal is static
                    TeleportationUtil.Teleportation teleportation =
                        TeleportationUtil.checkStaticTeleportation(
                            portal,
                            lastPlayerEyePos, thisFrameEyePos,
                            lastTickEyePos, thisTickEyePos
                        );
                    if (teleportation != null) {
                        teleportationCandidates.add(teleportation);
                    }
                }
            }
        );
        
        TeleportationUtil.Teleportation teleportation = teleportationCandidates
            .stream()
            .min(Comparator.comparingDouble(
                p -> p.worldCollisionPoint().distanceToSqr(lastPlayerEyePos)
            ))
            .orElse(null);
        
        
        if (teleportation != null) {
            Portal portal = teleportation.portal();
            Vec3 collidingPos = teleportation.worldCollisionPoint();
            
            client.getProfiler().push("portal_teleport");
            teleportPlayer(teleportation, partialTicks);
            client.getProfiler().pop();
            
            boolean allowOverlappedTeleport = portal.respectParallelOrientedPortal();
            
            // avoid teleporting through parallel portal due to floating point inaccuracy
            double adjustment = allowOverlappedTeleport ? -0.001 : 0.001;
            
            Vec3 newDelta = teleportation.newThisTickEyePos()
                .subtract(teleportation.newLastTickEyePos());
            if (!teleportation.isDynamic()) {
                // Immersive Portals Revamped: the checkpoint goes past the destination plane the way the eye went
                // through the portal, not the way the player moved this tick. The check at the end of a tick compares
                // eyes up to the start of the tick: a player who stepped back during it has a tick motion pointing
                // back, which put the checkpoint behind the destination plane. The next trace then crossed the
                // destination's other face, bounced between the two sides until the combo limit, and that left the
                // player on the far face of the portal they never went through.
                Vec3 crossingDelta = portal.transformPoint(teleportation.currentWorldEyePos())
                    .subtract(portal.transformPoint(teleportation.lastWorldEyePos()));
                if (crossingDelta.dot(newDelta) < 0) {
                    LOGGER.info("[IPR] crossed {} while stepping back within the tick: the player returns through the destination portal",
                        portal.getUUID());
                }
                newDelta = crossingDelta;
            }

            lastPlayerEyePos = teleportation.teleportationCheckpoint()
                .add(newDelta.scale(adjustment));
            
            return teleportation;
        }
        else {
            return null;
        }
    }
    
    public static Vec3 getPlayerEyePos(float partialTick) {
        return client.player.getEyePosition(partialTick);
    }
    
    private static void teleportPlayer(
        TeleportationUtil.Teleportation teleportation, float partialTicks
    ) {
        Portal portal = teleportation.portal();
        
        if (tickTimeForTeleportation <= teleportTickTimeLimit) {
            Helper.log("Client player teleportation rejected");
            return;
        }
        
        lastTeleportGameTime = tickTimeForTeleportation;
        
        LocalPlayer player = client.player;
        Validate.isTrue(player != null);
        
        ResourceKey<Level> toDimension = portal.getDestDim();
        float partialTick = RenderStates.getPartialTick();
        
        Entity vehicle = player.getVehicle();
        Vec3 oldVehiclePos = vehicle != null ? vehicle.position() : null;

        Vec3 thisTickEyePos = McHelper.getEyePos(player);
        Vec3 lastTickEyePos = McHelper.getLastTickEyePos(player);
        
        Vec3 newThisTickEyePos = teleportation.newThisTickEyePos();
        Vec3 newLastTickEyePos = teleportation.newLastTickEyePos();
        
        ClientLevel fromWorld = client.level;
        ResourceKey<Level> fromDimension = fromWorld.dimension();
        
        if (fromDimension != toDimension) {
            ClientLevel toWorld = ClientWorldLoader.getWorld(toDimension);
            
            changePlayerDimension(player, fromWorld, toWorld, newThisTickEyePos);
        }
        
        McHelper.setEyePos(player, newThisTickEyePos, newLastTickEyePos);
        McHelper.updateBoundingBox(player);

        Vec3 oldRealVelocity = McHelper.getWorldVelocity(player);
        TransformationManager.managePlayerRotationAndChangeGravity(portal);
        McHelper.setWorldVelocity(player, oldRealVelocity); // reset velocity change
        
        TeleportationUtil.PortalPointVelocity portalPointVelocity = teleportation.portalPointVelocity();
        TeleportationUtil.transformEntityVelocity(portal, player, portalPointVelocity, thisTickEyePos);
        
        if (vehicle != null) {
            TeleportationUtil.transformEntityVelocity(portal, vehicle, portalPointVelocity, oldVehiclePos);
        }
        
        ScaleUtilsClient.onClientPlayerTeleported(portal);
        
        // Immersive Aeronautics: a physics staff drag turns with the player's view
        qouteall.imm_ptl.core.compat.sable_integration.IPPhysicsStaffHooks.onClientPlayerTeleported(portal);
        // Immersive Aeronautics: a frustum captured with F3+U follows the player through (IPFrustumCapture)
        qouteall.imm_ptl.core.render.IPFrustumCapture.onPlayerCrossed(portal);
        // Immersive Aeronautics: Distant Horizons does not count a crossing as camera speed (IPDhCrossingSpeed)
        qouteall.imm_ptl.core.compat.dh_integration.IPDhCrossingSpeed.onPlayerCrossed();
        
        player.connection.send(new ServerboundCustomPayloadPacket(
            new ImmPtlNetworking.TeleportPacket(
                PortalAPI.clientDimKeyToInt(fromDimension),
                thisTickEyePos,
                portal.getUUID()
            )));
        
        PortalCollisionHandler.updateCollidingPortalAfterTeleportation(
            player, newThisTickEyePos, newLastTickEyePos, RenderStates.getPartialTick()
        );
        
        McHelper.adjustVehicle(player);
        
        //because the teleportation may happen before rendering
        //but after pre render info being updated
        RenderStates.updatePreRenderInfo(partialTick);
        
        if (teleportation.isDynamic()) {
            LOGGER.info(
                """
                    Client Teleported Dynamically
                    portal: {}
                    tickTime: {}
                    during ticking: {}
                    counter: {}
                    eye pos (by frame): {} -> {}
                    partial ticks: {}
                    new immediate eye pos: {}
                    portal origin/normal: {} {}
                    portal dest/content dir: {} {}""",
                portal, tickTimeForTeleportation, isTicking, teleportationCounter,
                teleportation.lastWorldEyePos(), teleportation.currentWorldEyePos(), partialTicks,
                teleportation.newLastTickEyePos().lerp(teleportation.newThisTickEyePos(), partialTick),
                portal.getOriginPos(), portal.getNormal(),
                portal.getDestPos(), portal.getContentDirection()
            );
        }
        else {
            LOGGER.info(
                """
                    Client Teleported Statically
                    portal: {}
                    eye pos: {} -> {}""",
                portal, teleportation.lastWorldEyePos(), teleportation.currentWorldEyePos()
            );
        }
        
        isTeleportingTick = true;
        isTeleportingFrame = true;
        
        MyGameRenderer.vanillaTerrainSetupOverride = 1;
    }
    
    
    public static boolean isTeleportingFrequently() {
        return (tickTimeForTeleportation - lastTeleportGameTime <= 100) ||
            (tickTimeForTeleportation <= teleportTickTimeLimit);
    }
    
    public static void forceTeleportPlayer(ResourceKey<Level> toDimension, Vec3 destination) {
        LOGGER.info("client player force teleported {} {}", toDimension.location(), destination);
        
        ClientLevel fromWorld = client.level;
        assert fromWorld != null;
        ResourceKey<Level> fromDimension = fromWorld.dimension();
        LocalPlayer player = client.player;
        assert player != null;
        if (fromDimension != toDimension) {
            ClientLevel toWorld = ClientWorldLoader.getWorld(toDimension);
            Vec3 eyeOffset = McHelper.getEyeOffset(player);
            changePlayerDimension(player, fromWorld, toWorld, destination.add(eyeOffset));
        }
        
        player.setPos(destination.x, destination.y, destination.z);
        McHelper.adjustVehicle(player);
        
        lastPlayerEyePos = null;
        
        RenderStates.updatePreRenderInfo(RenderStates.getPartialTick());
        MyGameRenderer.vanillaTerrainSetupOverride = 1;
    }

    /**
     * Immersive Aeronautics: the server set the player's position in their own world (a position packet, applied right
     * after this). The crossing check traces the eye from the last frame to this one, so a jump across a portal's
     * opening counted as a walk through it: a player the server carried with a ship through a portal into the same
     * world was teleported through the portal a second time, a portal's distance past where they belong. As
     * {@link #forceTeleportPlayer} does for another world, the next frame starts a new trace.
     */
    public static void onServerSetPosition() {
        lastPlayerEyePos = null;
    }

    /**
     * {@link ClientPacketListener#handleRespawn(ClientboundRespawnPacket)}
     */
    public static void changePlayerDimension(
        LocalPlayer player, ClientLevel fromWorld, ClientLevel toWorld, Vec3 newEyePos
    ) {
        Validate.isTrue(!WorldRenderInfo.isRendering());
        Validate.isTrue(!FrontClipping.isClippingEnabled);
        Validate.isTrue(!PacketRedirectionClient.getIsProcessingRedirectedMessage());
        
        Entity vehicle = player.getVehicle();
        player.unRide();
        
        ResourceKey<Level> toDimension = toWorld.dimension();
        ResourceKey<Level> fromDimension = fromWorld.dimension();
        
        ((IEClientPlayNetworkHandler) client.getConnection()).ip_setWorld(toWorld);
        
        fromWorld.removeEntity(player.getId(), Entity.RemovalReason.CHANGED_DIMENSION);
        
        ((IEEntity) player).ip_setWorld(toWorld);
        
        McHelper.setEyePos(player, newEyePos, newEyePos);
        McHelper.updateBoundingBox(player);
        
        ((IEEntity) player).ip_unsetRemoved();
        
        toWorld.addEntity(player);
        ((IEAbstractClientPlayer) player).ip_setClientLevel(toWorld);
        
        IEGameRenderer gameRenderer = (IEGameRenderer) Minecraft.getInstance().gameRenderer;
        gameRenderer.ip_setLightmapTextureManager(ClientWorldLoader
            .getDimensionRenderHelper(toDimension).lightmapTexture);
        
        client.level = toWorld;
        ((IEMinecraftClient) client).ip_setWorldRenderer(
            ClientWorldLoader.getWorldRenderer(toDimension)
        );
        
        if (client.particleEngine != null) {
            // avoid clearing all particles
            ((IEParticleManager) client.particleEngine).ip_setWorld(toWorld);
        }
        
        client.getBlockEntityRenderDispatcher().setLevel(toWorld);
        
        if (vehicle != null) {
            Vec3 offset = McHelper.getVehicleOffsetFromPassenger(vehicle, player);
            Vec3 vehiclePos = player.position().add(offset);
            moveClientEntityAcrossDimension(
                vehicle, toWorld,
                vehiclePos
            );
            McHelper.setPosAndLastTickPos(
                vehicle,
                player.position().add(offset),
                McHelper.lastTickPosOf(player).add(offset)
            );
            player.startRiding(vehicle, true);
        }
        
        Helper.log(String.format(
            "Client Changed Dimension from %s to %s time: %s age: %s",
            fromDimension.location(),
            toDimension.location(),
            tickTimeForTeleportation,
            player.tickCount
        ));
        
        FogRendererContext.onPlayerTeleport(fromDimension, toDimension);
        
        O_O.onPlayerChangeDimensionClient(fromDimension, toDimension);
    }
    
    private static void changePlayerMotionIfCollidingWithPortal() {
        LocalPlayer player = client.player;
        
        Portal portal = ((IEEntity) player).ip_getCollidingPortal();
        
        if (portal != null) {
            if (PortalExtension.get(portal).motionAffinity > 0) {
                changeMotion(player, portal);
            }
            else if (PortalExtension.get(portal).motionAffinity < 0) {
                if (player.getDeltaMovement().length() > 0.7) {
                    changeMotion(player, portal);
                }
            }
        }
    }
    
    private static void changeMotion(Entity player, Portal portal) {
        Vec3 velocity = player.getDeltaMovement();
        player.setDeltaMovement(velocity.scale(1 + PortalExtension.get(portal).motionAffinity));
    }
    
    //foot pos, not eye pos
    public static void moveClientEntityAcrossDimension(
        Entity entity,
        ClientLevel newWorld,
        Vec3 newPos
    ) {
        ClientLevel oldWorld = (ClientLevel) entity.level();
        oldWorld.removeEntity(entity.getId(), Entity.RemovalReason.CHANGED_DIMENSION);
        ((IEEntity) entity).ip_setWorld(newWorld);
        entity.setPos(newPos.x, newPos.y, newPos.z);
        ((IEEntity) entity).ip_unsetRemoved();
        newWorld.addEntity(entity);
        Validate.isTrue(!entity.isRemoved());
    }
    
    public static void disableTeleportFor(int ticks) {
        teleportTickTimeLimit = tickTimeForTeleportation + ticks;
    }
    
    private static void adjustPlayerPosition(LocalPlayer player) {
        if (player.isSpectator()) {
            return;
        }
        
        if (player.getVehicle() != null) {
            return;
        }
        
        AABB playerBoundingBox = player.getBoundingBox();
        PortalCollisionHandler portalCollisionHandler = ((IEEntity) player).ip_getPortalCollisionHandler();
        List<Portal> collidingPortals = portalCollisionHandler == null ?
            Collections.emptyList() : portalCollisionHandler.getCollidingPortals();
        
        Direction gravityDir = GravityChangerInterface.invoker.getGravityDirection(player);
        Direction levitationDir = gravityDir.getOpposite();
        Vec3 eyeOffset = GravityChangerInterface.invoker.getEyeOffset(player);
        
        AABB bottomHalfBox = playerBoundingBox.contract(eyeOffset.x / 2, eyeOffset.y / 2, eyeOffset.z / 2);
        Function<VoxelShape, VoxelShape> shapeFilter = c -> {
            VoxelShape curr = c;
            for (Portal collidingPortal : collidingPortals) {
                Plane outerClipping = collidingPortal.getPortalShape()
                    .getOuterClipping(collidingPortal.getThisSideState());

                if (outerClipping != null) {
                    curr = CollisionHelper.clipVoxelShape(
                        curr, outerClipping.pos(), outerClipping.normal()
                    );
                    if (curr == null) {
                        return null;
                    }
                }
            }
            
            return curr;
        };
        
        AABB collisionUnion = CollisionHelper.getTotalBlockCollisionBox(
            player, bottomHalfBox, shapeFilter
        );
        
        if (collisionUnion == null) {
            return;
        }
        
        Vec3 anchor = player.position();
        AABB collisionUnionLocal = Helper.transformBox(
            collisionUnion, v -> GravityChangerInterface.invoker.transformWorldToPlayer(
                gravityDir, v.subtract(anchor)
            )
        );
        
        AABB playerBoxLocal = Helper.transformBox(
            playerBoundingBox, v -> GravityChangerInterface.invoker.transformWorldToPlayer(
                gravityDir, v.subtract(anchor)
            )
        );
        
        double targetLocalY = collisionUnionLocal.maxY + 0.01;
        double originalLocalY = playerBoxLocal.minY;
        double delta = targetLocalY - originalLocalY;
        
        if (delta <= 0) {
            return;
        }
        
        Vec3 levitationVec = Vec3.atLowerCornerOf(levitationDir.getNormal());
        
        Vec3 offset = levitationVec.scale(delta);
        
        final int ticks = 5;
        
        Helper.log("Adjusting Client Player Position");
        
        int[] counter = {0};
        IPGlobal.CLIENT_TASK_LIST.addTask(() -> {
            if (player.isRemoved()) {
                return true;
            }
            
            if (GravityChangerInterface.invoker.getGravityDirection(player) != gravityDir) {
                return true;
            }
            
            if (counter[0] >= 5) {
                return true;
            }
            
            counter[0]++;
            
            double len = player.position().subtract(anchor).dot(levitationVec);
            if (len < -1 || len > 2) {
                // stop early
                return true;
            }
            
            double progress = ((double) counter[0]) / ticks;
            progress = TransformationManager.mapProgress(progress);
            
            Vec3 expectedPos = anchor.add(offset.scale(progress));
            
            Vec3 newPos = Helper.putCoordinate(player.position(), levitationDir.getAxis(),
                Helper.getCoordinate(expectedPos, levitationDir.getAxis())
            );
            
            Portal currentCollidingPortal = ((IEEntity) player).ip_getCollidingPortal();
            if (currentCollidingPortal != null) {
                Vec3 eyePos = McHelper.getEyePos(player);
                Vec3 newEyePos = newPos.add(McHelper.getEyeOffset(player));
                if (currentCollidingPortal.rayTrace(eyePos, newEyePos) != null) {
                    return true; // avoid going back into the portal
                }
            }
            
            player.setPosRaw(newPos.x, newPos.y, newPos.z);
            McHelper.updateBoundingBox(player);
            
            return false;
        });
        
    }
    
    public static class RemoteCallables {
        // living entities do position interpolation
        // it may interpolate into unloaded chunks and stuck
        // avoid position interpolation
        public static void updateEntityPos(
            ResourceKey<Level> dim,
            int entityId,
            Vec3 pos
        ) {
            ClientLevel world = ClientWorldLoader.getWorld(dim);
            
            Entity entity = world.getEntity(entityId);
            
            if (entity == null) {
                Helper.err("cannot find entity to update position");
                return;
            }
            
            // both of them are important for Minecart
            entity.setPos(pos);
            entity.lerpTo(
                pos.x, pos.y, pos.z,
                entity.getYRot(), entity.getXRot(),
                0
            );
            entity.setPos(pos);
        }
    }
}
