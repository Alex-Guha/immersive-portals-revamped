/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0), with changes from
 * Immersive Aeronautics 1.1.4 by ItsSoBread (Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code and ItsSoBread's changes stay under the
 * Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.platform_specific;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import qouteall.imm_ptl.core.CHelper;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.IPMcHelper;
import qouteall.imm_ptl.core.IPModMainClient;
import qouteall.imm_ptl.core.compat.IPModInfoChecking;
import qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface;
import qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumInterface;
import qouteall.imm_ptl.core.portal.BreakableMirror;
import qouteall.imm_ptl.core.portal.EndPortalEntity;
import qouteall.imm_ptl.core.portal.LoadingIndicatorEntity;
import qouteall.imm_ptl.core.portal.Mirror;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalTrackedPortal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;
import qouteall.imm_ptl.core.portal.global_portals.WorldWrappingPortal;
import qouteall.imm_ptl.core.portal.nether_portal.GeneralBreakablePortal;
import qouteall.imm_ptl.core.portal.nether_portal.NetherPortalEntity;
import qouteall.imm_ptl.core.render.LoadingIndicatorRenderer;
import qouteall.imm_ptl.core.render.PortalEntityRenderer;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.my_util.MyTaskList;

import java.util.Arrays;

public class IPModEntryClient {
    


    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void initPortalRenderers(EntityRenderersEvent.RegisterRenderers event) {
        
        Arrays.stream(new EntityType<?>[]{
            Portal.ENTITY_TYPE,
            NetherPortalEntity.ENTITY_TYPE,
            EndPortalEntity.ENTITY_TYPE,
            Mirror.ENTITY_TYPE,
            BreakableMirror.ENTITY_TYPE,
            GlobalTrackedPortal.ENTITY_TYPE,
            WorldWrappingPortal.ENTITY_TYPE,
            VerticalConnectingPortal.ENTITY_TYPE,
            GeneralBreakablePortal.ENTITY_TYPE
        }).forEach(
            entityType -> event.registerEntityRenderer(
                entityType,
                (EntityRendererProvider) PortalEntityRenderer::new
            )
        );
        
        event.registerEntityRenderer(
            LoadingIndicatorEntity.entityType,
            LoadingIndicatorRenderer::new
        );
        
    }

    public void onInitializeClient(IEventBus modEventBus) {
        IPModMainClient.init();

        modEventBus.addListener(EntityRenderersEvent.RegisterRenderers.class, IPModEntryClient::initPortalRenderers);

        // Gold portal-track texture recoloured from Create's when the block atlas is stitched; registered even without
        // Create because our atlas file names this source type
        modEventBus.addListener(
            net.neoforged.neoforge.client.event.RegisterSpriteSourceTypesEvent.class,
            qouteall.imm_ptl.core.compat.create_integration.IPCreateGoldPortalTrackSource::onRegisterSpriteSourceTypes
        );

        // Immersive Aeronautics: Create's portal-track rails end in the portal plane; drop those faces (z-fighting).
        // The rails' purple glow follows the portal's frame (gold for glowstone, plain for non-obsidian frames)
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class,
            event -> qouteall.imm_ptl.core.compat.IPStallRecorder.beat());
        // Immersive Aeronautics: fluid falling into a dimension stack's floor goes on below the plane, fading out
        qouteall.imm_ptl.peripheral.dim_stack.IPStackFallColumns.init();
        // Immersive Aeronautics: the one walk over the portal blocks for what parts draw at portals, and its pieces drawn
        // into the chunk mesh; free of Create, so other kinds can register (returns at once while none has)
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            IPGlobal.PostClientTickEvent.class,
            qouteall.imm_ptl.core.compat.portal_pieces.IPPortalPieceWalk::onClientTick
        );
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            IPGlobal.PreGameRenderEvent.class,
            qouteall.imm_ptl.core.compat.portal_pieces.IPPortalPieceWalk::onPreGameRender
        );
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            net.neoforged.neoforge.client.event.AddSectionGeometryEvent.class,
            qouteall.imm_ptl.core.compat.portal_pieces.IPPortalSectionPieces::onAddSectionGeometry
        );
        // tier 0 of the bridge API: a part's own arm continued through the portal block it connects through
        qouteall.imm_ptl.core.compat.portal_pieces.IPPortalPieceWalk.register(
            qouteall.imm_ptl.core.compat.portal_pieces.IPPortalBridges.SCANNER);
        if (ModList.get().isLoaded("create")) {
            modEventBus.addListener(
                net.neoforged.bus.api.EventPriority.LOWEST,
                net.neoforged.neoforge.client.event.ModelEvent.ModifyBakingResult.class,
                qouteall.imm_ptl.core.compat.create_integration.IPCreatePortalTrackModel::onModifyBakingResult
            );
            // Immersive Aeronautics: Create's parts as kinds of the walk over the portal blocks
            qouteall.imm_ptl.core.compat.create_integration.IPCreatePortalPieces.initClient();
            // Immersive Aeronautics: the turning half shafts inside portal blocks, between a shaft and the portal plane
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.neoforge.client.event.RenderLevelStageEvent.class,
                qouteall.imm_ptl.core.compat.create_integration.IPCreatePortalShaftHalves::onRenderStage
            );
            // the belt of an elevator whose shaft runs through portals, in each level past the first portal
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.neoforge.client.event.RenderLevelStageEvent.class,
                qouteall.imm_ptl.core.compat.create_integration.IPElevatorPortalsClient::onRenderStage
            );
            // Immersive Aeronautics: with Flywheel off, the part of a carriage past a portal
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.neoforge.client.event.RenderLevelStageEvent.class,
                qouteall.imm_ptl.core.compat.create_integration.IPCreateCarriageVanillaDraw::onRenderStage
            );
            // Immersive Aeronautics: belt items at a portal, cut at the plane and drawn on both sides
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.neoforge.client.event.RenderLevelStageEvent.class,
                qouteall.imm_ptl.core.compat.create_integration.IPCreatePortalBeltsClient::onRenderStage
            );
            // Immersive Aeronautics: what belt ends at portals meet across them, and the end loops past the plane
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.neoforge.client.event.RenderLevelStageEvent.class,
                qouteall.imm_ptl.core.compat.create_integration.IPCreatePortalBeltLook::onRenderStage
            );
        }

        boolean isSodiumPresent =
            ModList.get().isLoaded("embeddium") || ModList.get().isLoaded("sodium");
        if (isSodiumPresent) {
            Helper.log("Sodium is present");
            
            SodiumInterface.invoker = new SodiumInterface.OnSodiumPresent();
            
            // Sodium compat is pretty ok now. No warning needed.
//            IPGlobal.clientTaskList.addTask(MyTaskList.oneShotTask(() -> {
//                if (IPGlobal.enableWarning) {
//                    CHelper.printChat(
//                        Component.translatable("imm_ptl.sodium_warning")
//                            .append(IPMcHelper.getDisableWarningText())
//                    );
//                }
//            }));
        }
        else {
            Helper.log("Sodium is not present");
        }
        
        // Immersive Aeronautics: Vista's camera feeds and mirrors drawn as IP world renders, by Vista's API; at client
        // setup, after Vista's own wrappers (registered in its constructor), so that ours wraps them
        if (ModList.get().isLoaded("vista")) {
            modEventBus.addListener(
                net.neoforged.fml.event.lifecycle.FMLClientSetupEvent.class,
                event -> qouteall.imm_ptl.core.compat.IPVistaViewRenderer.register()
            );
        }

        if (ModList.get().isLoaded("iris")) {
            Helper.log("Iris is present");
            IrisInterface.invoker = new IrisInterface.OnIrisPresent();

            // Immersive Aeronautics: Iris is a first-class target here, no chat warning
        }
        else {
            Helper.log("Iris is not present");
        }
        
        IPModInfoChecking.initClient();
        
    }
    
}
