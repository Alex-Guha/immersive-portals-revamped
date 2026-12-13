/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import net.mehvahdjukaar.vista.common.broadcast.BroadcastManager;
import net.mehvahdjukaar.vista.common.broadcast.IBroadcastLocation;
import net.mehvahdjukaar.vista.common.broadcast.LevelBEBroadcastLocation;
import net.mehvahdjukaar.vista.common.tv.TVBlockEntity;
import net.mehvahdjukaar.vista.integration.sable.SableCompat;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.chunk_loading.ChunkLoader;
import qouteall.imm_ptl.core.chunk_loading.ChunkVisibility;
import qouteall.imm_ptl.core.chunk_loading.ImmPtlChunkTracking;
import qouteall.imm_ptl.core.compat.mixin_render_tweaks.IEVistaServerCameraChunkManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.BiPredicate;

/**
 * Vista's far cameras under IP (server). Vista sends a player the area around each viewfinder shown by a television
 * the player can see: it finds those televisions with vanilla's chunk tracking view (empty under IP, so never any) in
 * the player's own dimension, and sends the areas through vanilla's chunk tracking (replaced by IP's).
 * <p>
 * Here the televisions are those whose chunk IP sends the player, in any dimension (seen through portals included),
 * followed as Vista does to their viewfinders and to televisions near those, two deep. Each viewfinder's area is sent
 * through IP: a per-player {@link ChunkLoader} of Vista's radius, in the viewfinder's own dimension, so the chunks and
 * their entities reach the client's world of that dimension.
 * <p>
 * Vista only sends an area that is loaded anyway, and loads it itself only with its {@code load_viewed_chunks} option
 * (force-loading, which works in any dimension). An IP chunk loader also loads what it sends, so one is given only
 * while the viewfinder's chunk is loaded by something else: force-loaded (Vista's option, {@code /forceload}), or sent
 * to another player for another reason than a viewfinder.
 */
public final class IPVistaCameras {
    private IPVistaCameras() {
    }

    private static final int MAX_TV_CHAIN_DEPTH = 2;
    private static final int CHAINED_TV_SCAN_RADIUS = 4;

    private static final Map<ServerPlayer, Map<GlobalPos, ChunkLoader>> LOADERS = new WeakHashMap<>();

    /** In place of Vista's {@code findViewFindersWatchedBy}. */
    public static Set<GlobalPos> findWatchedViewfinders(ServerPlayer player) {
        MinecraftServer server = player.server;
        Map<ResourceKey<Level>, Set<TVBlockEntity>> loadedTvs = IEVistaServerCameraChunkManager.ip_getLoadedTvs();

        List<ChunkLoader> baseLoaders = new ArrayList<>();
        ChunkVisibility.foreachBaseChunkLoaders(player, baseLoaders::add);

        Set<GlobalPos> found = new HashSet<>();
        Set<TVBlockEntity> visited = new HashSet<>();
        List<GlobalPos> frontier = new ArrayList<>();

        for (Map.Entry<ResourceKey<Level>, Set<TVBlockEntity>> entry : loadedTvs.entrySet()) {
            ResourceKey<Level> dimension = entry.getKey();
            ServerLevel level = server.getLevel(dimension);
            if (level == null) {
                continue;
            }
            collect(
                level, entry.getValue(),
                (x, z) -> ImmPtlChunkTracking.isPlayerWatchingChunk(player, dimension, x, z),
                baseLoaders, found, visited, frontier
            );
        }

        for (int depth = 1; depth < MAX_TV_CHAIN_DEPTH && !frontier.isEmpty(); depth++) {
            List<GlobalPos> next = new ArrayList<>();
            for (GlobalPos viewfinder : frontier) {
                ServerLevel level = server.getLevel(viewfinder.dimension());
                Set<TVBlockEntity> tvs = loadedTvs.get(viewfinder.dimension());
                if (level == null || tvs == null) {
                    continue;
                }
                ChunkPos center = new ChunkPos(viewfinder.pos());
                collect(
                    level, tvs,
                    (x, z) -> center.getChessboardDistance(x, z) <= CHAINED_TV_SCAN_RADIUS,
                    baseLoaders, found, visited, next
                );
            }
            frontier = next;
        }

        return found;
    }

