/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.google.common.collect.ImmutableSet;
import com.mojang.logging.LogUtils;
import net.mehvahdjukaar.vista.VistaMod;
import net.mehvahdjukaar.vista.api.VistaApi;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.chunk_loading.ChunkLoader;
import qouteall.imm_ptl.core.chunk_loading.ChunkVisibility;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTracking;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Vista's far cameras under IP (server), through Vista's API (Vista 7). Vista sends a player the area around each
 * viewfinder shown by a television the player can see. It asks us which chunks the player sees beyond vanilla's
 * tracking (IP's, through portals included, in any dimension) to find those televisions, follows them to their
 * viewfinders and to televisions near those, two deep, and skips a viewfinder the player already sees.
 * <p>
 * Vista sends a viewfinder's area through vanilla's chunk tracking, which IP replaces, so here each area is sent
 * through IP: a per-player {@link ChunkLoader} of Vista's radius, in the viewfinder's own dimension, so the chunks and
 * their entities reach the client's world of that dimension. Vista hands over the viewfinders in other dimensions
 * itself; those in the player's dimension are read from its per-player record.
 * <p>
 * Vista only sends an area that is loaded anyway, and loads it itself only with its {@code load_viewed_chunks} option
 * (force-loading, which works in any dimension). An IP chunk loader also loads what it sends, so one is given only
 * while the viewfinder's chunk is loaded by something else: force-loaded (Vista's option, {@code /forceload}), or sent
 * to another player for another reason than a viewfinder. That is checked again every {@link #REFRESH_INTERVAL} ticks.
 */
public final class IPVistaCameras implements VistaApi.ExtraChunkView {
    private IPVistaCameras() {
    }

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int REFRESH_INTERVAL = 40;

    private static final Map<ServerPlayer, Map<GlobalPos, ChunkLoader>> LOADERS = new WeakHashMap<>();
    /** The viewfinders Vista last gave for each player to send, and the radius to send around them. */
    private static final Map<ServerPlayer, Watched> WATCHED = new WeakHashMap<>();
    private static final Map<ServerPlayer, BaseLoaders> BASE_LOADERS = new WeakHashMap<>();
    private static boolean warnedNoWatchedRecord = false;

    private record Watched(Set<GlobalPos> viewfinders, int radius) {
    }

    private record BaseLoaders(int tick, List<ChunkLoader> loaders) {
    }

    public static void init() {
        VistaApi.registerExtraChunkView(new IPVistaCameras());
        NeoForge.EVENT_BUS.addListener(PlayerTickEvent.Post.class, event -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                refresh(player);
            }
        });
    }

    /**
     * Chunks IP sends the player through its own view and portals' (its base loaders), never through our viewfinder
     * loaders: a viewfinder counted as seen through its own loader is dropped by Vista, which drops the loader, which
     * makes it unseen again, every scan.
     */
    @Override
    public boolean canSeeChunk(ServerPlayer player, ResourceKey<Level> dimension, int x, int z) {
        return isCovered(baseLoaders(player), dimension, x, z);
    }

    @Override
    public void onUnsentViewFindersChanged(ServerPlayer player, ImmutableSet<GlobalPos> viewFinders, int chunkRadius) {
        Set<GlobalPos> viewfinders = new HashSet<>(viewFinders);
        if (chunkRadius > 0) {
            addThoseInPlayersDimension(player, viewfinders);
        }
        if (viewfinders.isEmpty() || chunkRadius <= 0) {
            WATCHED.remove(player);
        }
        else {
            WATCHED.put(player, new Watched(Set.copyOf(viewfinders), chunkRadius));
        }
        updateLoaders(player, viewfinders, chunkRadius);
    }

    /**
     * The viewfinders in the player's own dimension that Vista would send through vanilla's tracking (inert under IP).
     * Not in Vista's API: read from its per-player record, which Vista sets before it calls
     * {@link #onUnsentViewFindersChanged}. If a later Vista renames it, only those viewfinders go unsent.
     */
    private static void addThoseInPlayersDimension(ServerPlayer player, Set<GlobalPos> viewfinders) {
        try {
            ResourceKey<Level> dimension = player.level().dimension();
            for (GlobalPos viewfinder : VistaMod.EXTRA_VIEW_AREAS.getOrCreate(player).getWatchedViewFinders()) {
                if (viewfinder.dimension() == dimension) {
                    viewfinders.add(viewfinder);
                }
            }
        }
        catch (LinkageError e) {
            if (!warnedNoWatchedRecord) {
                warnedNoWatchedRecord = true;
                LOGGER.warn("[IPR] Vista's watched viewfinders not found ({}): far viewfinders in the player's own "
                    + "dimension are not sent", e.toString());
            }
        }
    }

    private static void refresh(ServerPlayer player) {
        if ((player.serverLevel().getGameTime() + player.getId()) % REFRESH_INTERVAL != 0) {
            return;
        }
        Watched watched = WATCHED.get(player);
        if (watched != null) {
            updateLoaders(player, watched.viewfinders(), watched.radius());
        }
    }

    private static List<ChunkLoader> baseLoaders(ServerPlayer player) {
        int tick = player.server.getTickCount();
        BaseLoaders cached = BASE_LOADERS.get(player);
        if (cached == null || cached.tick() != tick) {
            List<ChunkLoader> loaders = new ArrayList<>();
            ChunkVisibility.foreachBaseChunkLoaders(player, loaders::add);
            cached = new BaseLoaders(tick, loaders);
            BASE_LOADERS.put(player, cached);
        }
        return cached.loaders();
    }

    private static boolean isCovered(List<ChunkLoader> loaders, ResourceKey<Level> dimension, int x, int z) {
        for (ChunkLoader loader : loaders) {
            if (loader.dimension() == dimension
                && Math.max(Math.abs(loader.x() - x), Math.abs(loader.z() - z)) <= loader.radius()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isCovered(List<ChunkLoader> loaders, GlobalPos pos) {
        ChunkPos chunk = new ChunkPos(pos.pos());
        return isCovered(loaders, pos.dimension(), chunk.x, chunk.z);
    }

    /** The player's loaders follow the viewfinders Vista gave. */
    private static void updateLoaders(ServerPlayer player, Set<GlobalPos> viewfinders, int radius) {
        Map<GlobalPos, ChunkLoader> mine = LOADERS.computeIfAbsent(player, p -> new HashMap<>());

        Set<GlobalPos> wanted = new HashSet<>();
        if (radius > 0 && !player.isRemoved()) {
            for (GlobalPos viewfinder : viewfinders) {
                if (isLoadedByOthers(player, viewfinder)) {
                    wanted.add(viewfinder);
                }
            }
        }

        mine.entrySet().removeIf(entry -> {
            ChunkLoader loader = entry.getValue();
            if (wanted.contains(entry.getKey()) && loader.radius() == radius) {
                return false;
            }
            ImmPtlChunkTracking.removePerPlayerAdditionalChunkLoader(player, loader);
            return true;
        });

        for (GlobalPos viewfinder : wanted) {
            if (!mine.containsKey(viewfinder)) {
                ChunkPos chunk = new ChunkPos(viewfinder.pos());
                ChunkLoader loader = new ChunkLoader(viewfinder.dimension(), chunk.x, chunk.z, radius);
                mine.put(viewfinder, loader);
                ImmPtlChunkTracking.addPerPlayerAdditionalChunkLoader(player, loader);
            }
        }

        if (mine.isEmpty()) {
            LOADERS.remove(player);
        }
    }

    /**
     * Whether the viewfinder's chunk would be loaded without this player's viewfinder loaders: force-loaded, or sent to
     * another player other than through that player's own viewfinder loaders.
     */
    private static boolean isLoadedByOthers(ServerPlayer player, GlobalPos viewfinder) {
        ServerLevel level = player.server.getLevel(viewfinder.dimension());
        if (level == null) {
            return false;
        }
        ChunkPos chunk = new ChunkPos(viewfinder.pos());
        if (level.getForcedChunks().contains(chunk.toLong())) {
            return true;
        }
        return ImmPtlChunkTracking.getPlayersViewingChunk(viewfinder.dimension(), chunk.x, chunk.z)
            .anyMatch(other -> other != player && !isCovered(loadersOf(other), viewfinder));
    }

    private static List<ChunkLoader> loadersOf(ServerPlayer player) {
        Map<GlobalPos, ChunkLoader> loaders = LOADERS.get(player);
        return loaders == null ? List.of() : List.copyOf(loaders.values());
    }
}
