/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.render;

import com.mojang.datafixers.util.Pair;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.IPCGlobal;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.ScaleUtils;
import qouteall.imm_ptl.core.commands.PortalCommand;
import qouteall.imm_ptl.core.compat.IPHypertubeCompat;
import qouteall.imm_ptl.core.ducks.IECamera;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.render.context_management.RenderStates;
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo;
import qouteall.imm_ptl.core.teleportation.ClientTeleportationManager;

// in third person view it may render cross portal.
// if view bobbing make the camera go through portal before the actual player go through portal,
//  it will also render cross-portal
public class CrossPortalViewRendering {
    public static final Minecraft client = Minecraft.getInstance();
    
    // Immersive Aeronautics: whether the cross-portal view of a seated rider is being drawn
    private static boolean renderingSeatedView;
    
    public static boolean isRenderingSeatedView() {
        return renderingSeatedView;
    }
    
    // Immersive Aeronautics: where mods that move only the main camera put it, against vanilla's setup (the probe
    // camera below), at the last frame drawn without this view; and this frame's probe
    private static Vec3 mainCameraModOffset = Vec3.ZERO;
    private static Vec3 probePos;
    private static int probeFrame = -1;
    private static final double MAX_MAIN_CAMERA_MOD_OFFSET = 4.0;
    
    /**
     * Immersive Aeronautics: after the player's own view was drawn. Some mods move only the main camera
     * ({@code camera == gameRenderer.getMainCamera()}), not the probe camera this view is decided with: Aeronautics
     * Camera Sync's "Move camera" swings it about the feet on a tilted deck, up to about 0.4 blocks off the eye. That
     * camera went through a portal before the eye did, and with the probe still in front nothing drew the other side:
     * for those frames the view showed the portal's back face, then what is behind the portal. The probe takes their
     * offset of the last normal frame.
     */
    /**
     * Immersive Aeronautics: the client player crossed a portal: the offset above is of the world left behind, and is
     * measured again at the next frame drawn without this view (until then the eye decides).
     */
    public static void onClientCrossed() {
        mainCameraModOffset = Vec3.ZERO;
    }
    
    public static void afterMainView(Camera mainCamera) {
        if (probePos == null || probeFrame != RenderStates.frameIndex) {
            mainCameraModOffset = Vec3.ZERO;
            return;
        }
        Vec3 offset = mainCamera.getPosition().subtract(probePos);
        mainCameraModOffset = offset.lengthSqr() <= MAX_MAIN_CAMERA_MOD_OFFSET * MAX_MAIN_CAMERA_MOD_OFFSET ?
            offset : Vec3.ZERO;
    }
    
