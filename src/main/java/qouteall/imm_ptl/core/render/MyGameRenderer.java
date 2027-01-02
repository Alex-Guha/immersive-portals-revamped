/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.render;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import de.nick1st.imm_ptl.events.ClientCleanupEvent;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import qouteall.imm_ptl.core.CHelper;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.IPCGlobal;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.block_manipulation.BlockManipulationClient;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipBlockInteraction;
import qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface;
import qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumInterface;
import qouteall.imm_ptl.core.ducks.IEGameRenderer;
import qouteall.imm_ptl.core.ducks.IEMinecraftClient;
import qouteall.imm_ptl.core.ducks.IEParticleManager;
import qouteall.imm_ptl.core.ducks.IEWorldRenderer;
import qouteall.imm_ptl.core.miscellaneous.IPVanillaCopy;
import qouteall.imm_ptl.core.mixin.client.render.IERenderSystem;
import qouteall.imm_ptl.core.mixin.client.render.IESectionRenderDispatcher;
import qouteall.imm_ptl.core.render.context_management.DimensionRenderHelper;
import qouteall.imm_ptl.core.render.context_management.FogRendererContext;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;
import qouteall.imm_ptl.core.render.context_management.RenderStates;
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo;
import qouteall.q_misc_util.my_util.LimitedLogger;

import java.util.Stack;
import java.util.function.Consumer;

//@OnlyIn(Dist.CLIENT)
public class MyGameRenderer {
    public static final Minecraft client = Minecraft.getInstance();
    
    private static final LimitedLogger limitedLogger = new LimitedLogger(10);
    
//    public static final int MAX_SECONDARY_BUFFER_NUM = 2;
    
    // portal rendering and outer world rendering uses different buffer builder storages
    private static Stack<RenderBuffers> secondaryRenderBuffers = new Stack<>();
    private static int usingRenderBuffersObjectNum = 0;
    
    // the vanilla visibility sections discovery code is multithreaded
    // when the player teleports through a portal, on the first frame it will not work normally
    // so use IP's non-multi-threaded algorithm at the first frame
    public static int vanillaTerrainSetupOverride = 0;
    
    public static boolean enablePortalCaveCulling = true;
    
    public static void init() {
        NeoForge.EVENT_BUS.addListener(ClientCleanupEvent.class, e -> secondaryRenderBuffers.clear());
    }
    
    @Nullable
    private static RenderBuffers acquireRenderBuffersObject() {
//        if (usingRenderBuffersObjectNum >= MAX_SECONDARY_BUFFER_NUM) {
//            return null;
//        }
        usingRenderBuffersObjectNum++;
        
        if (secondaryRenderBuffers.isEmpty()) {
            return new RenderBuffers(0);
        }
        else {
            return secondaryRenderBuffers.pop();
        }
    }
    
    private static void returnRenderBuffersObject(RenderBuffers renderBuffers) {
        usingRenderBuffersObjectNum--;
        secondaryRenderBuffers.push(renderBuffers);
    }
    
    /**
     * Immersive Aeronautics: what the player looks at, as a miss in the view of the portal being rendered: the
     * outer view's hit point (or camera) and look direction taken through the portal.
     */
    private static HitResult missInView(@Nullable HitResult outer, Camera outerCamera) {
        Portal portal = PortalRendering.getRenderingPortal();
        Vec3 at = portal.transformPoint(outer != null ? outer.getLocation() : outerCamera.getPosition());
        Vec3 look = portal.transformLocalVecNonScale(new Vec3(outerCamera.getLookVector()));
        return BlockHitResult.miss(at, Direction.getNearest(look.x, look.y, look.z), BlockPos.containing(at));
    }
    
    public static void renderWorldNew(
        WorldRenderInfo worldRenderInfo,
        Consumer<Runnable> invokeWrapper
    ) {
        WorldRenderInfo.pushRenderInfo(worldRenderInfo);
        
        switchAndRenderTheWorld(
            worldRenderInfo.world,
            worldRenderInfo.cameraPos,
            worldRenderInfo.cameraPos,
            invokeWrapper,
            worldRenderInfo.renderDistance,
            worldRenderInfo.doRenderHand
        );
        
        WorldRenderInfo.popRenderInfo();
    }
    
