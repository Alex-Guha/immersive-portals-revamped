/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.peripheral.dim_stack;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.platform_specific.IPConfig;
import qouteall.imm_ptl.core.platform_specific.O_O;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;
import qouteall.imm_ptl.peripheral.alternate_dimension.AlternateDimensions;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.api.McRemoteProcedureCall;
import qouteall.q_misc_util.api.McRemoteProcedureCallClient;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class DimStackManagement {
    private static final Logger LOGGER = LogUtils.getLogger();
    
    public static DimStackInfo dimStackToApply = null;
    // Immersive Aeronautics: bedrock is replaced only on the sides of a dimension that a stack connects
    public static Map<ResourceKey<Level>, BedrockReplacement> bedrockReplacementMap = new HashMap<>();
    
    /**
     * Immersive Aeronautics: what a dimension's bedrock becomes, and on which side. Bedrock in the lower half of
     * the dimension's logical height belongs to its floor, the rest to its ceiling.
     */
    public record BedrockReplacement(@Nullable BlockState block, boolean floor, boolean ceil) {
        public boolean replacesAny() {
            return block != null && (floor || ceil);
        }
        
        public static int middleY(ServerLevelAccessor level) {
            return (McHelper.getMinY(level) + McHelper.getMaxContentYExclusive(level)) / 2;
        }
        
        static Map<ResourceKey<Level>, BedrockReplacement> merge(
            Map<ResourceKey<Level>, BedrockReplacement> map, ResourceKey<Level> dim, BedrockReplacement r
        ) {
            map.merge(dim, r, (a, b) -> new BedrockReplacement(
                b.block != null ? b.block : a.block, a.floor || b.floor, a.ceil || b.ceil
            ));
            return map;
        }
    }
    
    public static void init() {
        // Immersive Aeronautics: the pre-update event for a new world's stack is posted in onServerCreatedWorlds
        // (it listened for DimensionEvents.ServerDimensionsLoadEvent, which nothing posts since DimLib was dropped)

        // Immersive Aeronautics: bedrock refuses spawns, its replacement may not, so keep them off a replaced roof
        NeoForge.EVENT_BUS.addListener(MobSpawnEvent.SpawnPlacementCheck.class, event -> {
            BlockPos pos = event.getPos();
            ServerLevelAccessor level = event.getLevel();
            BedrockReplacement replacement = bedrockReplacementMap.get(level.getLevel().dimension());
            if (replacement != null && replacement.ceil() && replacement.block() != null
                && pos.getY() == McHelper.getMaxContentYExclusive(level)
                && level.getBlockState(pos.below()) == replacement.block()) {
                event.setResult(MobSpawnEvent.SpawnPlacementCheck.Result.FAIL);
            }
        });
    }

    private static boolean isDimStackEnabled() {
        return true;
    }
    
    // at that time, only overworld has been created, only overworld data can be read
    // it's going to generate overworld spawn chunks
    // make sure the bedrock replacement map for overworld is initialized in time
    public static void onServerEarlyInit(MinecraftServer server) {
        if (!isDimStackEnabled()) {
            return;
        }

        updateDimStackFromPresetInDedicatedServer(server);
        
        DimStackManagement.bedrockReplacementMap = dimStackToApply != null ?
            dimStackToApply.getBedrockReplacements() : new HashMap<>();
    }
    
    public static void onServerCreatedWorlds(MinecraftServer server) {
        if (!isDimStackEnabled()) {
            return;
        }

        // Immersive Aeronautics: the alternate dimensions this world already has, and those the new stack uses
        AlternateDimensions.onServerCreatedWorlds(server);
        
        if (dimStackToApply != null) {
            NeoForge.EVENT_BUS.post(new DimensionStackAPI.DimensionStackPreUpdateEvent(server, dimStackToApply));
            dimStackToApply.apply(server);
            dimStackToApply = null;
        }
        else {
            updateBedrockReplacementFromStorage(server);
        }
    }
    
    private static void updateDimStackFromPresetInDedicatedServer(MinecraftServer server) {
        if (O_O.isDedicatedServer()) {
            DimStackInfo dimStackPreset = getDimStackPreset();
            
            if (dimStackPreset != null) {
                if (!hasDimStackPortal(server)) {
                    LOGGER.info("Applying dimension stack preset in dedicated server");
                    dimStackToApply = dimStackPreset;
                }
                else {
                    LOGGER.info("There are already dim stack portals, so the preset is not applied");
                }
            }
            else {
                LOGGER.info("The server has no dimension stack preset.");
            }
        }
    }
    
    private static void updateBedrockReplacementFromStorage(MinecraftServer server) {
        // do not mutate the old map to avoid data race
        // Immersive Aeronautics: the sides come from the floor and ceiling portals, both ways, as the stack is
        // not saved; a side with no portal keeps its bedrock
        Set<DimStackInfo.PortalInfo> sides = getConnectedSides(server);
        Map<ResourceKey<Level>, BedrockReplacement> newMap = new HashMap<>();
        for (ServerLevel world : server.getAllLevels()) {
            BlockState block = GlobalPortalStorage.get(world).bedrockReplacement;
            BedrockReplacement replacement = new BedrockReplacement(
                block,
                sides.contains(new DimStackInfo.PortalInfo(world.dimension(), VerticalConnectingPortal.ConnectorType.floor)),
                sides.contains(new DimStackInfo.PortalInfo(world.dimension(), VerticalConnectingPortal.ConnectorType.ceil))
            );
            newMap.put(world.dimension(), replacement);
            if (block != null) {
                LOGGER.info(
                    "Bedrock Replacement {} {} floor={} ceiling={}",
                    world.dimension().location(),
                    BuiltInRegistries.BLOCK.getKey(block.getBlock()),
                    replacement.floor(), replacement.ceil()
                );
            }
        }
        bedrockReplacementMap = newMap;
    }
    
    // Immersive Aeronautics: every floor and ceiling a vertical connecting portal leaves from or arrives at
    private static Set<DimStackInfo.PortalInfo> getConnectedSides(MinecraftServer server) {
        Set<DimStackInfo.PortalInfo> sides = new HashSet<>();
        for (ServerLevel world : server.getAllLevels()) {
            for (var portal : GlobalPortalStorage.get(world).data) {
                if (!(portal instanceof VerticalConnectingPortal)) {
                    continue;
                }
                sides.add(new DimStackInfo.PortalInfo(
                    world.dimension(),
                    portal.getNormal().y > 0 ?
                        VerticalConnectingPortal.ConnectorType.floor : VerticalConnectingPortal.ConnectorType.ceil
                ));
                ServerLevel dest = server.getLevel(portal.getDestDim());
                if (dest != null) {
                    sides.add(new DimStackInfo.PortalInfo(
                        dest.dimension(),
                        portal.getDestPos().y < BedrockReplacement.middleY(dest) ?
                            VerticalConnectingPortal.ConnectorType.floor : VerticalConnectingPortal.ConnectorType.ceil
                    ));
                }
            }
        }
        return sides;
    }

    public static void replaceBedrock(ServerLevel world, ChunkAccess chunk) {
        if (!isDimStackEnabled()) {
            return;
        }

        if (bedrockReplacementMap == null) {
            LOGGER.error("Dimension Stack Bedrock Replacement Abnormal");
            return;
        }
        
        BedrockReplacement replacement = bedrockReplacementMap.get(world.dimension());
        
        // Immersive Aeronautics: only the connected sides; a floor or ceiling with no portal keeps its bedrock
        if (replacement != null && replacement.replacesAny()) {
            int middleY = BedrockReplacement.middleY(world);
            int fromY = replacement.floor() ? chunk.getMinBuildHeight() : middleY;
            int toY = replacement.ceil() ? chunk.getMaxBuildHeight() : middleY;
            BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = fromY; y < toY; y++) {
                        mutable.set(x, y, z);
                        BlockState blockState = chunk.getBlockState(mutable);
                        if (blockState.getBlock() == Blocks.BEDROCK) {
                            chunk.setBlockState(
                                mutable,
                                replacement.block(),
                                false
                            );
                        }
                    }
                }
            }
        }
    }
    
    private static Collection<ResourceKey<Level>> collectDimStackCandidateWhenServerRunning(
        MinecraftServer server
    ) {
        LinkedHashSet<ResourceKey<Level>> result = new LinkedHashSet<>(server.levelKeys());
        
        Collection<ResourceKey<Level>> extra =
            NeoForge.EVENT_BUS.post(new DimensionStackAPI.DimensionStackCandidateCollectionEvent(server.registryAccess(),
                    server.getWorldData().worldGenOptions())).getDimensionsResult();
        
        result.addAll(extra);
        
        return result;
    }
    
    public static void onDimensionStackCommandExecute(
        ServerPlayer player
    ) {
        List<String> dimIdList = collectDimStackCandidateWhenServerRunning(player.server)
            .stream().map(k -> k.location().toString()).toList();
        
        McRemoteProcedureCall.tellClientToInvoke(
            player,
            "qouteall.imm_ptl.peripheral.dim_stack.DimStackManagement.ClientRemoteCallables.clientOpenScreen",
            dimIdList
        );
    }
    
    // Immersive Aeronautics: the client's half of the RPCs in a class of its own. A dedicated server loads
    // RemoteCallables to find serverSetupDimStack, and verifying clientOpenScreen there loaded the client's Screen class,
    // which NeoForge refuses on a dedicated server: the packet failed to parse and the player was kicked.
    public static class ClientRemoteCallables {
        public static void clientOpenScreen(List<String> dimensions) {
            List<ResourceKey<Level>> dimensionList =
                dimensions.stream().map(Helper::dimIdToKey).collect(Collectors.toList());
            
            DimStackGuiController controller = new DimStackGuiController(
                null,
                () -> dimensionList,
                dimStackInfo -> {
                    if (dimStackInfo != null) {
                        McRemoteProcedureCallClient.tellServerToInvoke(
                            "qouteall.imm_ptl.peripheral.dim_stack.DimStackManagement.RemoteCallables.serverSetupDimStack",
                            dimStackInfo
                        );
                    }
                    else {
                        McRemoteProcedureCallClient.tellServerToInvoke(
                            "qouteall.imm_ptl.peripheral.dim_stack.DimStackManagement.RemoteCallables.serverRemoveDimStack"
                        );
                    }
                    Minecraft.getInstance().setScreen(null);
                }
            );
            controller.initializeAsDefault();
            Minecraft.getInstance().setScreen(controller.view);
        }
    }
    
    public static class RemoteCallables {
        public static void serverSetupDimStack(
            ServerPlayer player, DimStackInfo dimStackInfo
        ) {
            if (!player.hasPermissions(2)) {
                player.sendSystemMessage(Component.literal(
                    "You don't have permission to change dimension stack"
                ));
                return;
            }

            if (!isDimStackEnabled()) {
                player.sendSystemMessage(Component.literal(
                    "Dimension stack feature is not enabled"
                ));
                return;
            }
            
            MinecraftServer server = player.getServer();
            
            updateDimStack(server, dimStackInfo);
            
            player.displayClientMessage(
                Component.translatable("imm_ptl.dim_stack_established"),
                false
            );
        }
        
        public static void serverRemoveDimStack(
            ServerPlayer player
        ) {
            if (!player.hasPermissions(2)) {
                Helper.err("one player without permission tries to change dimension stack");
                return;
            }
            
            MinecraftServer server = player.getServer();
            
            clearDimStackPortals(server);
            
            player.displayClientMessage(
                Component.translatable("imm_ptl.dim_stack_removed"),
                false
            );
            
            // on dedicated server, the preset should be consistent with the current dimension stack
            // because it will try to apply dimension stack preset when initializing the server
            if (O_O.isDedicatedServer()) {
                setDimStackPreset(null);
            }
        }
    }
    
    private static void updateDimStack(MinecraftServer server, DimStackInfo dimStackInfo) {
        NeoForge.EVENT_BUS.post(new DimensionStackAPI.DimensionStackPreUpdateEvent(server, dimStackInfo));
        
        clearDimStackPortals(server);
        
        dimStackInfo.apply(server);
        
        // on dedicated server, the preset should be consistent with the current dimension stack
        // because it will try to apply dimension stack preset when initializing the server
        if (O_O.isDedicatedServer()) {
            setDimStackPreset(dimStackInfo);
        }
    }
    
    public static boolean hasDimStackPortal(MinecraftServer server) {
        for (ServerLevel world : server.getAllLevels()) {
            GlobalPortalStorage gps = GlobalPortalStorage.get(world);
            if (Helper.indexOf(gps.data, p -> p instanceof VerticalConnectingPortal) != -1) {
                return true;
            }
        }
        return false;
    }
    
    private static void clearDimStackPortals(MinecraftServer server) {
        for (ServerLevel world : server.getAllLevels()) {
            GlobalPortalStorage gps = GlobalPortalStorage.get(world);
            gps.data.removeIf(p -> p instanceof VerticalConnectingPortal);
            gps.bedrockReplacement = null;
            gps.onDataChanged();
        }
        
        updateBedrockReplacementFromStorage(server);
    }
    
    @Nullable
    public static DimStackInfo getDimStackPreset() {
        JsonObject json = IPConfig.getConfig().dimStackPreset;
        if (json == null) {
            return null;
        }
        
        try {
            DimStackInfo dimStackInfo = IPGlobal.gson.fromJson(json, DimStackInfo.class);
            return dimStackInfo;
        }
        catch (Exception e) {
            LOGGER.error("Cannot parse dimension stack preset JSON {}", json, e);
            return null;
        }
    }
    
    public static void setDimStackPreset(@Nullable DimStackInfo preset) {
        JsonObject json = null;
        if (preset != null) {
            json = IPGlobal.gson.toJsonTree(preset).getAsJsonObject();
        }
        IPConfig config = IPConfig.getConfig();
        config.dimStackPreset = json;
        config.saveConfigFile();
    }
}