    // if rendered, return true
    public static boolean renderCrossPortalView() {
        if (!IPGlobal.enableCrossPortalView) {
            return false;
        }
        
        Entity cameraEntity = client.cameraEntity;
        
        Camera camera1 = new Camera();
        float cameraY = ((IECamera) RenderStates.originalCamera).ip_getCameraY();
        float lastCameraY = ((IECamera) RenderStates.originalCamera).ip_getLastCameraY();
        ((IECamera) camera1).ip_setCameraY(cameraY, lastCameraY);
        Camera camera = camera1;
        // Immersive Aeronautics: Hypertubes' camera eases by the time since this camera's last setup
        IPHypertubeCompat.carryCameraTime(RenderStates.originalCamera, camera);
        camera.setup(
            client.level, cameraEntity,
            isThirdPerson(),
            isFrontView(),
            RenderStates.getPartialTick()
        );
        IPHypertubeCompat.carryCameraTime(camera, RenderStates.originalCamera);
        // Immersive Aeronautics: where the main camera will be, mods that move only it included (afterMainView)
        probePos = camera.getPosition();
        probeFrame = RenderStates.frameIndex;
        if (mainCameraModOffset != Vec3.ZERO) {
            ((IECamera) camera).portal_setPos(probePos.add(mainCameraModOffset));
        }
    
        Vec3 realCameraPos = camera.getPosition();
        Vec3 isometricAdjustedOriginalCameraPos =
            TransformationManager.getIsometricAdjustedCameraPos(camera);
        
        Vec3 physicalPlayerHeadPos = ClientTeleportationManager.getPlayerEyePos(RenderStates.getPartialTick());
        // Immersive Aeronautics: seated on a straddling ship or a crossing train with the head past its portal plane, the
        // head is behind the portal in the world it is in: look from just in front of the plane, so the view goes through
        // the portal
        qouteall.imm_ptl.core.compat.IPSeatedView.View seatedView =
            qouteall.imm_ptl.core.compat.IPSeatedView.of(RenderStates.getPartialTick());
        Vec3 seatedViewOrigin = seatedView != null ? seatedView.origin() : null;
        if (seatedViewOrigin != null) {
            physicalPlayerHeadPos = seatedViewOrigin;
        }
        
        Pair<Portal, Vec3> portalHit = PortalCommand.raytracePortals(
            client.level, physicalPlayerHeadPos, isometricAdjustedOriginalCameraPos, true
        ).orElse(null);
        
        if (portalHit == null) {
            return false;
        }
        
        Portal portal = portalHit.getFirst();
        Vec3 hitPos = portalHit.getSecond();
        
        if (!portal.canTeleportEntity(cameraEntity)) {
            return false;
        }
        
        Vec3 renderingCameraPos;
        
        if (isThirdPerson()) {
            double distance = getThirdPersonMaxDistance();
            
            Vec3 thirdPersonPos = realCameraPos.subtract(physicalPlayerHeadPos).normalize()
                .scale(distance).add(physicalPlayerHeadPos);
            
            renderingCameraPos = getThirdPersonCameraPos(thirdPersonPos, portal, hitPos);
        }
        else {
            renderingCameraPos = portal.transformPoint(realCameraPos);
        }
        
        ((IECamera) RenderStates.originalCamera).portal_setPos(renderingCameraPos);
        
        WorldRenderInfo worldRenderInfo = new WorldRenderInfo.Builder()
            .setWorld(ClientWorldLoader.getWorld(portal.getDestDim()))
            .setCameraPos(renderingCameraPos)
            .setCameraTransformation(portal.getAdditionalCameraTransformation())
            .setOverwriteCameraTransformation(false)
            .setDescription(null)
            .setRenderDistance(client.options.getEffectiveRenderDistance())
            // Immersive Aeronautics: in first person this view stands in for the player's own (a seated rider behind
            // the plane, a camera a mod moved through it before the eye): it keeps the hand and view bobbing, or the
            // hand blinks out and the view jumps for those frames
            .setDoRenderHand(!isThirdPerson())
            .setEnableViewBobbing(!isThirdPerson())
            .build();
        
        // Immersive Aeronautics: while a seated rider looks through the portal it sits behind, the main camera is moved
        // into the destination's coordinates, so IP's checks against drawing the player too near the camera
        // (CrossPortalEntityRenderer) compare positions of two worlds: a pass of the player's own world drew the
        // player's head around the camera. Don't draw the player in any pass of this view
        renderingSeatedView = seatedViewOrigin != null;
        try {
            IPCGlobal.renderer.invokeWorldRendering(worldRenderInfo);
        }
        finally {
            renderingSeatedView = false;
        }
        
        return true;
    }
    
    private static boolean isFrontView() {
        return client.options.getCameraType().isMirrored();
    }
    
    private static boolean isThirdPerson() {
        return !client.options.getCameraType().isFirstPerson();
    }
    
    /**
     * {@link Camera#getMaxZoom}
     */
    @SuppressWarnings("JavadocReference")
    private static Vec3 getThirdPersonCameraPos(Vec3 endPos, Portal portal, Vec3 startPos) {
        Vec3 rtStart = portal.transformPoint(startPos);
        Vec3 rtEnd = portal.transformPoint(endPos);
        assert client.cameraEntity != null;
        BlockHitResult blockHitResult = portal.getDestinationWorld().clip(
            new ClipContext(
                rtStart,
                rtEnd,
                ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE,
                client.cameraEntity
            )
        );
        
        if (blockHitResult.getType() == HitResult.Type.BLOCK) {
            return rtStart.add(rtEnd.subtract(rtStart).normalize().scale(
                getThirdPersonMaxDistance()
            ));
        }
        
        return blockHitResult.getLocation();
    }
    
    private static double getThirdPersonMaxDistance() {
        return 4.0d * ScaleUtils.computeThirdPersonScale(client.player);
    }
    
    //    private static Vec3d getThirdPersonCameraPos(Portal portalHit, Camera resuableCamera) {
//        return CHelper.withWorldSwitched(
//            client.cameraEntity,
//            portalHit,
//            () -> {
//                World destinationWorld = portalHit.getDestinationWorld();
//                resuableCamera.update(
//                    destinationWorld,
//                    client.cameraEntity,
//                    true,
//                    isInverseView(),
//                    RenderStates.tickDelta
//                );
//                return resuableCamera.getPos();
//            }
//        );
//    }
}
