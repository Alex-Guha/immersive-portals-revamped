/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core;

import com.mojang.logging.LogUtils;
import de.nick1st.imm_ptl.networking.Payloads;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.block_manipulation.BlockManipulationServer;
import qouteall.imm_ptl.core.chunk_loading.EntitySync;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTickets;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTracking;
import qouteall.imm_ptl.core.chunk_loading.ServerPerformanceMonitor;
import qouteall.imm_ptl.core.chunk_loading.WorldInfoSender;
import qouteall.imm_ptl.core.collision.CollisionHelper;
import qouteall.imm_ptl.core.commands.AxisArgumentType;
import qouteall.imm_ptl.core.commands.PortalCommand;
import qouteall.imm_ptl.core.commands.SubCommandArgumentType;
import qouteall.imm_ptl.core.commands.TimingFunctionArgumentType;
import qouteall.imm_ptl.core.compat.IPPortingLibCompat;
import qouteall.imm_ptl.core.compat.IPRevampedIds;
import qouteall.imm_ptl.core.debug.DebugUtil;
import qouteall.imm_ptl.core.mc_utils.ServerTaskList;
import qouteall.imm_ptl.core.miscellaneous.GcMonitor;
import qouteall.imm_ptl.core.network.ImmPtlNetworkConfig;
import qouteall.imm_ptl.core.network.ImmPtlNetworking;
import qouteall.imm_ptl.core.network.PacketRedirection;
import qouteall.imm_ptl.core.platform_specific.IPConfigHolder;
import qouteall.imm_ptl.core.platform_specific.O_O;
import qouteall.imm_ptl.core.portal.BreakableMirror;
import qouteall.imm_ptl.core.portal.EndPortalEntity;
import qouteall.imm_ptl.core.portal.LoadingIndicatorEntity;
import qouteall.imm_ptl.core.portal.Mirror;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalExtension;
import qouteall.imm_ptl.core.portal.PortalPlaceholderBlock;
import qouteall.imm_ptl.core.portal.animation.NormalAnimation;
import qouteall.imm_ptl.core.portal.animation.RotationAnimation;
import qouteall.imm_ptl.core.portal.custom_portal_gen.CustomPortalGenManager;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.imm_ptl.core.portal.global_portals.GlobalTrackedPortal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;
import qouteall.imm_ptl.core.portal.global_portals.WorldWrappingPortal;
import qouteall.imm_ptl.core.portal.nether_portal.GeneralBreakablePortal;
import qouteall.imm_ptl.core.portal.nether_portal.NetherPortalEntity;
import qouteall.imm_ptl.core.portal.shape.BoxPortalShape;
import qouteall.imm_ptl.core.portal.shape.RectangularPortalShape;
import qouteall.imm_ptl.core.portal.shape.SpecialFlatPortalShape;
import qouteall.imm_ptl.core.teleportation.ServerTeleportationManager;
import qouteall.imm_ptl.peripheral.platform_specific.IPFeatureControl;
import qouteall.q_misc_util.Helper;

import java.io.File;
import java.nio.file.Path;
import java.util.function.BiConsumer;

public class IPModMain {
    
    private static final Logger LOGGER = LogUtils.getLogger();
    
