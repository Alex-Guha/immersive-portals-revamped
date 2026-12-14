/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.block_manipulation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Tuple;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import org.apache.commons.lang3.Validate;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.compat.portal_pieces.IPPortalHopperAim;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipBlockInteraction;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalPlaceholderBlock;
import qouteall.imm_ptl.core.portal.PortalUtils;

import java.util.function.Supplier;

public class BlockManipulationClient {
    private static final Minecraft client = Minecraft.getInstance();
    
    public static ResourceKey<Level> remotePointedDim;
    public static HitResult remoteHitResult;
    /**
     * Immersive Portals Revamped: the portal the remote target is seen through, when it is a block past one portal (not
     * a ship or a far half); null otherwise
     */
    @Nullable
    public static Portal remotePortal;
    
    public static boolean isPointingToPortal() {
        return remotePointedDim != null;
    }
    
    @Nullable
    public static ClientLevel getRemotePointedWorld() {
        if (remotePointedDim == null) {
            return null;
        }
        return ClientWorldLoader.getWorld(BlockManipulationClient.remotePointedDim);
    }
    
    private static BlockHitResult createMissedHitResult(Vec3 from, Vec3 to) {
        Vec3 dir = to.subtract(from).normalize();
        
        return BlockHitResult.miss(to, Direction.getNearest(dir.x, dir.y, dir.z), BlockPos.containing(to));
    }
    
    private static boolean hitResultIsMissedOrNull(HitResult bhr) {
        return bhr == null || bhr.getType() == HitResult.Type.MISS;
    }
    
    public static void updatePointedBlock(float partialTick) {
        if (client.gameMode == null || client.level == null || client.player == null) {
            return;
        }
        
        remotePointedDim = null;
        remoteHitResult = null;
        remotePortal = null;
        // Immersive Aeronautics: forget the previous far-half target of a straddling ship
        IPShipBlockInteraction.onPickStart();

        if (!NeoForge.EVENT_BUS.post(new BlockManipulationServer.CrossPortalInteractionEvent(client.player)).canDo()) {
            return;
        }
        
        Vec3 cameraPos = client.gameRenderer.getMainCamera().getPosition();
        
        double reachDistance = client.player.blockInteractionRange();
        
        // Immersive Aeronautics: seated on a straddling ship or a crossing train with the head past its portal plane, the
        // player sees the destination (CrossPortalViewRendering): target there, from the head mapped through the portal
        qouteall.imm_ptl.core.compat.IPSeatedView.View seatedView = qouteall.imm_ptl.core.compat.IPSeatedView.of(partialTick);
        Portal seatedPortal = seatedView != null ? seatedView.portal() : null;
        if (seatedPortal != null) {
            Vec3 eyePos = client.player.getEyePosition(partialTick);
            Vec3 viewVector = client.player.getViewVector(partialTick);
            client.hitResult = createMissedHitResult(eyePos, eyePos.add(viewVector.scale(reachDistance)));
            client.crosshairPickEntity = null;
            updateTargetedBlockThroughPortal(
                eyePos, viewVector, client.player.level().dimension(), 0.0, reachDistance, seatedPortal, partialTick
            );
            return;
        }
        // Immersive Aeronautics: how far along the view the target is (to the portal when pointing through one)
        double[] targetDistance = {getCurrentTargetDistance()};

        PortalUtils.raytracePortalFromEntityView(client.player, partialTick, reachDistance, true, portal1 -> portal1.isInteractableBy(client.player)).ifPresent(pair -> {
            Portal portal = pair.getFirst();
            Vec3 hitPos = pair.getSecond().hitPos();
            double distanceToPortalPointing = hitPos.distanceTo(cameraPos);
            // Immersive Aeronautics: a bridge piece lies in front of its portal's plane, so the portal is never in
            // front of it; with the slack the portal took rays that hit a piece's side within 0.2 of the plane
            if (distanceToPortalPointing < getCurrentTargetDistance() + (isBridgePieceHit() ? 0 : 0.2)
                && !isFlushBlockHit(portal)) {
                client.hitResult = createMissedHitResult(cameraPos, hitPos);
                targetDistance[0] = distanceToPortalPointing;
                
                updateTargetedBlockThroughPortal(
                    cameraPos,
                    client.player.getViewVector(partialTick),
                    client.player.level().dimension(),
                    distanceToPortalPointing,
                    reachDistance,
                    portal,
                    partialTick
                );
            }
        });
        
        // Immersive Aeronautics: the far half of a Sable ship straddling a portal into this world is targeted in the
        // ship's own dimension (plot coordinates repeat between dimensions)
        Vec3 viewVector = client.player.getViewVector(partialTick);
        IPShipBlockInteraction.Target farHalf = IPShipBlockInteraction.pickFarHalf(
            client.level, cameraPos, cameraPos.add(viewVector.scale(reachDistance)), targetDistance[0], partialTick
        );
        if (farHalf != null) {
            client.hitResult = createMissedHitResult(
                cameraPos, cameraPos.add(viewVector.scale(Math.min(reachDistance, targetDistance[0])))
            );
            client.crosshairPickEntity = null;
            remoteHitResult = farHalf.hit();
            remotePointedDim = farHalf.dimension();
        }
    }
    
