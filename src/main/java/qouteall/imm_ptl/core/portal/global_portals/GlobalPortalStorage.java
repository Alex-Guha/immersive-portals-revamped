/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.portal.global_portals;

import com.mojang.logging.LogUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.HolderLookup;
import de.nick1st.imm_ptl.events.ClientCleanupEvent;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientCommonPacketListener;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.apache.commons.lang3.Validate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.CHelper;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.IPCGlobal;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.api.PortalAPI;
import qouteall.imm_ptl.core.ducks.IEClientWorld;
import qouteall.imm_ptl.core.network.ImmPtlNetworking;
import qouteall.imm_ptl.core.platform_specific.O_O;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.MiscHelper;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

/**
 * Stores global portals.
 * Also stores bedrock replacement block state for dimension stack.
 */
@SuppressWarnings("resource")
public class GlobalPortalStorage extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();

    public List<Portal> data;
    public final WeakReference<ServerLevel> world;
    private int version = 1;
    private boolean shouldReSync = false;
    // Immersive Aeronautics: global portals added, changed or removed since the last tick, sent one by one
    // (ImmPtlNetworking.GlobalPortalDeltaPacket) instead of the whole storage to every player
    private final java.util.Set<java.util.UUID> updatedPortals = new java.util.LinkedHashSet<>();
    private final java.util.Set<java.util.UUID> removedPortals = new java.util.LinkedHashSet<>();
    
    @Nullable
    public BlockState bedrockReplacement;
    
    public static void init() {
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> {
            event.getServer().getAllLevels().forEach(world1 -> {
                GlobalPortalStorage gps = GlobalPortalStorage.get(world1);
                gps.tick();
            });
        });

        // Immersive Aeronautics: at the server's stop, not every tick: every global portal read as removed on the
        // server, so anything that asked isRemoved() skipped them (a dimension stack's floor and ceiling)
        NeoForge.EVENT_BUS.addListener(ServerStoppingEvent.class, event -> {
            MinecraftServer s = event.getServer();
            for (ServerLevel world : s.getAllLevels()) {
                get(world).onServerClose();
            }
        });
        // @Nick1st - DimLib removal
//        NeoForge.EVENT_BUS.addListener(DimensionEvents.ServerDimensionDynamicUpdateEvent.class, event -> {
//            for (ServerLevel world : server.getAllLevels()) {
//                GlobalPortalStorage gps = get(world);
//                gps.clearAbnormalPortals(server);
//                gps.syncToAllPlayers();
//            }
//        });

        if (!O_O.isDedicatedServer()) {
            initClient();
        }
    }

    public static GlobalPortalStorage get(
        ServerLevel world
    ) {
        return world.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(
                () -> {
                    LOGGER.info("Global portal storage initialized {}", world.dimension().location());
                    return new GlobalPortalStorage(world);
                },
                (nbt, holderLookup) -> {
                    GlobalPortalStorage globalPortalStorage = new GlobalPortalStorage(world);
                    globalPortalStorage.fromNbt(nbt);
                    return globalPortalStorage;
                },
                null
            ),
            "global_portal"
        );
    }

    //@OnlyIn(Dist.CLIENT)
    private static void initClient() {
        NeoForge.EVENT_BUS.addListener(ClientCleanupEvent.class, e -> GlobalPortalStorageClient.onClientCleanup());
    }

    // @Nick1st - Moved to client class
