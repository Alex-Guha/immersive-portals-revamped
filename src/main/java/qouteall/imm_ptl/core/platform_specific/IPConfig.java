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

import com.google.gson.JsonObject;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.portal.nether_portal.BlockPortalShape;
import qouteall.imm_ptl.peripheral.platform_specific.IPFeatureControl;
import qouteall.q_misc_util.Helper;

import java.util.HashSet;

// Immersive Aeronautics: a plain class saved by IPConfigHolder (was Cloth Config's AutoConfig); the options the
// config screen shows, their bounds and tooltips are listed in IPConfigScreen
public class IPConfig {
    // json does not allow comments...
    public String check_the_wiki_for_more_information = "https://qouteall.fun/immptl/wiki/Config-Options";
    
    // client visible configs
    
    // Immersive Aeronautics: while not custom, sets maxPortalLayer, portalDrawDistance, portalViewDistance,
    // portalFrameRateTarget, simpleNestedPortalViews and portalViewShadows (IPPortalPerformancePreset)
    public IPPortalPerformancePreset portalPerformancePreset = IPPortalPerformancePreset.custom;
    // Immersive Aeronautics: 3 instead of 5 in new configs; existing ones keep theirs
    public int maxPortalLayer = 3;
    public boolean enableCrossPortalSound = true;
    public boolean pureMirror = false;
    public boolean renderYourselfInPortal = true;
    public boolean correctCrossPortalEntityRendering = true;
    // Immersive Aeronautics: replaced by portalDrawDistance and portalViewDistance (read once, then left out of the
    // file). lagAttackProof is now the last step of portalFrameRateTarget, and enableClientPerformanceAdjustment is
    // gone: the frame rate no longer limits what the server loads through portals, only free memory does
    @Nullable
    public Boolean reducedPortalRendering = null;
    // Immersive Aeronautics: how far away portals are drawn, in chunks (0: the render distance, 100 blocks with a
    // shader pack; past the render distance only a dimension stack's floor or ceiling, with Distant Horizons); a portal
    // fades out over the last quarter (IPPortalDrawDistance)
    public int portalDrawDistance = 0;
    // Immersive Aeronautics: replaced by portalDrawDistance (read once, then left out of the file)
    public Integer dimensionStackViewDistance = null;
    // Immersive Aeronautics: how far past a portal its view shows the other side, in chunks, ending in fog
    // (0: the render distance; IPPortalViewDistance)
    public int portalViewDistance = 0;
    // Immersive Aeronautics: below this frame rate with portals in view, the least visible views are dropped, nested
    // ones first (0: off; IPViewGuard)
    public int portalFrameRateTarget = 60;
    // Immersive Aeronautics: with a shader pack, portals seen through portals are drawn with a small vanilla-like pack
    // of ours instead of the player's (IPIrisViewPack)
    public boolean simpleNestedPortalViews = true;
    // Immersive Aeronautics: with a shader pack, what portal views cast shadows with: everything, terrain only (no
    // entities or block entities), or nothing (IPPortalViewShadows)
    public IPGlobal.PortalViewShadows portalViewShadows = IPGlobal.PortalViewShadows.full;
    public boolean netherPortalOverlay = false;
    public boolean enableNetherPortalEffect = true;
    public boolean clientTolerantVersionMismatchWithServer = false;
    // Immersive Aeronautics: the option is gone (only read to drop it from old config files); portals always use the
    // normal renderers
    public Boolean compatibilityRenderMode = null;
    
    // client invisible configs
    
    public boolean checkModInfoFromInternet = false;
    public boolean enableUpdateNotification = false;
    public boolean sharedBlockMeshBufferOptimization = true;
    public boolean enableClippingMechanism = true;
    public boolean visibilityPrediction = true;
    public boolean useDepthClampForPortalRendering = true;
    public boolean enableCrossPortalView = true;
    public int portalRenderLimit = 200;
    public boolean doCheckGlError = false;
    public boolean shaderpackWarning = true;
    public int portalWandCursorAlignment = 2; // zero for no align
    public boolean saveMemoryInBufferPack = false;
    public boolean initialScreenShown = true;
    
    // common visible configs
    