    private static void switchAndRenderTheWorld(
        ClientLevel newWorld,
        Vec3 thisTickCameraPos,
        Vec3 lastTickCameraPos,
        Consumer<Runnable> invokeWrapper,
        int renderDistance,
        boolean doRenderHand
    ) {
        if (!enablePortalCaveCulling) {
            client.smartCull = false;
        }
        
        if (!PortalRendering.shouldEnableSodiumCaveCulling()) {
            client.smartCull = false;
        }
        
        ResourceKey<Level> newDimension = newWorld.dimension();
        
        LevelRenderer worldRenderer = ClientWorldLoader.getWorldRenderer(newDimension);
        
        CHelper.checkGlError();
        
        IEGameRenderer ieGameRenderer = (IEGameRenderer) client.gameRenderer;
        DimensionRenderHelper helper =
            ClientWorldLoader.getDimensionRenderHelper(newDimension);
        Camera newCamera = new Camera();
        
        // store old state
        ClientLevel oldWorld = client.level;
        LevelRenderer oldWorldRenderer = client.levelRenderer;
        LightTexture oldLightmap = client.gameRenderer.lightTexture();
        boolean oldNoClip = client.player.noPhysics;
        boolean oldDoRenderHand = ieGameRenderer.ip_getDoRenderHand();
        ObjectArrayList<SectionRenderDispatcher.RenderSection> oldChunkInfoList =
            ((IEWorldRenderer) oldWorldRenderer).portal_getChunkInfoList();
        HitResult oldCrosshairTarget = client.hitResult;
        // Immersive Aeronautics: camera mods that pick from the camera in every LevelRenderer.renderLevel set this
        // to an entity of the viewed world
        Entity oldCrosshairPickEntity = client.crosshairPickEntity;
        Camera oldCamera = client.gameRenderer.getMainCamera();
        PostChain oldTransparencyShader = ((IEWorldRenderer) worldRenderer).portal_getTransparencyShader();
        RenderBuffers oldRenderBuffers = ((IEWorldRenderer) worldRenderer).ip_getRenderBuffers();
        RenderBuffers oldClientRenderBuffers = client.renderBuffers();
        SectionBufferBuilderPack oldSectionRenderDispatcherFixedBuffers =
            ((IESectionRenderDispatcher) worldRenderer.getSectionRenderDispatcher())
                .ip_getFixedBuffers();
        Frustum oldFrustum = ((IEWorldRenderer) worldRenderer).portal_getFrustum();
        
        // the projection matrix contains view bobbing.
        // the view bobbing is related with scale
        Matrix4f oldProjectionMatrix = RenderSystem.getProjectionMatrix();
        Matrix4fStack oldModelViewStack = IERenderSystem.ip_getModelViewStack();
        
        ObjectArrayList<SectionRenderDispatcher.RenderSection> newChunkInfoList =
            VisibleSectionDiscovery.takeList();
        ((IEWorldRenderer) oldWorldRenderer).portal_setChunkInfoList(newChunkInfoList);
        
        Object irisPipeline = IrisInterface.invoker.getPipeline(worldRenderer);
        
        // switch (note: it will no longer switch the world that client player is in )
        ((IEMinecraftClient) client).ip_setWorldRenderer(worldRenderer);
        client.level = newWorld;
        ieGameRenderer.ip_setLightmapTextureManager(helper.lightmapTexture);
        
        client.getBlockEntityRenderDispatcher().level = newWorld;
        client.player.noPhysics = true;
        client.gameRenderer.setRenderHand(doRenderHand);
        
        FogRendererContext.swappingManager.pushSwapping(newDimension);
        ((IEParticleManager) client.particleEngine).ip_setWorld(newWorld);
        // Immersive Aeronautics: a block on the far half of a straddling ship is drawn where the far half is
        // (IPStraddlePick.renderOutline), not in a view of the ship's own world
        if (BlockManipulationClient.remotePointedDim == newDimension && !IPShipBlockInteraction.isFarHalfTarget()) {
            client.hitResult = BlockManipulationClient.remoteHitResult;
        }
        if (!PortalRendering.shouldRenderHitResult()) {
            // Immersive Aeronautics: a miss rather than null: vanilla never leaves hitResult null after its first
            // pick, and mods read it in render-stage events without a null check
            client.hitResult = missInView(oldCrosshairTarget, oldCamera);
        }
        ieGameRenderer.ip_setCamera(newCamera);
        
        RenderBuffers newRenderBuffers = null;
        if (IPGlobal.useSecondaryEntityVertexConsumer) {
            newRenderBuffers = acquireRenderBuffersObject();
            if (newRenderBuffers != null) {
                ((IEWorldRenderer) worldRenderer).ip_setRenderBuffers(newRenderBuffers);
                ((IEMinecraftClient) client).ip_setRenderBuffers(newRenderBuffers);
                
                /*
                  the vanilla buffer pack may be used by {@link net.minecraft.client.renderer.MultiBufferSource.BufferSource}
                  The BufferSource does not always immediately finish building.
                  Reusing that may cause "Already Building" error in Buffer Builder when doing main-thread chunk rebuilding.
                  This does not occur in vanilla because vanilla does main-thread chunk rebuilding before entity rendering. With portal rendering it could do chunk rebuilding after some entity rendering.
                 */
                ((IESectionRenderDispatcher) worldRenderer.getSectionRenderDispatcher())
                    .ip_setFixedBuffers(newRenderBuffers.fixedBufferPack());
            }
            else{
                // draw the content in the buffers,
                // to avoid messing with content in the portals
                // TODO it may draw with wrong stencil func here
                client.renderBuffers().bufferSource().endBatch();
            }
        }
        
        Object newSodiumContext = SodiumInterface.invoker.createNewContext(renderDistance);
        SodiumInterface.invoker.switchContextWithCurrentWorldRenderer(newSodiumContext);
        
        ((IEWorldRenderer) worldRenderer).portal_setTransparencyShader(null);
        
        IERenderSystem.ip_setModelViewStack(new Matrix4fStack(16));
        RenderSystem.applyModelViewMatrix();

        IrisInterface.invoker.setPipeline(worldRenderer, null);
        
        //update lightmap
        if (!RenderStates.isDimensionRendered(newDimension)) {
            helper.lightmapTexture.updateLightTexture(0);
        }
        
        // Immersive Aeronautics: the portal pass must not leave its view matrix in Databank's post effects
        Object databankViewMatrix = qouteall.imm_ptl.core.compat.IPDatabankCompat.beforePortalPass();
        // Immersive Aeronautics: the pass gets the viewed world's current sky colour, not BadOptimizations' cached one
        Object boSkyColor = qouteall.imm_ptl.core.compat.IPBadOptimizationsCompat.beforePortalPass(newWorld);
        
        // Immersive Aeronautics: a frustum captured with F3+U culls this pass from the captured camera (IPFrustumCapture)
        IPFrustumCapture.beginPass(worldRenderer);
        // Immersive Aeronautics: the view gets the main view's Aileron camera roll
        qouteall.imm_ptl.core.compat.IPAileronCompat.beforeView(newCamera, oldCamera);
        // Immersive Aeronautics: Hypertubes' camera eases by the frame's time, not by its longest step for each view
        qouteall.imm_ptl.core.compat.IPHypertubeCompat.carryCameraTime(oldCamera, newCamera);
        //invoke rendering
        invokeWrapper.accept(() -> {
            client.getProfiler().push("render_portal_content");
            client.gameRenderer.renderLevel(
                client.getTimer()
            );
            client.getProfiler().pop();
        });
        
        qouteall.imm_ptl.core.compat.IPHypertubeCompat.carryCameraTime(newCamera, oldCamera);
        IPFrustumCapture.endPass(worldRenderer);
        qouteall.imm_ptl.core.compat.IPBadOptimizationsCompat.afterPortalPass(newWorld, boSkyColor);
        qouteall.imm_ptl.core.compat.IPDatabankCompat.afterPortalPass(databankViewMatrix);
        
        SodiumInterface.invoker.switchContextWithCurrentWorldRenderer(newSodiumContext);
        
        //recover
        
        ((IEMinecraftClient) client).ip_setWorldRenderer(oldWorldRenderer);
        client.level = oldWorld;
        ieGameRenderer.ip_setLightmapTextureManager(oldLightmap);
        client.getBlockEntityRenderDispatcher().level = oldWorld;
        client.player.noPhysics = oldNoClip;
        client.gameRenderer.setRenderHand(oldDoRenderHand);
        
        ((IEParticleManager) client.particleEngine).ip_setWorld(oldWorld);
        client.hitResult = oldCrosshairTarget;
        client.crosshairPickEntity = oldCrosshairPickEntity;
        ieGameRenderer.ip_setCamera(oldCamera);
        
        ((IEWorldRenderer) worldRenderer).portal_setTransparencyShader(oldTransparencyShader);
        
        FogRendererContext.swappingManager.popSwapping();
        
        ((IEWorldRenderer) oldWorldRenderer).portal_setChunkInfoList(oldChunkInfoList);
        VisibleSectionDiscovery.returnList(newChunkInfoList);
        
        ((IEWorldRenderer) worldRenderer).ip_setRenderBuffers(oldRenderBuffers);
        ((IEMinecraftClient) client).ip_setRenderBuffers(oldClientRenderBuffers);
        ((IESectionRenderDispatcher) worldRenderer.getSectionRenderDispatcher())
            .ip_setFixedBuffers(oldSectionRenderDispatcherFixedBuffers);
        if (newRenderBuffers != null) {
            returnRenderBuffersObject(newRenderBuffers);
        }
        
        ((IEWorldRenderer) worldRenderer).portal_setFrustum(oldFrustum);
        
        client.gameRenderer.resetProjectionMatrix(oldProjectionMatrix);
        IERenderSystem.ip_setModelViewStack(oldModelViewStack);
        RenderSystem.applyModelViewMatrix();

        IrisInterface.invoker.setPipeline(worldRenderer, irisPipeline);
        
        client.getEntityRenderDispatcher()
            .prepare(
                client.level,
                oldCamera,
                client.crosshairPickEntity
            );
        
        CHelper.checkGlError();
        
        client.smartCull = true;
    }
    