    public static void init(IEventBus eventBus) {
        loadConfig();
        
        Helper.LOGGER.info("Immersive Portals Mod Initializing");
        // Immersive Aeronautics: which build this is, the version and the git tree of the source it was built from
        // (build.gradle): a test jar's name says which main it is built on, the tree names the exact code
        LOGGER.info("[IPR] immersive_portals_revamped {}, source tree {}", O_O.getImmPtlVersionStr(),
            net.neoforged.fml.ModList.get().getModContainerById(IPRevampedIds.MOD_ID)
                .map(mod -> String.valueOf(mod.getModInfo().getModProperties().get("source_tree")))
                .orElse("unknown"));

        eventBus.addListener(RegisterPayloadHandlersEvent.class, Payloads::register);
        // Immersive Portals Revamped: the portals of each level, for the search of a move's portals
        qouteall.imm_ptl.core.collision.IPPortalIndex.init();
        ImmPtlNetworkConfig.init(eventBus);

        NeoForge.EVENT_BUS.addListener(IPGlobal.PostClientTickEvent.class, postClientTickEvent -> IPGlobal.CLIENT_TASK_LIST.processTasks());

        NeoForge.EVENT_BUS.addListener(IPGlobal.PreGameRenderEvent.class, preGameRenderEvent -> IPGlobal.PRE_GAME_RENDER_TASK_LIST.processTasks());
        
        RectangularPortalShape.init();
        SpecialFlatPortalShape.init();
        BoxPortalShape.init();
        
        ImmPtlChunkTracking.init();
        
        WorldInfoSender.init();
        
        GlobalPortalStorage.init();
        // Immersive Aeronautics: other mods' void-fall teleports (the Aether's) left alone while crossing a dimension stack
        qouteall.imm_ptl.core.portal.global_portals.VerticalConnectorTravelGuard.init();
        
        EntitySync.init();
        
        ServerTeleportationManager.init();
        // Immersive Aeronautics: portals ticked on other mods' worker threads (Async) tick on their level's thread
        qouteall.imm_ptl.core.compat.IPParallelEntityTicks.init();
        
        CollisionHelper.init();
        
        PortalExtension.init();
        
        GcMonitor.initCommon();
        
        ServerPerformanceMonitor.init();
        
        ImmPtlChunkTickets.init();
        
        IPPortingLibCompat.init();
        
        BlockManipulationServer.init();
        
        // Immersive Aeronautics: per-portal ship settings in the portal's NBT, kept with or without Sable
        qouteall.imm_ptl.core.compat.IPPortalShipSettings.init();

        // Immersive Aeronautics: portal blocks no portal holds any more are taken away
        qouteall.imm_ptl.core.compat.IPLonePortalBlocks.init();
        // Immersive Aeronautics: what is closed for each player (the portal access query), known ahead and sent to clients
        qouteall.imm_ptl.core.compat.access.IPPortalAccessRules.init();
        qouteall.imm_ptl.core.compat.portal_pieces.IPPortalPiecesSync.init();
        // Immersive Aeronautics: the shared lookup for parts connecting across a portal, with its change notices
        qouteall.imm_ptl.core.compat.portal_pieces.IPPortalAcross.init();
        qouteall.imm_ptl.core.compat.portal_pieces.IPWallPortalCapabilities.init();
        // tier 0 of the bridge API: portal blocks lend the far block's capabilities (pipes, cables, hoppers through portals)
        qouteall.imm_ptl.core.compat.portal_pieces.IPPortalCapabilities.init(eventBus);

        // Immersive Aeronautics: portals mounted on Sable ships (their animation driver is read on both sides)
        if (net.neoforged.fml.ModList.get().isLoaded("sable")) {
            qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortalAnchors.init();
            qouteall.imm_ptl.core.compat.sable_integration.IPShipPortalTraversal.init();
            // Drive By Wire's wires on ships, carried through crossings by the public crossing hooks
            qouteall.imm_ptl.core.compat.sable_integration.IPShipWireCompat.register();
            // ships kept out of a closed stack floor float at its plane instead of falling out of the world
            dev.ryanhcode.sable.platform.SableEventPlatform.INSTANCE.onPhysicsTick(
                qouteall.imm_ptl.core.compat.sable_integration.IPClosedFloorSea::prePhysicsTick);
            NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class,
                event -> qouteall.imm_ptl.core.compat.sable_integration.IPShipLoadGuard.audit());
        }

        // Immersive Aeronautics: names hooks into other mods that stopped matching, with or without Sable
        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class,
            event -> qouteall.imm_ptl.core.compat.IPMixinReport.report());

        // Immersive Aeronautics: Create shafts through portals
        qouteall.imm_ptl.core.compat.IPStallRecorder.init();
        if (net.neoforged.fml.ModList.get().isLoaded("create")) {
            // Create's parts as kinds facing portals: who owns the space between the two sides
            qouteall.imm_ptl.core.compat.create_integration.IPCreatePortalPieces.init();
            qouteall.imm_ptl.core.compat.create_integration.IPCreatePortalShafts.init();
            // Create's redstone links through portals
            qouteall.imm_ptl.core.compat.create_integration.IPCreateLinkPortals.init();
            // Create's chain conveyors through portals: links broken when their portal goes
            qouteall.imm_ptl.core.compat.create_integration.IPCreateChainPortals.init();
            // elevator shafts through portals: their places held for the players near any of them
            qouteall.imm_ptl.core.compat.create_integration.IPElevatorShaftLoading.init();
            // trains through portals within one dimension: their portal edges, synced to clients
            qouteall.imm_ptl.core.compat.create_integration.IPCreatePortalEdges.init();
            // portal blocks in framed plain portals (Create Teleporters'), so tracks, shafts and pipes bridge them
            qouteall.imm_ptl.core.compat.IPFramedPortalBlocks.init();
            // pipes through portals under Pipes 'n Physics' engine (portal blocks as relay endpoints)
            if (net.neoforged.fml.ModList.get().isLoaded("pipesnphysics")) {
                qouteall.imm_ptl.core.compat.create_integration.IPPnpPortalRelay.init(eventBus);
            }
        }

        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, event -> {
            PortalCommand.register(event.getDispatcher(), event.getBuildContext());
            // Immersive Aeronautics: test hook for NeoForge's travel event at our crossings
            qouteall.imm_ptl.core.compat.access.IPPortalAccessCommand.register(event.getDispatcher());
            qouteall.imm_ptl.core.compat.portal_pieces.IPPortalAcrossCommand.register(event.getDispatcher());
            qouteall.imm_ptl.core.compat.IPGlobalPortalsCommand.register(event.getDispatcher());
            if (net.neoforged.fml.ModList.get().isLoaded("create")) {
                qouteall.imm_ptl.core.compat.create_integration.IPCreateChainPortals.registerCommand(event.getDispatcher());
            }
            // Immersive Aeronautics: ship straddling switch (Sable classes only load with Sable present)
            if (net.neoforged.fml.ModList.get().isLoaded("sable")) {
                qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleCommand.register(event.getDispatcher());
                qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortalCommand.register(event.getDispatcher());
            }
        });

        // @Nick1st moved to IPModEntry (those are registry functions)