    public IPGlobal.NetherPortalMode netherPortalMode =
        IPFeatureControl.enableVanillaBehaviorChangingByDefault() ?
            IPGlobal.NetherPortalMode.adaptive : IPGlobal.NetherPortalMode.vanilla;
    
    public IPGlobal.EndPortalMode endPortalMode =
        IPFeatureControl.enableVanillaBehaviorChangingByDefault() ?
            IPGlobal.EndPortalMode.normal : IPGlobal.EndPortalMode.vanilla;
    
    public boolean enableMirrorCreation =
        IPFeatureControl.enableVanillaBehaviorChangingByDefault();
    
    public boolean enableWarning = true;
    public boolean lightVanillaNetherPortalWhenCrouching = true;
    public boolean enableServerPerformanceAdjustment = true;
    public boolean enableDatapackPortalGen = true;
    public int indirectLoadingRadiusCap = 8;
    public int regularPortalLengthLimit = 64;
    public int scaleLimit = 30;
    public boolean easeCreativePermission = true;
    public boolean easeCommandStickPermission = false;
    public boolean portalsChangeGravityByDefault = false;
    public boolean portalWandUsableOnSurvivalMode = false;
    // Immersive Aeronautics: portals on Sable ships (docs/lessons/ship-mounted-portals.md). The mode is
    // null until onConfigChanged settles it: a config with shipMountedPortals keeps what it did, a new one is limited
    public IPGlobal.ShipPortalMode shipPortalMode = null;
    public int shipPortalRangeChunks = 64;
    // Immersive Aeronautics: hoppers and droppers through portal blocks (docs/lessons/api/parts-and-links.md, tier 0)
    public boolean hoppersThroughPortals = true;
    // read from configs older than shipPortalMode, then dropped
    @Nullable
    public Boolean shipMountedPortals = null;

    // common invisible configs
    
    public int portalSearchingRange = 128;
    public boolean serverSideNormalChunkLoading = true;
    public boolean teleportationDebug = false;
    public boolean looseMovementCheck = false;
    public boolean chunkPacketDebug = false;
    public boolean enableImmPtlChunkLoading = true;
    public boolean serverTolerantVersionMismatchWithClient = false;
    public boolean serverRejectClientWithoutImmPtl = true;
    public boolean serverTeleportLogging = false;
    public boolean enableCrossPortalInteraction = true;
    public HashSet<String> disabledWarnings = new HashSet<>();
    
    @Nullable
    public JsonObject dimStackPreset = null;
    
    // in chunks. A fresh portal may link to a frame up to about 532 overworld blocks from its mapped position: a lower
    // limit could break a portal as it is lit (docs/lessons/ship-mounted-portals.md, "Link strain")
    public static final int SHIP_PORTAL_RANGE_MIN = 38;
    public static final int SHIP_PORTAL_RANGE_MAX = 625;
    
    public static IPConfig getConfig() {
        return IPGlobal.configHolder.getConfig();
    }
    
    public void saveConfigFile() {
        IPGlobal.configHolder.setConfig(this);
        IPGlobal.configHolder.save();
    }
    