    /**
     * {@link LevelRenderer#renderLevel}
     */
    @IPVanillaCopy
    public static void resetFogState() {
        Camera camera = client.gameRenderer.getMainCamera();
        float g = client.gameRenderer.getRenderDistance();
        
        Vec3 cameraPos = camera.getPosition();
        double x = cameraPos.x();
        double y = cameraPos.y();
        double z = cameraPos.z();
        
        boolean isFoggy = client.level.effects().isFoggyAt(Mth.floor(x), Mth.floor(y)) ||
            client.gui.getBossOverlay().shouldCreateWorldFog();
        
        FogRenderer.setupFog(
            camera, FogRenderer.FogMode.FOG_TERRAIN, Math.max(g, 32.0F), isFoggy, RenderStates.getPartialTick()
        );
        FogRenderer.levelFogColor();
    }
    
    public static void updateFogColor() {
        FogRenderer.setupColor(
            client.gameRenderer.getMainCamera(),
            RenderStates.getPartialTick(),
            client.level,
            client.options.getEffectiveRenderDistance(),
            client.gameRenderer.getDarkenWorldAmount(RenderStates.getPartialTick())
        );
    }
    
    /**
     * {@link LevelRenderer#renderLevel}
     */
    @IPVanillaCopy
    public static void resetDiffuseLighting() {
        ClientLevel world = client.level;
        assert world != null;
        if (world.effects().constantAmbientLight()) {
            Lighting.setupNetherLevel();
        }
        else {
            Lighting.setupLevel();
        }
    }
    
    
}
