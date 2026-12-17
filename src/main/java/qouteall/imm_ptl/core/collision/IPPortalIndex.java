/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.collision;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The portals loaded in each level, server and client, filed under the chunk columns their boxes cover, for the search of
 * the portals a single move goes into ({@link IPMovePortals}): a move looks in the one to four columns it spans, not at
 * every portal of the level, and not in IP's section search widened by the largest portal's radius (32 blocks, about 125
 * sections). A portal files itself again at the end of its own tick when its box has moved to other columns (portals on
 * ships, animated portals); its box is filed with a margin, so it is found though it moves between ticks. Portals whose
 * box covers too many columns, and global portals, are checked at every move.
 */
public final class IPPortalIndex {
    /** How far [blocks] past its box a portal is filed: what it moves between two of its ticks. */
    private static final double MARGIN = 4.0;
    /** Above this many columns a portal goes on the list checked at every move. */
    private static final int MAX_COLUMNS = 64;

    private static final Map<Level, Grid> GRIDS = new ConcurrentHashMap<>();
    /** Per server level, its global portal storage (looking it up builds a factory and searches the level's data). */
    private static final Map<Level, GlobalPortalStorage> GLOBALS = new ConcurrentHashMap<>();

    private static final Portal[] NONE = new Portal[0];

    private IPPortalIndex() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, event -> {
            if (event.getEntity() instanceof Portal portal) {
                GRIDS.computeIfAbsent(event.getLevel(), level -> new Grid()).file(portal);
            }
        });
        NeoForge.EVENT_BUS.addListener(EntityLeaveLevelEvent.class, event -> {
            if (event.getEntity() instanceof Portal portal) {
                final Grid grid = GRIDS.get(event.getLevel());
                if (grid != null) {
                    grid.remove(portal);
                }
            }
        });
        NeoForge.EVENT_BUS.addListener(LevelEvent.Unload.class, event -> {
            if (event.getLevel() instanceof Level level) {
                GRIDS.remove(level);
                GLOBALS.remove(level);
            }
        });
    }

    /** Files {@code portal} again if its box now covers other columns; at the end of its tick. */
    public static void onPortalTick(final Portal portal) {
        final Grid grid = GRIDS.get(portal.level());
        if (grid != null) {
            grid.file(portal);
        }
    }

    /** Whether a portal entity of {@code level} has its box meeting {@code box} now. */
    public static boolean anyTouching(final Level level, final AABB box) {
        final Grid grid = GRIDS.get(level);
        if (grid == null) {
            return false;
        }
        final Snapshot snapshot = grid.snapshot;
        for (final Portal portal : snapshot.everywhere()) {
            if (!portal.isRemoved() && portal.getBoundingBox().intersects(box)) {
                return true;
            }
        }
        if (snapshot.columns().isEmpty()) {
            return false;
        }
        final int minX = ((int) Math.floor(box.minX)) >> 4;
        final int maxX = ((int) Math.floor(box.maxX)) >> 4;
        final int minZ = ((int) Math.floor(box.minZ)) >> 4;
        final int maxZ = ((int) Math.floor(box.maxZ)) >> 4;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                final Portal[] portals = snapshot.columns().get(ChunkPos.asLong(x, z));
                if (portals != null) {
                    for (final Portal portal : portals) {
                        if (!portal.isRemoved() && portal.getBoundingBox().intersects(box)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /**
     * The portal entities of {@code level} filed under the columns {@code box} spans, and those checked at every move:
     * candidates, which may not meet the box; a portal filed under several columns may come more than once.
     */
    public static void forEachCandidate(final Level level, final AABB box, final Consumer<Portal> consumer) {
        final Grid grid = GRIDS.get(level);
        if (grid == null) {
            return;
        }
        final Snapshot snapshot = grid.snapshot;
        for (final Portal portal : snapshot.everywhere()) {
            consumer.accept(portal);
        }
        if (snapshot.columns().isEmpty()) {
            return;
        }
        final int minX = ((int) Math.floor(box.minX)) >> 4;
        final int maxX = ((int) Math.floor(box.maxX)) >> 4;
        final int minZ = ((int) Math.floor(box.minZ)) >> 4;
        final int maxZ = ((int) Math.floor(box.maxZ)) >> 4;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                final Portal[] portals = snapshot.columns().get(ChunkPos.asLong(x, z));
                if (portals != null) {
                    for (final Portal portal : portals) {
                        consumer.accept(portal);
                    }
                }
            }
        }
    }

    /** The global portals of {@code level} (a dimension stack's floor and ceiling, huge portals); read only. */
    public static List<Portal> globals(final Level level) {
        if (level instanceof ServerLevel) {
            return GLOBALS.computeIfAbsent(level, key -> GlobalPortalStorage.get((ServerLevel) key)).data;
        }
        return GlobalPortalStorage.getGlobalPortals(level);
    }

    /** What a reader sees: replaced whole on every change, so readers on other threads never see one half made. */
    private record Snapshot(Long2ObjectMap<Portal[]> columns, Portal[] everywhere) {
    }

    private static final class Grid {
        /** Per portal, the columns it is filed under (empty: checked at every move); guarded by this grid. */
        private final Map<Portal, long[]> filed = new IdentityHashMap<>();
        private volatile Snapshot snapshot = new Snapshot(new Long2ObjectOpenHashMap<>(), NONE);

        synchronized void file(final Portal portal) {
            final long[] columns = columnsOf(portal.getBoundingBox().inflate(MARGIN));
            final long[] old = filed.get(portal);
            if (old != null && Arrays.equals(old, columns)) {
                return;
            }
            filed.put(portal, columns);
            rebuild();
        }

        synchronized void remove(final Portal portal) {
            if (filed.remove(portal) != null) {
                rebuild();
            }
        }

        private void rebuild() {
            final Long2ObjectOpenHashMap<List<Portal>> lists = new Long2ObjectOpenHashMap<>();
            final List<Portal> everywhere = new ArrayList<>();
            filed.forEach((portal, columns) -> {
                if (columns.length == 0) {
                    everywhere.add(portal);
                }
                for (final long column : columns) {
                    lists.computeIfAbsent(column, key -> new ArrayList<>(2)).add(portal);
                }
            });
            final Long2ObjectOpenHashMap<Portal[]> columns = new Long2ObjectOpenHashMap<>(lists.size());
            for (final Long2ObjectMap.Entry<List<Portal>> entry : lists.long2ObjectEntrySet()) {
                columns.put(entry.getLongKey(), entry.getValue().toArray(NONE));
            }
            snapshot = new Snapshot(columns, everywhere.toArray(NONE));
        }

        /** The columns {@code box} covers, or none when they are more than {@value #MAX_COLUMNS}. */
        private static long[] columnsOf(final AABB box) {
            final int minX = ((int) Math.floor(box.minX)) >> 4;
            final int maxX = ((int) Math.floor(box.maxX)) >> 4;
            final int minZ = ((int) Math.floor(box.minZ)) >> 4;
            final int maxZ = ((int) Math.floor(box.maxZ)) >> 4;
            final long count = (long) (maxX - minX + 1) * (maxZ - minZ + 1);
            if (count > MAX_COLUMNS || count <= 0) {
                return new long[0];
            }
            final long[] columns = new long[(int) count];
            int i = 0;
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    columns[i++] = ChunkPos.asLong(x, z);
                }
            }
            return columns;
        }
    }
}