    public void onConfigChanged() {
        indirectLoadingRadiusCap = Mth.clamp(indirectLoadingRadiusCap, 1, 32);
        regularPortalLengthLimit = Mth.clamp(regularPortalLengthLimit, 3, 64);
        scaleLimit = Mth.clamp(scaleLimit, 8, 128);
        // Immersive Aeronautics
        portalViewDistance = Mth.clamp(portalViewDistance, 0, 32);
        portalFrameRateTarget = Mth.clamp(portalFrameRateTarget, 0, 240);
        if (dimensionStackViewDistance != null) {
            if (portalDrawDistance == 0) {
                portalDrawDistance = dimensionStackViewDistance;
            }
            dimensionStackViewDistance = null;
        }
        if (Boolean.TRUE.equals(reducedPortalRendering)) {
            // it drew portals within 16 blocks, each view a third of the render distance
            if (portalDrawDistance == 0 || portalDrawDistance > 1) {
                portalDrawDistance = 1;
            }
            if (portalViewDistance == 0 || portalViewDistance > 4) {
                portalViewDistance = 4;
            }
        }
        reducedPortalRendering = null;
        if (portalViewShadows == null) {
            portalViewShadows = IPGlobal.PortalViewShadows.full;
        }
        if (portalPerformancePreset == null) {
            portalPerformancePreset = IPPortalPerformancePreset.custom;
        }
        portalPerformancePreset.applyTo(this);
        portalDrawDistance = Mth.clamp(portalDrawDistance, 0, 64);
        shipPortalRangeChunks = Mth.clamp(shipPortalRangeChunks, SHIP_PORTAL_RANGE_MIN, SHIP_PORTAL_RANGE_MAX);
        if (shipPortalMode == null) {
            shipPortalMode = shipMountedPortals == null ? IPGlobal.ShipPortalMode.limited
                : shipMountedPortals ? IPGlobal.ShipPortalMode.unlimited : IPGlobal.ShipPortalMode.off;
        }
        shipMountedPortals = null;
        if (netherPortalMode == null) {
            netherPortalMode = IPGlobal.NetherPortalMode.adaptive;
        }
        if (endPortalMode == null) {
            endPortalMode = IPGlobal.EndPortalMode.normal;
        }
        
        compatibilityRenderMode = null;
        IPGlobal.renderMode = IPGlobal.RenderMode.normal;
        IPGlobal.enableWarning = enableWarning;
        IPGlobal.enableMirrorCreation = enableMirrorCreation;
        IPGlobal.doCheckGlError = doCheckGlError;
        IPGlobal.maxPortalLayer = maxPortalLayer;
        IPGlobal.portalRenderLimit = portalRenderLimit;
        IPGlobal.netherPortalFindingRadius = portalSearchingRange;
        IPGlobal.renderYourselfInPortal = renderYourselfInPortal;
        IPGlobal.activeLoading = serverSideNormalChunkLoading;
        IPGlobal.teleportationDebugEnabled = teleportationDebug;
        IPGlobal.correctCrossPortalEntityRendering = correctCrossPortalEntityRendering;
        IPGlobal.looseMovementCheck = looseMovementCheck;
        IPGlobal.pureMirror = pureMirror;
        IPGlobal.indirectLoadingRadiusCap = indirectLoadingRadiusCap;
        IPGlobal.netherPortalMode = netherPortalMode;
        IPGlobal.endPortalMode = endPortalMode;
        IPGlobal.offsetOcclusionQuery = visibilityPrediction;
        IPGlobal.netherPortalOverlay = netherPortalOverlay;
        IPGlobal.scaleLimit = scaleLimit;
        IPGlobal.easeCreativePermission = easeCreativePermission;
        IPGlobal.easeCommandStickPermission = easeCommandStickPermission;
        IPGlobal.enableSharedBlockMeshBuffers = sharedBlockMeshBufferOptimization;
        IPGlobal.enableDatapackPortalGen = enableDatapackPortalGen;
        IPGlobal.hoppersThroughPortals = hoppersThroughPortals;
        // Immersive Aeronautics: a dedicated server tells its players (they draw and aim by its answer)
        qouteall.imm_ptl.core.compat.portal_pieces.IPPortalPiecesSync.onConfigChanged();
        IPGlobal.enableCrossPortalView = enableCrossPortalView;
        IPGlobal.enableClippingMechanism = enableClippingMechanism;
        IPGlobal.lightVanillaNetherPortalWhenCrouching = lightVanillaNetherPortalWhenCrouching;
        IPGlobal.enableNetherPortalEffect = enableNetherPortalEffect;
        IPGlobal.enableServerPerformanceAdjustment = enableServerPerformanceAdjustment;
        IPGlobal.enableCrossPortalSound = enableCrossPortalSound;
        IPGlobal.checkModInfoFromInternet = checkModInfoFromInternet;
        IPGlobal.enableUpdateNotification = enableUpdateNotification;
        IPGlobal.enableDepthClampForPortalRendering = useDepthClampForPortalRendering;
        BlockPortalShape.defaultLengthLimit = regularPortalLengthLimit;
        IPGlobal.maxNormalPortalRadius = Math.max(regularPortalLengthLimit / 2, 16);
        IPGlobal.chunkPacketDebug = chunkPacketDebug;
        IPGlobal.saveMemoryInBufferPack = saveMemoryInBufferPack;
        
        Helper.LOGGER.info("iPortal Config Applied");
    }
    
    public boolean shouldDisplayWarning(String warningKey) {
        return enableWarning && !disabledWarnings.contains(warningKey);
    }
    
}
