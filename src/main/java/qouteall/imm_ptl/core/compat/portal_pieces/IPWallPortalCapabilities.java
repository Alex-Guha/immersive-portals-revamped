/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.portal_pieces;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import it.unimi.dsi.fastutil.longs.Long2ByteMaps;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.IPPortalLookup;
import qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortals;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Capabilities through a portal laid flush on a block face (the portal wand's and portal guns' portals on walls and
 * floors, a hundredth or a thousandth of a block off the blocks): a flush opening, as a dimension stack's plane is
 * ({@link IPStackPlaneCapabilities}), with no portal block to lend them ({@link IPPortalCapabilities}). A part in front
 * of such a portal asks for its neighbour's capability at the block the portal lies on; that lookup, on the face the
 * portal covers, is answered with the capability of the block across the portal instead
 * ({@code MixinBlockCapability_FlushOpenings}). The block the portal lies on keeps its own capabilities on its other
 * faces.
 * <p>
 * Every capability lookup in the game passes the hook, so the faces covered are kept in an index per level, worked out
 * again only when a portal appears, moves, changes or goes ({@link #tick}); a lookup reads it without locking (an
 * immutable map swapped whole). When the covered faces change, the parts in front of them get a neighbour update and
 * the covered blocks' capabilities are invalidated, so mods that cache their neighbours ask again. Server only.
 */
public final class IPWallPortalCapabilities {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** A portal covering more block faces than this is left out (a lookup index for it would be too large). */
    private static final int MAX_FACES = 1 << 16;

    /** What decides the faces a portal covers. */
    private record Stamp(Vec3 origin, Vec3 axisW, Vec3 axisH, double width, double height, double scale, Object shape,
                         ResourceKey<Level> dest, boolean teleportable, boolean shipMounted) {
        static Stamp of(final Portal portal) {
            return new Stamp(portal.getOriginPos(), portal.getAxisW(), portal.getAxisH(), portal.getWidth(), portal.getHeight(),
                portal.getScale(), portal.getPortalShape(), portal.getDestDim(), portal.isTeleportable(), IPShipPortals.isShipMounted(portal));
        }
    }

    /** One level's portals, server thread only. */
    private static final class LevelPortals {
        final Map<Portal, Stamp> stamps = new IdentityHashMap<>();
        final Map<Portal, Long2ByteMap> faces = new IdentityHashMap<>();
        final List<Portal> joined = new ArrayList<>();
    }

    /** Server thread only. A level's entry goes when it unloads. */
    private static final Map<ServerLevel, LevelPortals> PORTALS = new IdentityHashMap<>();
    /**
     * Each level's covered faces: the block a portal lies on, and a bit per face it covers ({@code 1 << side}). Written
     * on the server thread, read on any; a level's entry goes when it unloads.
     */
    private static final Map<ServerLevel, Long2ByteMap> COVERED = new ConcurrentHashMap<>();
    /** Whether any level has a covered face: the hook's first test. */
    private static volatile boolean any;

    private IPWallPortalCapabilities() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, event -> {
            if (event.getLevel() instanceof final ServerLevel level && event.getEntity() instanceof final Portal portal && !portal.getIsGlobal()) {
                PORTALS.computeIfAbsent(level, l -> new LevelPortals()).joined.add(portal);
            }
        });
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> tick(event.getServer()));
        // a dimension a mod removes while the server runs is not held on to
        NeoForge.EVENT_BUS.addListener(LevelEvent.Unload.class, event -> {
            if (event.getLevel() instanceof final ServerLevel level) {
                PORTALS.remove(level);
                COVERED.remove(level);
                any = !COVERED.isEmpty();
            }
        });
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> {
            PORTALS.clear();
            COVERED.clear();
            any = false;
        });
    }

    /**
     * The answer for a lookup of {@code capability} at {@code pos} with {@code context}, or {@link IPPortalCapabilities#PASS}
     * to leave it to NeoForge: {@code pos} is a block a portal lies on, asked on the face the portal covers.
     */
    public static @Nullable Object lookUp(final BlockCapability<?, ?> capability, final Level level, final BlockPos pos,
                                          final @Nullable Object context) {
        if (!any || !(context instanceof final Direction side) || !(level instanceof final ServerLevel serverLevel)) {
            return IPPortalCapabilities.PASS;
        }
        final Long2ByteMap covered = COVERED.get(serverLevel);
        if (covered == null || (covered.get(pos.asLong()) & 1 << side.get3DDataValue()) == 0
            || !IPPortalCapabilities.passesThroughPortals(capability)) {
            return IPPortalCapabilities.PASS;
        }
        return IPPortalCapabilities.throughOpening(capability, serverLevel, pos.relative(side), side.getOpposite());
    }

    private static void tick(final MinecraftServer server) {
        // copies: a notice can make a portal join (a mod's block spawning one), which adds to these
        for (final Map.Entry<ServerLevel, LevelPortals> entry : List.copyOf(PORTALS.entrySet())) {
            final ServerLevel level = entry.getKey();
            final LevelPortals portals = entry.getValue();
            boolean changed = false;
            final List<Portal> joined = List.copyOf(portals.joined);
            portals.joined.clear();
            for (final Portal portal : joined) {
                if (!portals.stamps.containsKey(portal)) {
                    portals.stamps.put(portal, null); // worked out below, with the rest
                }
            }
            final Iterator<Map.Entry<Portal, Stamp>> it = portals.stamps.entrySet().iterator();
            while (it.hasNext()) {
                final Map.Entry<Portal, Stamp> stamped = it.next();
                final Portal portal = stamped.getKey();
                if (portal.isRemoved()) {
                    it.remove();
                    changed |= portals.faces.remove(portal) != null;
                    continue;
                }
                final Stamp now = Stamp.of(portal);
                if (now.equals(stamped.getValue())) {
                    continue;
                }
                stamped.setValue(now);
                final Long2ByteMap faces = facesOf(portal);
                final Long2ByteMap before = faces.isEmpty() ? portals.faces.remove(portal) : portals.faces.put(portal, faces);
                changed |= !faces.equals(before == null ? Long2ByteMaps.EMPTY_MAP : before);
            }
            if (changed) {
                rebuild(level, portals);
            }
        }
    }

    /** The level's covered faces put together again from its portals', and the faces that changed told. */
    private static void rebuild(final ServerLevel level, final LevelPortals portals) {
        final Long2ByteOpenHashMap all = new Long2ByteOpenHashMap();
        for (final Long2ByteMap faces : portals.faces.values()) {
            for (final Long2ByteMap.Entry face : faces.long2ByteEntrySet()) {
                all.put(face.getLongKey(), (byte) (all.get(face.getLongKey()) | face.getByteValue()));
            }
        }
        final Long2ByteMap before = COVERED.getOrDefault(level, Long2ByteMaps.EMPTY_MAP);
        final Long2ByteMap now = all.isEmpty() ? Long2ByteMaps.EMPTY_MAP : Long2ByteMaps.unmodifiable(all);
        if (now.isEmpty()) {
            COVERED.remove(level);
        } else {
            COVERED.put(level, now);
        }
        any = !COVERED.isEmpty();
        final List<Long> keys = new ArrayList<>();
        before.keySet().forEach(keys::add);
        now.keySet().forEach(key -> {
            if (!before.containsKey(key)) {
                keys.add(key);
            }
        });
        int told = 0;
        for (final long key : keys) {
            final int bits = (before.get(key) ^ now.get(key)) & 0x3f;
            if (bits == 0) {
                continue;
            }
            final BlockPos block = BlockPos.of(key);
            for (final Direction side : Direction.values()) {
                if ((bits & 1 << side.get3DDataValue()) != 0) {
                    // the part in front, told of its neighbour as when a block is placed there
                    IPPortalAcross.touch(level, block.relative(side), side.getOpposite());
                    told++;
                }
            }
        }
        if (told == 0) {
            return;
        }
        LOGGER.info("[IPPieces] {}: {} block faces covered by portals laid on blocks ({} changed)", level.dimension().location(),
            now.size(), told);
    }

    /**
     * Where {@code portal} lies flush on blocks: its front, its plane along that axis, and the blocks it lies on along it.
     */
    private record Flush(Direction front, double plane, int behind) {
    }

    /**
     * {@code portal}'s plane lies on a block boundary or less than {@link IPPortalFaces#FLUSH_GAP} in front of it, facing
     * along an axis, one block to one block, not on a ship and not global (a dimension stack's planes are
     * {@link IPStackPlaneCapabilities}'): where, or null.
     */
    private static @Nullable Flush flush(final Portal portal) {
        if (!portal.isTeleportable() || portal.getIsGlobal() || IPShipPortals.isShipMounted(portal) || !IPPortalFaces.blockForBlock(portal, 1.0)) {
            return null;
        }
        final Direction front = IPPortalFaces.axisFacing(portal.getNormal());
        if (front == null) {
            return null;
        }
        final int step = front.getAxisDirection().getStep();
        final double plane = portal.getOriginPos().get(front.getAxis());
        // the block boundary just behind the plane
        final double boundary = step > 0 ? Math.floor(plane + IPPortalFaces.PLANE_EPSILON) : Math.ceil(plane - IPPortalFaces.PLANE_EPSILON);
        if ((plane - boundary) * step >= IPPortalFaces.FLUSH_GAP) {
            return null;
        }
        return new Flush(front, plane, (int) boundary - (step > 0 ? 1 : 0));
    }

    /** Whether {@code portal} lies flush on {@code block}'s face {@code side}, over that face's centre. Server and client. */
    public static boolean covers(final Portal portal, final BlockPos block, final Direction side) {
        final Flush flush = flush(portal);
        return flush != null && flush.front() == side && block.get(side.getAxis()) == flush.behind()
            && overFace(portal, block, flush);
    }

    /** Whether a portal lies flush on {@code block}'s face {@code side} in {@code level}. Server and client. */
    public static boolean coveredAt(final Level level, final BlockPos block, final Direction side) {
        final Vec3 centre = Vec3.atCenterOf(block).add(Vec3.atLowerCornerOf(side.getNormal()).scale(0.5));
        for (final Portal portal : IPPortalLookup.touching(level, AABB.ofSize(centre, 0.2, 0.2, 0.2),
            p -> p.isTeleportable() && !p.isRemoved())) {
            if (covers(portal, block, side)) {
                return true;
            }
        }
        return false;
    }

    /** The face's centre, on the plane, is inside the opening (a round portal covers only the faces it reaches). */
    private static boolean overFace(final Portal portal, final BlockPos block, final Flush flush) {
        final Vec3 centre = Vec3.atCenterOf(block).with(flush.front().getAxis(), flush.plane());
        return portal.getPortalShape().isBoxInPortalProjection(portal.getThisSideState(), AABB.ofSize(centre, 0.1, 0.1, 0.1));
    }

    /** The block faces {@code portal} covers ({@link #flush}). */
    private static Long2ByteMap facesOf(final Portal portal) {
        final Flush flush = flush(portal);
        if (flush == null) {
            return Long2ByteMaps.EMPTY_MAP;
        }
        final Direction.Axis axis = flush.front().getAxis();
        final AABB box = portal.getBoundingBox();
        final Direction.Axis[] across = axis == Direction.Axis.X ? new Direction.Axis[]{Direction.Axis.Y, Direction.Axis.Z}
            : axis == Direction.Axis.Y ? new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Z} : new Direction.Axis[]{Direction.Axis.X, Direction.Axis.Y};
        final int uMin = (int) Math.floor(box.min(across[0])), uMax = (int) Math.ceil(box.max(across[0]));
        final int vMin = (int) Math.floor(box.min(across[1])), vMax = (int) Math.ceil(box.max(across[1]));
        if ((long) (uMax - uMin) * (vMax - vMin) > MAX_FACES) {
            LOGGER.info("[IPPieces] portal {} lies on blocks but covers over {} block faces: parts don't connect through it", portal.getUUID(), MAX_FACES);
            return Long2ByteMaps.EMPTY_MAP;
        }
        final Long2ByteOpenHashMap faces = new Long2ByteOpenHashMap();
        final byte bit = (byte) (1 << flush.front().get3DDataValue());
        for (int u = uMin; u < uMax; u++) {
            for (int v = vMin; v < vMax; v++) {
                final BlockPos block = at(axis, flush.behind(), across, u, v);
                if (overFace(portal, block, flush)) {
                    faces.put(block.asLong(), bit);
                }
            }
        }
        return faces;
    }

    private static BlockPos at(final Direction.Axis axis, final int along, final Direction.Axis[] across, final int u, final int v) {
        final int[] xyz = new int[3];
        xyz[axis.ordinal()] = along;
        xyz[across[0].ordinal()] = u;
        xyz[across[1].ordinal()] = v;
        return new BlockPos(xyz[0], xyz[1], xyz[2]);
    }
}