    private static double getCurrentTargetDistance() {
        Vec3 cameraPos = client.gameRenderer.getMainCamera().getPosition();
        
        if (hitResultIsMissedOrNull(client.hitResult)) {
            return 23333;
        }
        
        if (client.hitResult instanceof BlockHitResult) {
            BlockPos hitPos = ((BlockHitResult) client.hitResult).getBlockPos();
            if (client.level.getBlockState(hitPos).getBlock() == PortalPlaceholderBlock.instance
                && !isBridgePieceHit()) {
                return 23333;
            }
        }
        
        // Immersive Aeronautics: a hit on a Sable ship is in plot coordinates; measure where the ship is
        return cameraPos.distanceTo(IPShipBlockInteraction.toWorld(client.level, client.hitResult.getLocation()));
    }
    
    /**
     * Immersive Aeronautics: the crosshair is on a Create part's lone bridge piece in a portal block, or on the portal
     * block itself with a hopper in hand ({@link IPPortalHopperAim#isClickTarget}).
     */
    private static boolean isBridgePieceHit() {
        return client.hitResult instanceof BlockHitResult blockHit && blockHit.getType() == HitResult.Type.BLOCK
            && IPPortalHopperAim.isClickTarget(client.level, blockHit.getBlockPos(), client.player);
    }
    
    /**
     * Immersive Aeronautics: with a hopper or dropper in hand, the crosshair is on the face of a block that {@code portal}
     * lies flush on (IPPortalHopperAim): it stays there, so the hopper goes in front of the portal facing in.
     */
    private static boolean isFlushBlockHit(Portal portal) {
        return client.hitResult instanceof BlockHitResult blockHit && blockHit.getType() == HitResult.Type.BLOCK
            && IPPortalHopperAim.aims(client.player)
            && qouteall.imm_ptl.core.compat.portal_pieces.IPWallPortalCapabilities.covers(portal, blockHit.getBlockPos(), blockHit.getDirection());
    }