//    @Environment(EnvType.CLIENT)
//    private static void onClientCleanup() {
//        if (ClientWorldLoader.getIsInitialized()) {
//            for (ClientLevel clientWorld : ClientWorldLoader.getClientWorlds()) {
//                for (Portal globalPortal : getGlobalPortals(clientWorld)) {
//                    globalPortal.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
//                }
//            }
//        }
//    }
    
    public GlobalPortalStorage(ServerLevel world_) {
        world = new WeakReference<>(world_);
        data = new ArrayList<>();
    }
    
    public static void onPlayerLoggedIn(ServerPlayer player) {
        MiscHelper.getServer().getAllLevels().forEach(
            world -> {
                GlobalPortalStorage storage = get(world);
                if (!storage.data.isEmpty()) {
                    Packet<ClientCommonPacketListener> packet = createSyncPacket(world, storage);
                    player.connection.send(packet);
                }
            }
        );
        
    }
    
    public static Packet<ClientCommonPacketListener> createSyncPacket(
        ServerLevel world, GlobalPortalStorage storage
    ) { // TODO @Nick1st Check
        return new ClientboundCustomPayloadPacket(
                new ImmPtlNetworking.GlobalPortalSyncPacket(
                        PortalAPI.serverDimKeyToInt(world.getServer(), world.dimension()),
                        storage.save(new CompoundTag(), world.registryAccess())));
    }
    
    public void onDataChanged() {
        setDirty(true);
        
        shouldReSync = true;
    }
    
    public void removePortal(Portal portal) {
        data.remove(portal);
        portal.remove(Entity.RemovalReason.KILLED);
        // Immersive Aeronautics: sent alone, not with the whole storage
        onPortalRemoved(portal);
    }

    // Immersive Aeronautics: one global portal changed (its state, its animation): sent alone at the next tick
    public void onPortalUpdated(Portal portal) {
        setDirty(true);
        removedPortals.remove(portal.getUUID());
        updatedPortals.add(portal.getUUID());
    }

    // Immersive Aeronautics: one global portal removed: sent alone at the next tick
    private void onPortalRemoved(Portal portal) {
        setDirty(true);
        updatedPortals.remove(portal.getUUID());
        removedPortals.add(portal.getUUID());
    }
    
    public void addPortal(Portal portal) {
        Validate.isTrue(!data.contains(portal));
        
        Validate.isTrue(portal.isPortalValid());
        
        portal.isGlobalPortal = true;
        portal.myUnsetRemoved();
        data.add(portal);
        // Immersive Aeronautics: sent alone, not with the whole storage
        onPortalUpdated(portal);
    }
    
    public void removePortals(Predicate<Portal> predicate) {
        data.removeIf(portal -> {
            final boolean shouldRemove = predicate.test(portal);
            if (shouldRemove) {
                portal.remove(Entity.RemovalReason.KILLED);
                // Immersive Aeronautics: sent alone, not with the whole storage
                onPortalRemoved(portal);
            }
            return shouldRemove;
        });
    }
    
    // Immersive Aeronautics: the portals added, changed or removed since the last tick, to every player
    private void sendDeltaToAllPlayers() {
        ServerLevel currWorld = world.get();
        Validate.notNull(currWorld);
        java.util.List<CompoundTag> upserts = new ArrayList<>(updatedPortals.size());
        for (Portal portal : data) {
            if (updatedPortals.contains(portal.getUUID())) {
                upserts.add(writePortalToTag(portal));
            }
        }
        Packet packet = new ClientboundCustomPayloadPacket(new ImmPtlNetworking.GlobalPortalDeltaPacket(
            PortalAPI.serverDimKeyToInt(currWorld.getServer(), currWorld.dimension()), upserts,
            new ArrayList<>(removedPortals)));
        updatedPortals.clear();
        removedPortals.clear();
        McHelper.getRawPlayerList().forEach(player -> player.connection.send(packet));
    }

    // Immersive Aeronautics: a global portal as the storage saves it (and the delta packet sends it)
    static CompoundTag writePortalToTag(Portal portal) {
        CompoundTag portalTag = new CompoundTag();
        portal.saveWithoutId(portalTag);
        portalTag.putString("entity_type", EntityType.getKey(portal.getType()).toString());
        return portalTag;
    }

    private void syncToAllPlayers() {
        ServerLevel currWorld = world.get();
        Validate.notNull(currWorld);
        Packet packet = createSyncPacket(currWorld, this);
        McHelper.getRawPlayerList().forEach(
            player -> player.connection.send(packet)
        );
    }
    
    public void fromNbt(CompoundTag tag) {
        
        ServerLevel currWorld = world.get();
        Validate.notNull(currWorld, "world is null");

        List<Portal> newData = getPortalsFromTag(tag, currWorld);
        data = newData;
        
        if (tag.contains("version")) {
            version = tag.getInt("version");
        }
        
        if (tag.contains("bedrockReplacement")) {
            bedrockReplacement = NbtUtils.readBlockState(
                currWorld.holderLookup(Registries.BLOCK),
                tag.getCompound("bedrockReplacement")
            );
        }
        else {
            bedrockReplacement = null;
        }
        
        clearAbnormalPortals(currWorld.getServer());
    }
    
    static List<Portal> getPortalsFromTag(
            CompoundTag tag,
            Level currWorld
    ) {
        /**{@link CompoundTag#getType()}*/
        ListTag listTag = tag.getList("data", 10);
        
        List<Portal> newData = new ArrayList<>();
        
        for (int i = 0; i < listTag.size(); i++) {
            CompoundTag compoundTag = listTag.getCompound(i);
            Portal e = readPortalFromTag(currWorld, compoundTag);
            if (e != null) {
                newData.add(e);
            }
            else {
                Helper.err("error reading portal" + compoundTag);
            }
        }
        return newData;
    }
    
    static Portal readPortalFromTag(Level currWorld, CompoundTag compoundTag) {
        ResourceLocation entityId = McHelper.newResourceLocation(compoundTag.getString("entity_type"));
        EntityType<?> entityType = BuiltInRegistries.ENTITY_TYPE.get(entityId);
        
        Entity e = entityType.create(currWorld);
        e.load(compoundTag);
        
        ((Portal) e).isGlobalPortal = true;
        
        // normal portals' bounding boxes are limited
        // update to non-limited bounding box
        ((Portal) e).updateCache();
        
        return (Portal) e;
    }
    
    @Override
    public @NotNull CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (data == null) {
            return tag;
        }
        
        ListTag listTag = new ListTag();
        ServerLevel currWorld = world.get();
        Validate.notNull(currWorld, "world is null");
        
        for (Portal portal : data) {
            Validate.isTrue(portal.level() == currWorld);
            CompoundTag portalTag = new CompoundTag();
            portal.saveWithoutId(portalTag);
            portalTag.putString(
                "entity_type",
                EntityType.getKey(portal.getType()).toString()
            );
            listTag.add(portalTag);
        }
        
        tag.put("data", listTag);
        
        tag.putInt("version", version);
        
        if (bedrockReplacement != null) {
            tag.put("bedrockReplacement", NbtUtils.writeBlockState(bedrockReplacement));
        }
        
        return tag;
    }
    
    public void tick() {
        // Immersive Aeronautics: global portals are not entities and are not ticked as one: their animation runs here
        // (deterministic from the game time, so nothing is sent per tick), and a resync they ask for is sent alone. Over
        // a copy: a mod's animation driver may add or remove global portals (IPGlobalPortalsAPI)
        if (data != null) {
            for (Portal portal : List.copyOf(data)) {
                if (portal.animation.hasAnimationDriver()) {
                    portal.animation.tick(portal);
                }
                if (portal.isReloadAndSyncNextTick()) {
                    portal.reloadAndSyncToClient();
                }
            }
        }
        if (shouldReSync) {
            syncToAllPlayers();
            shouldReSync = false;
            updatedPortals.clear();
            removedPortals.clear();
        } else if (!updatedPortals.isEmpty() || !removedPortals.isEmpty()) {
            sendDeltaToAllPlayers();
        }
        
        if (version <= 1) {
            upgradeData(world.get());
            version = 2;
            setDirty(true);
        }
    }
    
    public void clearAbnormalPortals(MinecraftServer server) {
        data.removeIf(e -> {
            ResourceKey<Level> dimensionTo = ((Portal) e).getDestDim();
            if (server.getLevel(dimensionTo) == null) {
                LOGGER.error("Missing Dimension for global portal {}", dimensionTo.location());
                return true;
            }
            return false;
        });
    }
    
    private static void upgradeData(ServerLevel world) {
        //removed
    }

    // TODO @Nick1st - Actually sync
    // @Nick1st - Moved to client class
