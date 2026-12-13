/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core;

import com.google.gson.Gson;
import net.neoforged.bus.api.Event;
import qouteall.imm_ptl.core.platform_specific.IPConfigHolder;
import qouteall.q_misc_util.MiscHelper;
import qouteall.q_misc_util.my_util.MyTaskList;

public class IPGlobal {
    
    public static IPConfigHolder configHolder;
    
    public static int maxNormalPortalRadius = 32;
    
    
    /**
     * It fires right after ticking client world, which is earlier than the Fabric event.
     */
    public static class PostClientTickEvent extends Event {}

    public static class PreGameRenderEvent extends Event {}
    
    // executed after ticking. will be cleared when client encounter loading screen
    public static final MyTaskList CLIENT_TASK_LIST = new MyTaskList();
    
    // won't be cleared
    public static final MyTaskList PRE_GAME_RENDER_TASK_LIST = new MyTaskList();
    public static final MyTaskList PRE_TOTAL_RENDER_TASK_LIST = new MyTaskList();

    public static final Gson gson = MiscHelper.gson;
    
    public static int maxPortalLayer = 3;
    
    public static int indirectLoadingRadiusCap = 8;
    
    public static RenderMode renderMode = RenderMode.normal;
    
    public static boolean doCheckGlError = true;
    
    public static boolean renderYourselfInPortal = true;
    
    public static boolean activeLoading = true;
    
    public static int netherPortalFindingRadius = 128;
    
    public static boolean teleportationDebugEnabled = false;
    
    public static boolean correctCrossPortalEntityRendering = true;
    
    public static boolean disableTeleportation = false;
    
    public static boolean looseMovementCheck = false;
    
    public static boolean pureMirror = false;
    
    public static int portalRenderLimit = 200;
    
    
    public static boolean useSecondaryEntityVertexConsumer = true;
    
    public static boolean cullSectionsBehind = true;
    
    public static boolean offsetOcclusionQuery = true;
    
    public static boolean cloudOptimization = true;
    
    public static boolean crossPortalCollision = true;
    
    public static boolean netherPortalOverlay = false;
    
    public static boolean debugDisableFog = false;
    
    public static int scaleLimit = 30;
    
    public static boolean easeCreativePermission = true;
    public static boolean easeCommandStickPermission = true;
    
    public static boolean enableDepthClampForPortalRendering = true;
    
    public static boolean enableServerCollision = true;
    
    public static boolean enableSharedBlockMeshBuffers = true;
    
    public static boolean saveMemoryInBufferPack = true;
    
    // Immersive Aeronautics: vanilla hoppers and droppers reach the block across a portal block (IPPortalCapabilities)
    public static boolean hoppersThroughPortals = true;
    // Immersive Aeronautics: the server's hoppersThroughPortals while this client is connected to one, null otherwise:
    // the server decides what connects, so the client draws and aims by the same answer
    public static volatile Boolean serverHoppersThroughPortals = null;

    // Immersive Aeronautics: hoppersThroughPortals as it holds on this side: a client follows its server's
    public static boolean hoppersThroughPortals(boolean clientSide) {
        Boolean server = serverHoppersThroughPortals;
        return clientSide && server != null ? server : hoppersThroughPortals;
    }

    public static boolean enableDatapackPortalGen = true;
    
    public static boolean enableCrossPortalView = true;
    
    public static boolean enableClippingMechanism = true;
    
    public static boolean enableWarning = true;
    
    public static boolean enableMirrorCreation = true;
    
    public static boolean lightVanillaNetherPortalWhenCrouching = true;
    
    public static boolean enableNetherPortalEffect = true;
    
    public static boolean tickOnlyIfChunkLoaded = true;
    
    public static boolean allowClientEntityPosInterpolation = true;
    
    public static boolean alwaysOverrideTerrainSetup = false;
    
    public static boolean viewBobbingReduce = true;
    
    public static boolean enableServerPerformanceAdjustment = true;
    
    public static boolean enableCrossPortalSound = true;
    
    public static boolean checkModInfoFromInternet = true;
    
    public static boolean enableUpdateNotification = true;
    
    public static boolean logClientPlayerCollidingPortalUpdate = false;
    
    public static boolean chunkPacketDebug = false;
    
    public static boolean entityUntrackDebug = false;
    public static boolean entityTrackDebug = false;
    public static boolean clientPortalLoadDebug = false;
    
    public static boolean debugRenderPortalShapeMesh = false;
    
    // make debug text not out-of-screen
    public static boolean moveDebugTextToTop = false;

    public static boolean boxPortalSpecialIteration = true;

    public static enum RenderMode {
        normal,
        compatibility,
        debug,
        none
    }
    
    // this should not be in core but the config is in core
    public static enum NetherPortalMode {
        normal,
        vanilla,
        adaptive,
        disabled
    }
    
    // Immersive Aeronautics: portals on Sable ships (docs/lessons/ship-mounted-portals.md, "Link strain")
    public static enum ShipPortalMode {
        off,
        limited,
        unlimited
    }
    
    // Immersive Aeronautics: what a portal view draws into a shader pack's shadow map (IPPortalViewShadows)
    public static enum PortalViewShadows {
        full,
        terrainOnly,
        off
    }
    
    public static enum EndPortalMode {
        normal,
        toObsidianPlatform,
        scaledView,
        scaledViewRotating,
        vanilla
    }
    
    public static NetherPortalMode netherPortalMode = NetherPortalMode.adaptive;
    
    public static EndPortalMode endPortalMode = EndPortalMode.normal;
}