//        SubCommandArgumentType.init();
//        TimingFunctionArgumentType.init();
//        AxisArgumentType.init();

        DebugUtil.init();
        
        ServerTaskList.init();

        CustomPortalGenManager.init(eventBus);

        // intrinsic animation driver types
        RotationAnimation.init();
        NormalAnimation.init();
//        OscillationAnimation.init();

        if (!IPFeatureControl.enableVanillaBehaviorChangingByDefault()) {
            LOGGER.info("""
                iPortal is provided by jar-in-jar.
                The default value of 'nether portal mode', 'end portal mode' and 'enable mirror creation' in config will be respectively vanilla, vanilla and false.
                (The default value is only used when config file is not present of missing fields. This does not change existing config.)
                """);
        }
    }
    
    private static void loadConfig() {
        // upgrade old config
        Path gameDir = O_O.getGameDir();
        File oldConfigFile = gameDir.resolve("config").resolve("immersive_portals_fabric.json").toFile();
        if (oldConfigFile.exists()) {
            File dest = gameDir.resolve("config").resolve("immersive_portals.json").toFile();
            boolean succeeded = oldConfigFile.renameTo(dest);
            if (succeeded) {
                Helper.log("Upgraded old config file");
            }
            else {
                Helper.err("Failed to upgrade old config file");
            }
        }
        
        Helper.log("Loading Immersive Portals config");
        // Immersive Aeronautics: our own loader (was Cloth Config's AutoConfig); it applies the config as it loads
        IPGlobal.configHolder = IPConfigHolder.load();
    }

    public static void registerBlocksForge(RegisterEvent.RegisterHelper<Block> registerHelper) {
        registerBlocks(registerHelper::register);
    }

    public static void registerBlocks(BiConsumer<ResourceLocation, PortalPlaceholderBlock> regFunc) {
        regFunc.accept(
            McHelper.newResourceLocation("immersive_portals", "nether_portal_block"),
            PortalPlaceholderBlock.instance
        );
    }

    public static void registerEntityTypesForge(RegisterEvent.RegisterHelper<EntityType<?>> registerHelper) {
        registerEntityTypes(registerHelper::register);
    }

    public static void registerEntityTypes(BiConsumer<ResourceLocation, EntityType<?>> regFunc) {

        regFunc.accept(
            McHelper.newResourceLocation("immersive_portals", "portal"),
            Portal.ENTITY_TYPE
        );
        
        regFunc.accept(
            McHelper.newResourceLocation("immersive_portals", "nether_portal_new"),
            NetherPortalEntity.ENTITY_TYPE
        );
        
        regFunc.accept(
            McHelper.newResourceLocation("immersive_portals", "end_portal"),
            EndPortalEntity.ENTITY_TYPE
        );
        
        regFunc.accept(
            McHelper.newResourceLocation("immersive_portals", "mirror"),
            Mirror.ENTITY_TYPE
        );
        
        regFunc.accept(
            McHelper.newResourceLocation("immersive_portals", "breakable_mirror"),
            BreakableMirror.ENTITY_TYPE
        );
        
        regFunc.accept(
            McHelper.newResourceLocation("immersive_portals", "global_tracked_portal"),
            GlobalTrackedPortal.ENTITY_TYPE
        );
        
        regFunc.accept(
            McHelper.newResourceLocation("immersive_portals", "border_portal"),
            WorldWrappingPortal.ENTITY_TYPE
        );
        
        regFunc.accept(
            McHelper.newResourceLocation("immersive_portals", "end_floor_portal"),
            VerticalConnectingPortal.ENTITY_TYPE
        );
        
        regFunc.accept(
            McHelper.newResourceLocation("immersive_portals", "general_breakable_portal"),
            GeneralBreakablePortal.ENTITY_TYPE
        );
        
        regFunc.accept(
            McHelper.newResourceLocation("immersive_portals", "loading_indicator"),
            LoadingIndicatorEntity.entityType
        );
    }
}
