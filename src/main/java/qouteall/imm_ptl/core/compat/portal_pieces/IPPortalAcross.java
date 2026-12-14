/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.portal_pieces;

import com.mojang.logging.LogUtils;
import de.nick1st.imm_ptl.events.PortalDisposeEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.IPPortalLookup;
import qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortals;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalPlaceholderBlock;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The shared lookup for parts that connect across a portal (the public bridge API's base, `docs/lessons/api/parts-and-links.md`):
 * {@link #across} answers, for a block face that meets a portal block for block, the block past the portal and its face
 * towards the part; and every face asked about is watched, so when its answer changes (a portal lit, broken, moved or
 * resized, the far chunk loaded, a ship carrying either end moving) both ends get a neighbour update, their neighbouring
 * portal blocks' capabilities are invalidated, and clients get a block update. Nobody has to poll. Server side.
 */
public final class IPPortalAcross {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Every watched face is looked up again this often [ticks], as a backstop (far chunks loading). */
    private static final int RECHECK_TICKS = 20;
    /** A watched face nobody asked about for this long [ticks] is dropped. */
    private static final int FORGET_TICKS = 6000;

    /**
     * The other end of a face through a portal.
     *
     * @param side the far block's face towards the part: the one to ask capabilities on
     * @param shipInvolved whether a ship carries either side of the portal, or the near block is on a ship (the answer can
     *                     change every tick)
     */
    public record Across(Level level, BlockPos pos, Direction side, Portal through, boolean shipInvolved) {
        boolean sameEnd(@Nullable final Across other) {
            return other != null && this.level == other.level && this.pos.equals(other.pos) && this.side == other.side
                && this.through == other.through;
        }
    }

    private record Key(ResourceKey<Level> dimension, BlockPos pos, Direction side) {
    }

    private static final class Watch {
        @Nullable
        Across answer;
        long lastAsked;

        Watch(@Nullable final Across answer, final long lastAsked) {
            this.answer = answer;
            this.lastAsked = lastAsked;
        }
    }

    /** Server thread only. */
    private static final Map<Key, Watch> WATCHED = new HashMap<>();
    /** The watched faces by the far block they reach, for {@link #onInvalidated}. */
    private static final Map<GlobalPos, Set<Key>> BY_FAR_END = new HashMap<>();
    private static boolean invalidating;
    /** Watched faces whose far block changed, told at the next tick ({@link #onFarChanged}). */
    private static final Set<Key> CHANGED_FAR = new HashSet<>();
    private static boolean portalsChanged;
    @Nullable
    private static MinecraftServer server;

    private IPPortalAcross() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> tick(event.getServer()));
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, event -> {
            if (!event.getLevel().isClientSide() && event.getEntity() instanceof Portal && !WATCHED.isEmpty()) {
                portalsChanged = true;
            }
        });
        NeoForge.EVENT_BUS.addListener(PortalDisposeEvent.class, event -> {
            if (!event.portal.level().isClientSide() && !WATCHED.isEmpty()) {
                portalsChanged = true;
            }
        });
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> {
            WATCHED.clear();
            BY_FAR_END.clear();
            CHANGED_FAR.clear();
            server = null;
        });
    }

    /**
     * The block a part at {@code pos} meets on {@code side} through a portal, or null when that face meets no portal (or
     * meets it off the block grid, or the far block is itself a portal block: never through two portals). Watches the
     * face from now on (see the class).
     */
    @Nullable
    public static Across across(final ServerLevel level, final BlockPos pos, final Direction side) {
        server = level.getServer();
        final Key key = new Key(level.dimension(), pos.immutable(), side);
        final Watch watch = WATCHED.get(key);
        final long now = level.getServer().getTickCount();
        if (watch != null) {
            // the watch keeps the answer current (rechecks, portal events), so a repeated ask is a map read
            watch.lastAsked = now;
            return watch.answer;
        }
        final Across answer = lookUp(level, pos, side);
        WATCHED.put(key, new Watch(answer, now));
        index(key, null, answer);
        return answer;
    }

    @Nullable
    private static Across lookUp(final Level level, final BlockPos pos, final Direction side) {
        final IPPortalFrame frame = IPPortalFaces.SABLE ? IPPortalShipFrames.frameAt(level, pos) : null;
        final IPPortalFaces.Face face = IPPortalFaces.face(frame, pos, side);
        for (final Portal portal : IPPortalLookup.touching(level, face.search(), p -> p.isTeleportable() && !p.isRemoved())) {
            final IPPortalFaces.Opening opening = IPPortalFaces.opening(portal, frame, face, IPPortalFaces.FLUSH_GAP);
            if (opening == null) {
                continue;
            }
            final boolean ships = frame != null || IPShipPortals.isShipMounted(portal);
            final Across[] found = new Across[1];
            final Boolean hit = IPPortalFaces.far(opening, (farFrame, farPos, out, gap, plane) -> {
                // the first block past the plane, whatever it is; a portal block there would lead through a second portal
                if (opening.farLevel().getBlockState(farPos).getBlock() != PortalPlaceholderBlock.instance) {
                    found[0] = new Across(opening.farLevel(), farPos.immutable(), out.getOpposite(), portal, ships || farFrame != null);
                }
                return Boolean.TRUE;
            });
            if (hit != null) {
                return found[0];
            }
        }
        return null;
    }

    private static void tick(final MinecraftServer current) {
        if (WATCHED.isEmpty() || current != server) {
            CHANGED_FAR.clear();
            return;
        }
        if (!CHANGED_FAR.isEmpty()) {
            // a part is told of its far block as of its neighbour (a pipe connects or lets go); a tick later, so two
            // parts facing each other through the portal never tell each other within one update
            final List<Key> changed = List.copyOf(CHANGED_FAR);
            CHANGED_FAR.clear();
            for (final Key key : changed) {
                final ServerLevel level = current.getLevel(key.dimension());
                if (level != null && WATCHED.containsKey(key)) {
                    touch(level, key.pos(), key.side());
                }
            }
        }
        final long now = current.getTickCount();
        final boolean all = portalsChanged || now % RECHECK_TICKS == 0;
        portalsChanged = false;
        final List<Runnable> notices = new ArrayList<>();
        final Iterator<Map.Entry<Key, Watch>> entries = WATCHED.entrySet().iterator();
        while (entries.hasNext()) {
            final Map.Entry<Key, Watch> entry = entries.next();
            final Key key = entry.getKey();
            final Watch watch = entry.getValue();
            final ServerLevel level = current.getLevel(key.dimension());
            if (level == null || !level.isLoaded(key.pos()) || now - watch.lastAsked > FORGET_TICKS) {
                index(key, watch.answer, null);
                entries.remove();
                continue;
            }
            if (!all && (watch.answer == null || !watch.answer.shipInvolved())) {
                continue;
            }
            final Across answer = lookUp(level, key.pos(), key.side());
            if (answer == null ? watch.answer != null : !answer.sameEnd(watch.answer)) {
                final Across old = watch.answer;
                watch.answer = answer;
                index(key, old, answer);
                notices.add(() -> notice(level, key.pos(), key.side(), old, answer));
            }
        }
        // after the walk: a notice makes mods ask again, which changes the map
        notices.forEach(Runnable::run);
    }

    /** The answer for a watched face changed: tell both ends (old and new) and the portal blocks between. */
    private static void notice(final ServerLevel level, final BlockPos pos, final Direction side, @Nullable final Across old,
                               @Nullable final Across now) {
        LOGGER.debug("[IPPieces] {} {} {}: {} -> {}", level.dimension().location(), pos.toShortString(), side,
            describe(old), describe(now));
        touch(level, pos, side);
        if (old != null) {
            touch(old.level(), old.pos(), old.side());
        }
        if (now != null && !now.sameEnd(old)) {
            touch(now.level(), now.pos(), now.side());
        }
    }

    /**
     * A neighbour update to {@code pos} from its neighbour on {@code side} (its shape, then neighborChanged, as a block
     * placed there gives), that neighbour's capabilities invalidated.
     */
    static void touch(final Level level, final BlockPos pos, final Direction side) {
        if (!level.isLoaded(pos)) {
            return;
        }
        final BlockPos neighbour = pos.relative(side);
        final BlockState neighbourState = level.getBlockState(neighbour);
        final BlockState before = level.getBlockState(pos);
        if (!before.isAir()) {
            Block.updateOrDestroy(before,
                before.updateShape(side, neighbourState, level, pos, neighbour), level, pos, 3);
        }
        final BlockState state = level.getBlockState(pos);
        level.neighborChanged(pos, neighbourState.getBlock(), neighbour);
        level.invalidateCapabilities(neighbour);
        level.invalidateCapabilities(pos);
        level.sendBlockUpdated(pos, state, state, 3);
    }

    private static void index(final Key key, @Nullable final Across old, @Nullable final Across now) {
        if (old != null) {
            final GlobalPos far = farEnd(old);
            final Set<Key> faces = BY_FAR_END.get(far);
            if (faces != null && faces.remove(key) && faces.isEmpty()) {
                BY_FAR_END.remove(far);
            }
        }
        if (now != null) {
            BY_FAR_END.computeIfAbsent(farEnd(now), k -> new HashSet<>()).add(key);
        }
    }

    private static GlobalPos farEnd(final Across across) {
        return GlobalPos.of(across.level().dimension(), across.pos());
    }

    /**
     * NeoForge invalidated the capabilities at {@code pos} (a block entity there removed or replaced, a mod's own call):
     * the portal blocks whose faces reach it pass that on, so caches of what they lent out are dropped too. Server thread.
     */
    public static void onInvalidated(final ServerLevel level, final BlockPos pos) {
        if (BY_FAR_END.isEmpty() || invalidating) {
            return;
        }
        final Set<Key> faces = BY_FAR_END.get(GlobalPos.of(level.dimension(), pos));
        if (faces == null) {
            return;
        }
        invalidateNear(List.copyOf(faces));
    }

    /** The same for a whole chunk (loaded or unloaded). */
    public static void onInvalidated(final ServerLevel level, final ChunkPos chunk) {
        if (BY_FAR_END.isEmpty() || invalidating) {
            return;
        }
        final List<Key> faces = new ArrayList<>();
        BY_FAR_END.forEach((far, keys) -> {
            if (far.dimension() == level.dimension() && SectionPos.blockToSectionCoord(far.pos().getX()) == chunk.x
                && SectionPos.blockToSectionCoord(far.pos().getZ()) == chunk.z) {
                faces.addAll(keys);
            }
        });
        invalidateNear(faces);
    }

    /**
     * The block at {@code pos} changed (a portal block next to it had its shape updated): the parts whose faces reach it
     * are told at the next tick ({@link #touch}), as of a block placed or broken beside them. Server thread.
     */
    public static void onFarChanged(final ServerLevel level, final BlockPos pos) {
        if (BY_FAR_END.isEmpty()) {
            return;
        }
        final Set<Key> faces = BY_FAR_END.get(GlobalPos.of(level.dimension(), pos));
        if (faces != null) {
            CHANGED_FAR.addAll(faces);
        }
    }

    /** Whether any watched face has a far end: else no block change can concern one. */
    public static boolean watchesAny() {
        return !BY_FAR_END.isEmpty();
    }

    private static void invalidateNear(final List<Key> faces) {
        final MinecraftServer current = server;
        if (current == null || faces.isEmpty()) {
            return;
        }
        invalidating = true;
        try {
            for (final Key face : faces) {
                final ServerLevel near = current.getLevel(face.dimension());
                if (near != null) {
                    near.invalidateCapabilities(face.pos().relative(face.side()));
                }
            }
        } finally {
            invalidating = false;
        }
    }

    /** {@code across} in a log line or a command's reply. */
    static String describe(@Nullable final Across across) {
        return across == null ? "nothing" : across.level().dimension().location() + " " + across.pos().toShortString() + " "
            + across.side() + " through " + across.through().getUUID() + (across.shipInvolved() ? " (ship)" : "");
    }

    /** For the test command: the watched faces. */
    static List<String> watched() {
        final List<String> lines = new ArrayList<>();
        WATCHED.forEach((key, watch) -> lines.add(key.dimension().location() + " " + key.pos().toShortString() + " " + key.side()
            + ": " + describe(watch.answer)));
        return lines;
    }
}