//    @Environment(EnvType.CLIENT)
//    public static void receiveGlobalPortalSync(ResourceKey<Level> dimension, CompoundTag compoundTag) {
//        ClientLevel world = ClientWorldLoader.getWorld(dimension);
//
//        List<Portal> oldGlobalPortals = ((IEClientWorld) world).ip_getGlobalPortals();
//        if (oldGlobalPortals != null) {
//            for (Portal p : oldGlobalPortals) {
//                p.remove(Entity.RemovalReason.KILLED);
//            }
//        }
//
//        List<Portal> newPortals = getPortalsFromTag(compoundTag, world);
//        for (Portal p : newPortals) {
//            p.myUnsetRemoved();
//            p.isGlobalPortal = true;
//
//            Validate.isTrue(p.isPortalValid());
//
//            ClientWorldLoader.getWorld(p.getDestDim());
//        }
//
//        ((IEClientWorld) world).ip_setGlobalPortals(newPortals);
//
//        LOGGER.info("Global Portals Updated {}", dimension.location());
//    }
    
    public static void convertNormalPortalIntoGlobalPortal(Portal portal) {
        Validate.isTrue(!portal.getIsGlobal());
        Validate.isTrue(!portal.level().isClientSide());
        
        // global portal can only be square
        portal.setPortalShapeToDefault();
        
        portal.remove(Entity.RemovalReason.KILLED);
        
        Portal newPortal = McHelper.copyEntity(portal);
        
        get(((ServerLevel) portal.level())).addPortal(newPortal);
    }
    
    public static void convertGlobalPortalIntoNormalPortal(Portal portal) {
        Validate.isTrue(portal.getIsGlobal());
        Validate.isTrue(!portal.level().isClientSide());
        
        get(((ServerLevel) portal.level())).removePortal(portal);
        
        Portal newPortal = McHelper.copyEntity(portal);
        
        McHelper.spawnServerEntity(newPortal);
    }
    
    private void onServerClose() {
        for (Portal portal : data) {
            portal.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        }
    }
    
    @NotNull
    public static List<Portal> getGlobalPortals(Level world) {
        List<Portal> result;
        if (world.isClientSide()) {
            result = CHelper.getClientGlobalPortal(world);
        }
        else if (world instanceof ServerLevel) {
            result = get(((ServerLevel) world)).data;
        }
        else {
            result = null;
        }
        return result != null ? result : Collections.emptyList();
    }
}