    private static void updateTargetedBlockThroughPortal(
        Vec3 cameraPos,
        Vec3 viewVector,
        ResourceKey<Level> playerDimension,
        double beginDistance,
        double endDistance,
        Portal portal,
        float partialTick
    ) {
        
        Vec3 from = portal.transformPoint(
            cameraPos.add(viewVector.scale(beginDistance))
        );
        Vec3 to = portal.transformPoint(
            cameraPos.add(viewVector.scale(endDistance))
        );
        
        ClipContext context = new ClipContext(
            from,
            to,
            ClipContext.Block.OUTLINE,
            ClipContext.Fluid.NONE,
            client.player
        );
        
        ClientLevel world = ClientWorldLoader.getWorld(portal.getDestDim());
        
        remoteHitResult = BlockGetter.traverseBlocks(
            from, to,
            context,
            (rayTraceContext, blockPos) -> {
                BlockState blockState = world.getBlockState(blockPos);
                
                if (blockState.getBlock() == PortalPlaceholderBlock.instance) {
                    return null;
                }
                if (blockState.getBlock() == Blocks.BARRIER) {
                    return null;
                }
                
                FluidState fluidState = world.getFluidState(blockPos);
                Vec3 start = rayTraceContext.getFrom();
                Vec3 end = rayTraceContext.getTo();
                
                //correct the start pos to avoid being considered inside block
                Vec3 correctedStart = start.subtract(end.subtract(start).scale(0.0015));
//                Vec3d correctedStart = start;
                VoxelShape solidShape = rayTraceContext.getBlockShape(blockState, world, blockPos);
                BlockHitResult blockHitResult = world.clipWithInteractionOverride(
                    correctedStart, end, blockPos, solidShape, blockState
                );
                VoxelShape fluidShape = rayTraceContext.getFluidShape(fluidState, world, blockPos);
                BlockHitResult fluidHitResult = fluidShape.clip(start, end, blockPos);
                double d = blockHitResult == null ? Double.MAX_VALUE :
                    rayTraceContext.getFrom().distanceToSqr(blockHitResult.getLocation());
                double e = fluidHitResult == null ? Double.MAX_VALUE :
                    rayTraceContext.getFrom().distanceToSqr(fluidHitResult.getLocation());
                return d <= e ? blockHitResult : fluidHitResult;
            },
            (rayTraceContext) -> {
                Vec3 vec3d = rayTraceContext.getFrom().subtract(rayTraceContext.getTo());
                return BlockHitResult.miss(
                    rayTraceContext.getTo(),
                    Direction.getNearest(vec3d.x, vec3d.y, vec3d.z),
                    BlockPos.containing(rayTraceContext.getTo())
                );
            }
        );
        
        if (remoteHitResult.getLocation().y < world.getMinBuildHeight() + 0.1) {
            remoteHitResult = new BlockHitResult(
                remoteHitResult.getLocation(),
                Direction.DOWN,
                ((BlockHitResult) remoteHitResult).getBlockPos(),
                ((BlockHitResult) remoteHitResult).isInside()
            );
        }
        
        // Immersive Aeronautics: Sable ships behind the portal, and far halves of ships straddling a portal into that
        // world, are targeted too (in the ship's own dimension)
        IPShipBlockInteraction.Target shipTarget = IPShipBlockInteraction.refineRemoteTarget(
            world, from, to, (BlockHitResult) remoteHitResult, partialTick
        );
        if (shipTarget != null) {
            remoteHitResult = shipTarget.hit();
            client.hitResult = createMissedHitResult(from, to);
            remotePointedDim = shipTarget.dimension();
            // Immersive Portals Revamped: a ship's block behind the portal is seen through it too
            remotePortal = shipTarget.dimension() == portal.getDestDim() ? portal : null;
            return;
        }
        
        if (remoteHitResult != null) {
            if (!world.getBlockState(((BlockHitResult) remoteHitResult).getBlockPos()).isAir()) {
                client.hitResult = createMissedHitResult(from, to);
                remotePointedDim = portal.getDestDim();
                remotePortal = portal;
            }
        }
        
    }
    
    /**
     * Immersive Aeronautics: the world the local player is interacting in while IP has switched to the remote target's
     * world ({@link #withSwitchedContext}), for NeoForge's interaction events; null otherwise
     */
    @Nullable
    public static Level switchedLevelFor(net.minecraft.world.entity.player.Player player) {
        if (!ClientWorldLoader.getIsWorldSwitched() || player != client.player || client.level == null) {
            return null;
        }
        return client.level;
    }

    /**
     * It will not switch the dimension of client player
     */
    public static <T> T withSwitchedContext(
        Supplier<T> func, boolean transformHitResult
    ) {
        Validate.notNull(remoteHitResult);
        
        ClientLevel remoteWorld = getRemotePointedWorld();
        Validate.notNull(remoteWorld);
        
        HitResult effectiveHitResult;
        
        if (transformHitResult && (remoteHitResult instanceof BlockHitResult blockHitResult)) {
            Tuple<BlockHitResult, ResourceKey<Level>> r =
                BlockManipulationServer.getHitResultForPlacing(remoteWorld, blockHitResult);
            effectiveHitResult = r.getA();
            remoteWorld = ClientWorldLoader.getWorld(r.getB());
            Validate.notNull(remoteWorld);
            Validate.notNull(effectiveHitResult);
        }
        else {
            effectiveHitResult = remoteHitResult;
        }
        
        return ClientWorldLoader.withSwitchedWorld(
            remoteWorld, () -> {
                HitResult originalHitResult = client.hitResult;
                client.hitResult = effectiveHitResult;
                try {
                    return func.get();
                }
                finally {
                    client.hitResult = originalHitResult;
                }
            }
        );
    }

    @Nullable
    public static String getDebugString() {
        if (remotePointedDim == null) {
            return null;
        }
        if (remoteHitResult instanceof BlockHitResult blockHitResult) {
            return "Point:%s %d %d %d".formatted(
                remotePointedDim.location(),
                blockHitResult.getBlockPos().getX(),
                blockHitResult.getBlockPos().getY(),
                blockHitResult.getBlockPos().getZ()
            );
        }
        else {
            return null;
        }
    }
}