    private static void collect(
        ServerLevel level, Set<TVBlockEntity> tvs, BiPredicate<Integer, Integer> isChunkInArea,
        List<ChunkLoader> baseLoaders, Set<GlobalPos> found, Set<TVBlockEntity> visited, List<GlobalPos> newlyFound
    ) {
        BroadcastManager broadcasts = BroadcastManager.getInstance(level);
        MinecraftServer server = level.getServer();
        for (TVBlockEntity tv : List.copyOf(tvs)) {
            if (tv.isRemoved() || visited.contains(tv)) {
                continue;
            }
            ChunkPos tvChunk = SableCompat.projectChunkOutOfSubLevel(level, tv.getBlockPos());
            if (tvChunk == null || !isChunkInArea.test(tvChunk.x, tvChunk.z)) {
                continue;
            }
            visited.add(tv);
            Shown shown = findViewfinderShownBy(tv, broadcasts, server);
            if (shown == null) {
                continue;
            }
            // already sent to the player with its surroundings, through its view or a portal's (as Vista skips one in
            // view); one on a ship is followed anyway, as Vista does from 6.0.5
            if (!shown.onShip() && isCovered(baseLoaders, shown.viewfinder())) {
                continue;
            }
            if (found.add(shown.viewfinder())) {
                newlyFound.add(shown.viewfinder());
            }
        }
    }

    /** A television's viewfinder, projected out of its ship if on one, and whether it is on a ship. */
    private record Shown(GlobalPos viewfinder, boolean onShip) {
    }

    /**
     * Vista's {@code findViewFinderShownBy} (up to 6.0.4) and {@code findViewFinderToSend} (6.0.5, which also tells
     * whether the viewfinder is on a ship) through Vista's public API, so every Vista from 6.0.0 works.
     */
    private static @Nullable Shown findViewfinderShownBy(TVBlockEntity tv, BroadcastManager broadcasts, MinecraftServer server) {
        UUID feedId = tv.getViewingFeedId();
        if (feedId == null) {
            return null;
        }
        IBroadcastLocation location = broadcasts.getFeedLocationById(feedId);
        if (location == null) {
            return null;
        }
        GlobalPos sendPos = location.getChunkSendPosition();
        if (sendPos == null) {
            return null;
        }
        ServerLevel level = server.getLevel(sendPos.dimension());
        if (level == null) {
            return new Shown(sendPos, false);
        }
        ChunkPos chunk = SableCompat.projectChunkOutOfSubLevel(level, sendPos.pos());
        if (chunk == null) {
            return null;
        }
        boolean onShip = location instanceof LevelBEBroadcastLocation blockEntity
            && SableCompat.isOnSubLevel(level, blockEntity.globalPos().pos());
        return new Shown(GlobalPos.of(sendPos.dimension(), chunk.getWorldPosition()), onShip);
    }

    private static boolean isCovered(List<ChunkLoader> loaders, GlobalPos pos) {
        ChunkPos chunk = new ChunkPos(pos.pos());
        for (ChunkLoader loader : loaders) {
            if (loader.dimension() == pos.dimension()
                && Math.max(Math.abs(loader.x() - chunk.x), Math.abs(loader.z() - chunk.z)) <= loader.radius()) {
                return true;
            }
        }
        return false;
    }

    /** After Vista's {@code refreshWatchedViewFinders}: the player's loaders follow the viewfinders it watches. */
    public static void updateLoaders(ServerPlayer player, Set<GlobalPos> viewfinders, int radius) {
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

    public static void removeLoaders(ServerPlayer player) {
        Map<GlobalPos, ChunkLoader> mine = LOADERS.remove(player);
        if (mine != null) {
            for (ChunkLoader loader : mine.values()) {
                ImmPtlChunkTracking.removePerPlayerAdditionalChunkLoader(player, loader);
            }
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
