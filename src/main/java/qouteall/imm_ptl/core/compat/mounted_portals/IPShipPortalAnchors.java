/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mounted_portals;

import qouteall.imm_ptl.core.collision.IPPortalIndex;
import qouteall.imm_ptl.core.compat.IPRevampedIds;
import qouteall.imm_ptl.core.compat.sable_straddle.IPShipScale;
import com.mojang.logging.LogUtils;
import de.nick1st.imm_ptl.events.ServerPortalTickEvent;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.platform.SableEventPlatform;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import qouteall.imm_ptl.core.portal.PortalPlaceholderBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.sable_integration.IPPymCompat;
import qouteall.imm_ptl.core.compat.sable_integration.IPSableCompatHelper;
import qouteall.imm_ptl.core.platform_specific.IPConfig;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalExtension;
import qouteall.imm_ptl.core.portal.PortalManipulation;
import qouteall.imm_ptl.core.portal.animation.DeltaUnilateralPortalState;
import qouteall.imm_ptl.core.portal.animation.PortalAnimation;
import qouteall.imm_ptl.core.portal.animation.UnilateralPortalState;
import qouteall.imm_ptl.core.portal.nether_portal.BlockPortalShape;
import qouteall.imm_ptl.core.portal.nether_portal.BreakablePortalEntity;
import qouteall.q_misc_util.MiscHelper;
import qouteall.q_misc_util.my_util.DQuaternion;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Server side of ship-mounted portals (docs/lessons/ship-mounted-portals.md): anchoring a portal to its carrier
 * ship, capture on assembly, restore on disassembly, and shattering.
 * <p>
 * A ship-mounted portal is an ordinary IP breakable portal cluster (two faces on each side) whose ship-side holder has
 * an {@link IPShipPortalDriver}. Its frame and portal blocks are in the carrier's plot, so the holders' block shape is
 * in plot coordinates while the entities are in the world, at the carrier's pose. The fixed side is untouched.
 * <p>
 * Custom portals (IP's portal wand, {@code /portal} commands; docs/lessons/ship-mounted-portals.md) are mounted the same way,
 * on any plain portal cluster, but have no frame: they belong to the blocks they touch ({@link #support}), are never
 * judged by their blocks, and are removed with the same effects wherever a nether portal shatters. Their other side
 * may be in the carrier's own dimension.
 * <p>
 * Both ends of a cluster may be on ships, one ship or two (docs/lessons/ship-mounted-portals.md): the holder then has a
 * second driver on the other side of its animation, for the far end's ship, and its other-side reference state is the
 * far end in that ship's plot. Each end is mounted, carried and detached on its own ({@link End}); a holder may keep
 * only its other-side driver when its own end leaves its ship.
 * <p>
 * Shattering reaches the portals of a cluster that are loaded, on a loaded ship or none. The rest finish when they can
 * ({@link IPShipPortalBrokenLinks}): nobody can see or use an end that is not loaded, so nothing loads it for this.
 */
public final class IPShipPortalAnchors {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** A carrier absent this long while its portal ticks is gone (Sable loads a ship with the chunks around it). */
    private static final int MISSING_CARRIER_TICKS = 600;
    /** The chunks around a ship's last position that must tick before it counts as missing (the ship may be longer). */
    private static final int MISSING_CHECK_CHUNKS = 2;
    private static final int INTEGRITY_INTERVAL = 10;
    /** Frame checks in a row that must miss a fixed far end before it counts as gone (its chunk may only just be loaded). */
    private static final int FAR_END_GONE_CHECKS = 3;

    /** Loaded holders (portals carrying a driver on either side of their animation), by portal UUID. */
    private static final Map<UUID, Portal> HOLDERS = new HashMap<>();
    /** Holders whose entity ticked this server tick. */
    private static final Set<UUID> TICKED = new HashSet<>();
    /** Holder UUID -> consecutive ticks one of its carriers was missing. */
    private static final Map<UUID, Integer> MISSING = new HashMap<>();
    /** Carriers Sable removed this server session and has not added again (Create: Pocket Sized keeps a packed ship's UUID). */
    private static final Set<UUID> REMOVED_CARRIERS = new HashSet<>();
    /**
     * Carriers Sable removed from a level since the last tick. A ship handed off through a portal is removed from the
     * level it leaves too ({@code REMOVED}) and loaded in the other: only one no level has by then is gone.
     */
    private static final Set<UUID> MAYBE_REMOVED = new HashSet<>();
    /** Mounts to shatter at the end of the tick (never from inside their own tick), with the reason. */
    private static final Map<Portal, String> TO_SHATTER = new LinkedHashMap<>();
    /** Portals of mounted clusters destroyed since the last tick other than by shattering, with their cluster's holder (null: not loaded). */
    private static final Map<Portal, Portal> LOST = new LinkedHashMap<>();
    /** Holder UUID -> frame checks in a row that found its fixed far end gone. */
    private static final Map<UUID, Integer> FAR_END_GONE = new HashMap<>();
    /** True while this class breaks portals itself: their removal is no loss to handle. */
    private static boolean breaking;

    private IPShipPortalAnchors() {
    }

    public static void init() {
        IPShipPortalDriver.init();
        NeoForge.EVENT_BUS.addListener(ServerPortalTickEvent.class, event -> onHolderTick(event.portal));
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, event -> {
            if (!event.getLevel().isClientSide() && event.getEntity() instanceof final Portal portal
                && isHolder(portal)) {
                HOLDERS.put(portal.getUUID(), portal);
            }
        });
        NeoForge.EVENT_BUS.addListener(EntityLeaveLevelEvent.class, event -> {
            if (!event.getLevel().isClientSide() && event.getEntity() instanceof final Portal portal) {
                HOLDERS.remove(portal.getUUID());
                FAR_END_GONE.remove(portal.getUUID());
                noteLost(portal);
            }
        });
        SableEventPlatform.INSTANCE.onSubLevelContainerReady((level, container) -> {
            if (level instanceof ServerLevel) {
                container.addObserver(new SubLevelObserver() {
                    @Override
                    public void onSubLevelAdded(final SubLevel subLevel) {
                        if (REMOVED_CARRIERS.remove(subLevel.getUniqueId())) {
                            LOGGER.info("[IPShipPortal] ship {} is back after its removal: portals may be mounted on it again",
                                    subLevel.getUniqueId());
                        }
                    }

                    @Override
                    public void onSubLevelRemoved(final SubLevel subLevel, final SubLevelRemovalReason reason) {
                        if (reason == SubLevelRemovalReason.REMOVED) {
                            onCarrierRemoved(subLevel.getUniqueId());
                        }
                    }
                });
            }
        });
    }

    public static void clearState() {
        HOLDERS.clear();
        TICKED.clear();
        MISSING.clear();
        REMOVED_CARRIERS.clear();
        MAYBE_REMOVED.clear();
        TO_SHATTER.clear();
        LOST.clear();
        FAR_END_GONE.clear();
    }

    /** End of a server tick: moves mounted portals whose holder did not tick, shatters what was scheduled. */
    public static void tick(final MinecraftServer server) {
        finishBrokenLinks(server);
        handleLost();
        tickUntickedHolders(server);
        if (!MAYBE_REMOVED.isEmpty()) {
            for (final UUID carrierId : new ArrayList<>(MAYBE_REMOVED)) {
                if (!loadedAnywhere(server, carrierId)) {
                    REMOVED_CARRIERS.add(carrierId);
                    for (final Portal holder : new ArrayList<>(HOLDERS.values())) {
                        if (carries(holder, carrierId)) {
                            scheduleShatter(holder, "its ship was removed");
                        }
                    }
                }
            }
            MAYBE_REMOVED.clear();
        }
        if (TO_SHATTER.isEmpty()) {
            return;
        }
        final List<Map.Entry<Portal, String>> due = new ArrayList<>(TO_SHATTER.entrySet());
        TO_SHATTER.clear();
        for (final Map.Entry<Portal, String> entry : due) {
            try {
                shatterNow(entry.getKey(), entry.getValue());
            } catch (final RuntimeException e) {
                LOGGER.warn("[IPShipPortal] shattering {} failed", entry.getKey(), e);
            }
        }
    }

    // ---- queries ----

    /** The driver of {@code portal}'s own end (this side of its animation), or null. */
    @Nullable
    public static IPShipPortalDriver driverOf(final Portal portal) {
        return IPShipPortals.mountOf(portal) instanceof final IPShipPortalDriver driver ? driver : null;
    }

    /** The driver on {@code holder}'s own end ({@code thisSide}) or on its far end, or null. */
    @Nullable
    static IPShipPortalDriver driverOf(final Portal holder, final boolean thisSide) {
        return thisSide ? driverOf(holder)
                : IPShipPortals.otherSideMountOf(holder) instanceof final IPShipPortalDriver driver ? driver : null;
    }

    /** True for a portal that holds a ship-mounted cluster's animation (a driver on either side). */
    static boolean isHolder(final Portal portal) {
        return driverOf(portal, true) != null || driverOf(portal, false) != null;
    }

    /** True when either end of {@code holder}'s cluster is mounted on {@code carrierId}. */
    private static boolean carries(final Portal holder, final UUID carrierId) {
        for (final boolean thisSide : SIDES) {
            final IPShipPortalDriver driver = driverOf(holder, thisSide);
            if (driver != null && driver.carrier.equals(carrierId)) {
                return true;
            }
        }
        return false;
    }

    private static final boolean[] SIDES = {true, false};

    /** Also true for a portal framed on a ship while its cluster's holder, at the other end, is not loaded. */
    public static boolean isShipMounted(final Portal portal) {
        return IPShipPortals.isShipMounted(portal) || plotAnchor(portal) != null;
    }

    /**
     * True for the portals of a cluster mounted on {@code ship} that are in its level: a carrier never goes through its
     * own portal, at either end. While the holder, at the other end, is not loaded, the frame says whose portal it is
     * (a portal without a frame is then not known to be carried).
     */
    public static boolean isCarriedBy(final Portal portal, final SubLevel ship) {
        if (portal.level() != ship.getLevel()) {
            return false;
        }
        final Portal holder = holderOf(portal);
        if (holder != null) {
            return carries(holder, ship.getUniqueId());
        }
        final BlockPos anchor = plotAnchor(portal);
        return anchor != null && Sable.HELPER.getContaining(portal.level(), anchor) == ship;
    }

    /** The holder of {@code portal}'s cluster, also one destroyed this tick whose mount is not dealt with yet, or null. */
    @Nullable
    private static Portal holderOf(final Portal portal) {
        final Portal holder = portal.getAnimationHolder();
        if (holder != null || LOST.isEmpty()) {
            return holder;
        }
        for (final Portal lost : LOST.keySet()) {
            if (isHolder(lost) && clusterIds(lost).contains(portal.getUUID())) {
                return lost;
            }
        }
        return null;
    }

    /** A block of {@code portal}'s frame shape when it is in a ship's plot, or null (no frame, or one in the world). */
    @Nullable
    private static BlockPos plotAnchor(final Portal portal) {
        return portal instanceof final BreakablePortalEntity breakable && breakable.blockPortalShape != null
                && IPSableCompatHelper.isPlotSpacePosition(breakable.blockPortalShape.anchor.getX(), breakable.blockPortalShape.anchor.getZ())
                ? breakable.blockPortalShape.anchor : null;
    }

    /** @return the ships carrying {@code portal}'s cluster, at either end, loaded or not; empty for a portal not mounted */
    public static Set<UUID> carriersOf(final Portal portal) {
        final Portal holder = holderOf(portal);
        if (holder == null) {
            return Set.of();
        }
        final Set<UUID> carriers = new HashSet<>(2);
        for (final boolean thisSide : SIDES) {
            final IPShipPortalDriver driver = driverOf(holder, thisSide);
            if (driver != null) {
                carriers.add(driver.carrier);
            }
        }
        return carriers;
    }

    /**
     * The carriers of a ship-mounted portal, as a straddle session needs them: {@code source} carries the portal's own
     * side (it moves; a ship goes from that carrier's world through it), {@code destination} its far side (the
     * destination moves with it). Either is null for a side fixed in the world, never both; both may be one ship.
     */
    public record Mount(@Nullable ServerSubLevel source, @Nullable ServerSubLevel destination) {
    }

    /** @return the carriers of {@code portal}'s cluster, all of them loaded on this server, or null */
    @Nullable
    public static Mount mountFor(final Portal portal) {
        final Portal holder = holderOf(portal);
        if (holder == null) {
            return null;
        }
        final boolean holderSide = isHolderSide(portal, holder);
        final IPShipPortalDriver own = driverOf(holder, holderSide);
        final IPShipPortalDriver far = driverOf(holder, !holderSide);
        final ServerSubLevel source = loadedCarrier(own);
        final ServerSubLevel destination = loadedCarrier(far);
        if ((own == null && far == null) || (own != null && source == null) || (far != null && destination == null)) {
            return null;
        }
        return new Mount(source, destination);
    }

    @Nullable
    private static ServerSubLevel loadedCarrier(@Nullable final IPShipPortalDriver driver) {
        final ServerLevel level = driver == null ? null : MiscHelper.getServer().getLevel(driver.dimension);
        final SubLevelContainer container = level == null ? null : SubLevelContainer.getContainer(level);
        return container != null && container.getSubLevel(driver.carrier) instanceof final ServerSubLevel carrier
                && !carrier.isRemoved() ? carrier : null;
    }

    /**
     * Whether {@code portal} is on the holder's own end of the cluster whose holder is {@code holder}: the holder and
     * its flipped portal (the reverse and parallel portals are the far end). Not by level: with both ends in one
     * dimension all four are in one level.
     */
    static boolean isHolderSide(final Portal portal, final Portal holder) {
        return IPShipPortals.isOnHolderSide(portal, holder);
    }

    /** True when the end of its cluster that {@code portal} is on is mounted on a ship. */
    static boolean isEndMounted(final Portal portal) {
        final Portal holder = portal.getAnimationHolder();
        return holder != null && driverOf(holder, isHolderSide(portal, holder)) != null;
    }

    /**
     * One end of a mounted cluster, in its holder's terms: the holder's own side ({@code thisSide}) or its other side.
     * Its plot state is the holder's reference state on that side, its world state the holder's state on that side.
     */
    private record End(Portal holder, boolean thisSide) {
        @Nullable
        IPShipPortalDriver driver() {
            return driverOf(this.holder, this.thisSide);
        }

        @Nullable
        UnilateralPortalState plotState() {
            return this.thisSide ? this.holder.animation.thisSideReferenceState : this.holder.animation.otherSideReferenceState;
        }

        UnilateralPortalState worldState() {
            return this.thisSide ? this.holder.getThisSideState() : this.holder.getOtherSideState();
        }

        /** A portal on this end (the holder, or its reverse portal if loaded). */
        @Nullable
        Portal face() {
            return this.thisSide ? this.holder : PortalExtension.get(this.holder).reversePortal;
        }
    }

    // ---- anchoring ----

    /**
     * Makes {@code holder} (a ship-side portal of a bound cluster) follow {@code carrierId}. {@code plotState} is its state
     * in the carrier's plot; {@code currentDelta} is the delta that gives its current world state, kept until the
     * driver first sees the carrier.
     */
    public static void attach(final Portal holder, final UUID carrierId, final UnilateralPortalState plotState,
                              final DeltaUnilateralPortalState currentDelta) {
        attach(holder, true, carrierId, plotState, currentDelta);
    }

    /**
     * Mounts one end of {@code holder}'s cluster on {@code carrierId}: its own end ({@code thisSide}) or its far end
     * (the other side of its animation). {@code plotState} is that side of the holder in the carrier's plot;
     * {@code currentDelta} the delta that gives its current world state.
     */
    static void attach(final Portal holder, final boolean thisSide, final UUID carrierId, final UnilateralPortalState plotState,
                       final DeltaUnilateralPortalState currentDelta) {
        final IPShipPortalDriver driver = new IPShipPortalDriver(thisSide ? holder.level().dimension() : holder.getDestDim(),
                carrierId, plotState.position(),
                currentDelta.offset() == null ? Vec3.ZERO : currentDelta.offset(),
                currentDelta.rotation() == null ? DQuaternion.identity : currentDelta.rotation(),
                currentDelta.sizeScaling() == null ? 1.0 : currentDelta.sizeScaling().x);
        final PortalAnimation animation = holder.animation;
        // a side without a driver of its own has no reference state: IP takes it from the portal's current state
        if (thisSide) {
            animation.thisSideAnimations.removeIf(d -> d instanceof IPShipPortalDriver);
            animation.thisSideAnimations.add(driver);
            animation.thisSideReferenceState = plotState;
            if (driverOf(holder, false) == null) {
                animation.otherSideReferenceState = null;
            }
        } else {
            animation.otherSideAnimations.removeIf(d -> d instanceof IPShipPortalDriver);
            animation.otherSideAnimations.add(driver);
            animation.otherSideReferenceState = plotState;
            if (driverOf(holder, true) == null) {
                animation.thisSideReferenceState = null;
            }
        }
        PortalExtension.forClusterPortals(holder, p -> p.animation.defaultAnimation.durationTicks = 0);
        PortalExtension.forClusterPortals(holder, Portal::reloadAndSyncToClientNextTick);
        HOLDERS.put(holder.getUUID(), holder);
        MISSING.remove(holder.getUUID());
        LOGGER.info("[IPShipPortal] {} mounted on ship {} at {} (plot {})", holder, carrierId,
                thisSide ? "its own end" : "its far end", plotState.position());
    }

    /**
     * Ends the anchoring of one end of {@code holder}'s cluster: that end stays at {@code worldState} (the holder's
     * state on that side), with its frame's shape {@code worldShape} (null for a custom portal, which has none). The
     * other end stays mounted if it is; otherwise the cluster is a static pair again.
     */
    static void detach(final Portal holder, final boolean thisSide, final UnilateralPortalState worldState,
                               @Nullable final BlockPortalShape worldShape, final String why) {
        final PortalAnimation animation = holder.animation;
        if (thisSide) {
            animation.thisSideAnimations.removeIf(d -> d instanceof IPShipPortalDriver);
            animation.thisSideReferenceState = null;
            holder.setThisSideState(worldState);
            if (holder instanceof final BreakablePortalEntity breakable && worldShape != null) {
                setShipSideShape(breakable, worldShape);
            }
        } else {
            animation.otherSideAnimations.removeIf(d -> d instanceof IPShipPortalDriver);
            animation.otherSideReferenceState = null;
            holder.setPortalState(UnilateralPortalState.combine(holder.getThisSideState(), worldState));
            if (PortalExtension.get(holder).reversePortal instanceof final BreakablePortalEntity reverse && worldShape != null) {
                setShipSideShape(reverse, worldShape);
            }
        }
        if (!isHolder(holder)) {
            animation.thisSideReferenceState = null;
            animation.otherSideReferenceState = null;
            HOLDERS.remove(holder.getUUID());
            MISSING.remove(holder.getUUID());
        }
        holder.reloadPortal();
        // reloadPortal moves only the cluster's portals that are loaded; any other keeps its last state on the ship
        // until IP links it again, which moves nothing ({@link #rectifyWhenLinked})
        final PortalExtension links = PortalExtension.get(holder);
        if (links.flippedPortal == null || links.reversePortal == null || links.parallelPortal == null) {
            holder.getPersistentData().putBoolean(RECTIFY_WHEN_LINKED, true);
        }
        LOGGER.info("[IPShipPortal] {} is no longer on a ship at {} ({})", holder,
                thisSide ? "its own end" : "its far end", why);
    }

    /** Entity data of a holder whose cluster has portals that were not loaded when it last left a ship. */
    private static final String RECTIFY_WHEN_LINKED = IPRevampedIds.MOD_ID + ":rectifyWhenLinked";

    /**
     * Called by IP once it has resolved {@code portal}'s cluster links on the server: a holder that left its ship while
     * part of its cluster was not loaded moves those portals to its own state as soon as all three are linked. Until
     * then they keep their state from the ship: through a portal moved away, IP breaks the pair for abnormal pairing;
     * through one disassembled where it was, their plane is off by a fraction of a block, and an entity coming out of
     * one is in front of the face beside it and falls straight back.
     */
    public static void rectifyWhenLinked(final Portal portal) {
        if (!IPRevampedIds.adoptKey(portal.getPersistentData(), ":rectifyWhenLinked")
            || !portal.getPersistentData().getBoolean(RECTIFY_WHEN_LINKED)) {
            return;
        }
        final PortalExtension links = PortalExtension.get(portal);
        if (links.flippedPortal == null || links.reversePortal == null || links.parallelPortal == null) {
            return;
        }
        portal.getPersistentData().remove(RECTIFY_WHEN_LINKED);
        portal.rectifyClusterPortals(true);
        LOGGER.info("[IPShipPortal] {}: moved the portals of its cluster that were not loaded when it left its ship", portal);
    }

    /**
     * Mounts the end of {@code portal}'s cluster that {@code portal} is on: on the cluster's holder if it has one (its
     * own end or its far end), else with {@code portal} as the new holder. {@code toPlot} maps a world state of that end
     * into the carrier's plot.
     */
    static void mountEnd(final Portal portal, final UUID carrierId, final UnaryOperator<UnilateralPortalState> toPlot) {
        final Portal existing = portal.getAnimationHolder();
        final Portal holder = existing != null ? existing : portal;
        final boolean thisSide = isHolderSide(portal, holder);
        final UnilateralPortalState world = thisSide ? holder.getThisSideState() : holder.getOtherSideState();
        final UnilateralPortalState plot = toPlot.apply(world);
        attach(holder, thisSide, carrierId, plot, DeltaUnilateralPortalState.fromDiff(plot, world));
    }

    private static void setShipSideShape(final BreakablePortalEntity holder, final BlockPortalShape shape) {
        holder.blockPortalShape = shape;
        if (PortalExtension.get(holder).flippedPortal instanceof final BreakablePortalEntity flipped) {
            flipped.blockPortalShape = shape;
        }
    }

    // ---- shattering ----

    /** Shatters every portal mounted on {@code carrierId} now (call outside portal ticks). */
    public static void shatterCarriedPortals(final UUID carrierId, final String reason) {
        for (final Portal holder : new ArrayList<>(HOLDERS.values())) {
            if (carries(holder, carrierId)) {
                shatterNow(holder, reason);
            }
        }
    }

    /**
     * A portal that comes out of a Create: Pocket Sized case packed before its portals were shattered at packing: the
     * case kept the ship side's portal entities, and Pocket restores them under new UUIDs, so they would hold links the
     * other side no longer answers. It is not added; the rest of its cluster breaks once loaded, as after a shatter.
     */
    public static void dropFromCase(final Portal portal) {
        LOGGER.info("[IPShipPortal] {} came out of a Create: Pocket Sized case: dropping it, the rest of its cluster breaks", portal);
        final IPShipPortalBrokenLinks broken = IPShipPortalBrokenLinks.of(MiscHelper.getServer());
        clusterIds(portal).forEach(broken::add);
    }

    private static void scheduleShatter(final Portal holder, final String reason) {
        TO_SHATTER.putIfAbsent(holder, reason);
    }

    /**
     * Breaks or removes all four portals of the cluster at once, with sound and particles at both sides (nether portals
     * break with their blocks, custom portals are removed).
     */
    public static void shatterNow(final Portal portal, final String reason) {
        final IPShipPortalBrokenLinks broken = IPShipPortalBrokenLinks.of(portal.getServer());
        if (portal.isRemoved() || broken.contains(portal.getUUID())) {
            return;
        }
        final Portal holder = portal.getAnimationHolder();
        final Set<UUID> gone = new HashSet<>();
        if (holder != null && isFixedFarEndGone(holder)) {
            // the portals that led to it still have its ids
            gone.addAll(clusterIds(holder));
            final Portal flipped = left(PortalExtension.get(holder).flippedPortal);
            if (flipped != null) {
                gone.addAll(clusterIds(flipped));
                gone.remove(flipped.getUUID());
            }
            gone.remove(holder.getUUID());
        }
        shatterCluster(portal, holder, gone, reason);
    }

    /**
     * Shatters what is left of {@code portal}'s cluster ({@code portal} itself may be gone already). {@code gone}: ids of
     * portals that no longer exist, so nothing waits for them.
     */
    private static void shatterCluster(final Portal portal, @Nullable final Portal holder, final Set<UUID> gone, final String reason) {
        final IPShipPortalBrokenLinks broken = IPShipPortalBrokenLinks.of(MiscHelper.getServer());
        LOGGER.info("[IPShipPortal] shattering {}: {}", portal, reason);
        final List<Portal> members = new ArrayList<>();
        PortalExtension.forClusterPortals(portal, p -> {
            if (!members.contains(p)) {
                members.add(p);
            }
        });
        // listeners hear of it before the portals go: a part destroyed already is not the one to show them
        IPShipPortalsAPIImpl.fireShattered(members.stream().filter(p -> !p.isRemoved()).findFirst().orElse(portal), reason);
        final Set<UUID> memberIds = members.stream().map(Portal::getUUID).collect(Collectors.toSet());
        memberIds.addAll(gone);
        for (final Portal member : members) {
            for (final UUID id : clusterIds(member)) {
                if (!memberIds.contains(id)) {
                    broken.add(id);
                }
            }
        }
        final List<Portal> toBreak = new ArrayList<>();
        for (final Portal member : members) {
            HOLDERS.remove(member.getUUID());
            MISSING.remove(member.getUUID());
            if (member.isRemoved()) {
                continue;
            }
            if (waitsForItsShip(holder, member)) {
                broken.add(member.getUUID());
                makeInert(member);
            } else {
                toBreak.add(member);
            }
        }
        final Set<String> effectsAt = new HashSet<>();
        for (final Portal member : toBreak) {
            shatterEffectsOnce(effectsAt, member);
        }
        toBreak.forEach(IPShipPortalAnchors::breakPortal);
    }

    // ---- portals of a mounted cluster destroyed from outside ----

    /**
     * A portal left its level. When it was destroyed (a command, its frame, another mod) and its cluster is on a ship, the
     * rest of the cluster is dealt with at the end of the tick ({@link #handleLost}): the mount is on one portal of the
     * cluster, and the others would stay behind in the world, where the ship goes through them.
     */
    private static void noteLost(final Portal portal) {
        if (breaking || portal.getRemovalReason() == null || !portal.getRemovalReason().shouldDestroy()) {
            return;
        }
        final Portal holder = portal.getAnimationHolder();
        if ((holder != null && isHolder(holder)) || plotAnchor(portal) != null) {
            LOST.put(portal, holder);
        }
    }

    /**
     * A nether portal is one thing: with a part of it gone the rest shatters. Custom portals are removed one by one on
     * purpose (commands, a portal gun closing one end), so there the mount goes to a portal that is left.
     */
    private static void handleLost() {
        if (LOST.isEmpty()) {
            return;
        }
        final Map<Portal, Portal> lost = new LinkedHashMap<>(LOST);
        final Set<UUID> gone = lost.keySet().stream().map(Portal::getUUID).collect(Collectors.toSet());
        for (final Map.Entry<Portal, Portal> entry : lost.entrySet()) {
            final Portal portal = entry.getKey();
            try {
                if (!(portal instanceof BreakablePortalEntity)) {
                    handOverMount(portal);
                } else if (hasRest(portal, gone)) {
                    shatterCluster(portal, entry.getValue(), gone, "a part of it was removed");
                }
            } catch (final RuntimeException e) {
                LOGGER.warn("[IPShipPortal] could not deal with the rest of {}", portal, e);
            }
        }
        LOST.clear();
    }

    /** Whether portals of {@code portal}'s cluster are left that do not wait to break already, loaded or not. */
    private static boolean hasRest(final Portal portal, final Set<UUID> gone) {
        final IPShipPortalBrokenLinks broken = IPShipPortalBrokenLinks.of(MiscHelper.getServer());
        final Set<UUID> rest = clusterIds(portal);
        rest.removeAll(gone);
        PortalExtension.forConnectedPortals(portal, p -> {
            if (p.isRemoved()) {
                rest.remove(p.getUUID());
            }
        });
        rest.removeIf(broken::contains);
        return !rest.isEmpty();
    }

    /** Mounts each end of the destroyed holder {@code lost} that still has a portal on a portal left of its cluster. */
    private static void handOverMount(final Portal lost) {
        if (!isHolder(lost)) {
            return;
        }
        final PortalExtension links = PortalExtension.get(lost);
        final Portal flipped = left(links.flippedPortal);
        final Portal far = left(links.reversePortal) != null ? links.reversePortal : left(links.parallelPortal);
        final Portal into = flipped != null ? flipped : far;
        if (into == null || isHolder(into) || (far != null && isHolder(far))) {
            return;
        }
        if (TICKED.contains(lost.getUUID())) {
            // the cluster moved this tick already; IP clears every driver of a portal moved twice in one tick
            TICKED.add(into.getUUID());
        }
        for (final boolean lostSide : SIDES) {
            final End end = new End(lost, lostSide);
            final IPShipPortalDriver driver = end.driver();
            final UnilateralPortalState plot = end.plotState();
            if (driver == null || plot == null || (lostSide ? flipped : far) == null) {
                continue;
            }
            final boolean intoSide = (into == flipped) == lostSide;
            final UnilateralPortalState world = intoSide ? into.getThisSideState() : into.getOtherSideState();
            final UnilateralPortalState intoPlot = plotStateLike(plot, end.worldState(), world);
            attach(into, intoSide, driver.carrier, intoPlot, DeltaUnilateralPortalState.fromDiff(intoPlot, world));
        }
    }

    @Nullable
    private static Portal left(@Nullable final Portal portal) {
        return portal == null || portal.isRemoved() ? null : portal;
    }

    /**
     * {@code state}, another portal's world state of the end that is at {@code plot} in its ship's plot and at
     * {@code world} in the world, in that plot: the same place, with {@code state}'s own orientation convention.
     */
    private static UnilateralPortalState plotStateLike(final UnilateralPortalState plot, final UnilateralPortalState world,
                                                       final UnilateralPortalState state) {
        final DQuaternion toPlot = plot.orientation().hamiltonProduct(world.orientation().getConjugated());
        // a scaled carrier's end is larger in the world than in its plot (Create: Pocket Sized)
        final double toPlotSize = world.width() == 0 ? 1.0 : plot.width() / world.width();
        return new UnilateralPortalState.Builder().from(state)
                .position(plot.position()).orientation(toPlot.hamiltonProduct(state.orientation()))
                .width(state.width() * toPlotSize).height(state.height() * toPlotSize)
                .thickness(state.thickness() * toPlotSize).build();
    }

    /**
     * Whether the far end of {@code holder}, fixed in the world, no longer exists although its place is loaded: it broke
     * while this end was not loaded, and nothing else tells this end.
     */
    private static boolean isFixedFarEndGone(final Portal holder) {
        if (!(holder instanceof final BreakablePortalEntity breakable) || breakable.isOneWay() || driverOf(holder, false) != null
                || !holder.isOtherSideChunkLoaded() || !(holder.getDestWorld() instanceof final ServerLevel level)
                || !level.areEntitiesLoaded(ChunkPos.asLong(BlockPos.containing(holder.getDestPos())))) {
            return false;
        }
        final PortalExtension links = PortalExtension.get(holder);
        return left(links.reversePortal) == null && left(links.parallelPortal) == null
                && level.getEntity(breakable.reversePortalId) == null;
    }

    /** The ids of the portals linked to {@code portal}, whether loaded or not. */
    private static Set<UUID> clusterIds(final Portal portal) {
        final PortalExtension extension = PortalExtension.get(portal);
        final Set<UUID> ids = new HashSet<>();
        for (final UUID id : new UUID[]{extension.flippedPortalId, extension.reversePortalId, extension.parallelPortalId}) {
            if (id != null) {
                ids.add(id);
            }
        }
        if (portal instanceof final BreakablePortalEntity breakable && !breakable.isOneWay()) {
            ids.add(breakable.reversePortalId);
        }
        return ids;
    }

    /**
     * Whether {@code member}'s end is on a ship that is not loaded but still exists. Its portal blocks are in that ship's
     * plot, out of reach until it is back, and a frame with portal blocks left on it cannot be lit again.
     */
    private static boolean waitsForItsShip(@Nullable final Portal holder, final Portal member) {
        final IPShipPortalDriver driver = holder == null ? null : driverOf(holder, isHolderSide(member, holder));
        return driver != null && !REMOVED_CARRIERS.contains(driver.carrier) && loadedCarrier(driver) == null;
    }

    /** A portal waiting to finish breaking leads nowhere any more: it must not be seen or crossed meanwhile. */
    private static void makeInert(final Portal portal) {
        if (portal.isVisible()) {
            portal.setIsVisible(false);
            portal.setTeleportable(false);
            portal.reloadAndSyncToClient();
        }
    }

    private static void breakPortal(final Portal portal) {
        breaking = true;
        try {
            breakPortalUnnoticed(portal);
        } finally {
            breaking = false;
        }
    }

    private static void breakPortalUnnoticed(final Portal portal) {
        if (!(portal instanceof final BreakablePortalEntity breakable)) {
            portal.remove(Entity.RemovalReason.KILLED);
            return;
        }
        breakable.unbreakable = false;
        try {
            breakable.breakPortalNow();
        } catch (final RuntimeException e) {
            // a removed ship's plot is gone with its portal blocks: Sable refuses block changes there
            LOGGER.debug("[IPShipPortal] {} could not clear its portal blocks ({}); removing it", portal, e.toString());
            portal.remove(Entity.RemovalReason.KILLED);
        }
    }

    /** End of a server tick: portals left over from a shattered cluster break once they are loaded and can. */
    private static void finishBrokenLinks(final MinecraftServer server) {
        final IPShipPortalBrokenLinks broken = IPShipPortalBrokenLinks.of(server);
        if (broken.isEmpty()) {
            return;
        }
        final Set<String> effectsAt = new HashSet<>();
        for (final UUID id : broken.portals()) {
            for (final ServerLevel level : server.getAllLevels()) {
                if (level.getEntity(id) instanceof final Portal portal) {
                    if (portal instanceof final BreakablePortalEntity breakable && IPShipPortals.isOnUnloadedShip(breakable)) {
                        makeInert(portal);
                    } else {
                        LOGGER.info("[IPShipPortal] finishing the break of {}", portal);
                        shatterEffectsOnce(effectsAt, portal);
                        breakPortal(portal);
                        broken.remove(id);
                    }
                    break;
                }
            }
        }
    }

    private static void shatterEffectsOnce(final Set<String> effectsAt, final Portal portal) {
        final String place = portal.level().dimension().location() + " " + BlockPos.containing(portal.getOriginPos());
        if (effectsAt.add(place) && portal.level() instanceof final ServerLevel level) {
            shatterEffects(level, portal);
        }
    }

    private static void shatterEffects(final ServerLevel level, final Portal portal) {
        final Vec3 o = portal.getOriginPos();
        level.playSound(null, o.x, o.y, o.z, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.5F, 0.6F);
        final AABB box = portal.getBoundingBox();
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, o.x, o.y, o.z, 80,
                box.getXsize() * 0.35, box.getYsize() * 0.35, box.getZsize() * 0.35, 0.05);
    }

    // ---- per-tick checks ----

    /** A holder's entity ticks (before its animation updates). */
    private static void onHolderTick(final Portal portal) {
        if (portal.level().isClientSide() || !isHolder(portal)) {
            return;
        }
        final Portal holder = mergeHolders(portal);
        TICKED.add(holder.getUUID());
        if (holder != portal) {
            return; // its mount went to a holder that ticked already
        }
        HOLDERS.putIfAbsent(portal.getUUID(), portal);
        check(portal, portal.tickCount);
    }

    /**
     * Shatters a holder's cluster when portals on ships are switched off, or one of its carriers is removed, missing
     * too long or has its frame broken. {@code tick} paces the frame check.
     */
    private static void check(final Portal holder, final int tick) {
        if (!IPShipPortals.isEnabled()) {
            scheduleShatter(holder, "ship-mounted portals are switched off");
            return;
        }
        if (tick % INTEGRITY_INTERVAL == 0 && IPShipPortals.hasRangeLimit(holder)) {
            final double strain = IPShipPortals.linkStrain(holder);
            final int range = IPConfig.getConfig().shipPortalRangeChunks;
            if (strain > range) {
                scheduleShatter(holder, String.format("its link is under a strain of %.1f chunks, past the range of %d", strain, range));
                return;
            }
        }
        if (tick % INTEGRITY_INTERVAL == 0) {
            if (!isFixedFarEndGone(holder)) {
                FAR_END_GONE.remove(holder.getUUID());
            } else if (FAR_END_GONE.merge(holder.getUUID(), 1, Integer::sum) >= FAR_END_GONE_CHECKS) {
                FAR_END_GONE.remove(holder.getUUID());
                scheduleShatter(holder, "its other end is gone");
                return;
            }
        }
        UUID missingCarrier = null;
        for (final boolean thisSide : SIDES) {
            final IPShipPortalDriver driver = driverOf(holder, thisSide);
            if (driver == null) {
                continue;
            }
            if (REMOVED_CARRIERS.contains(driver.carrier)) {
                scheduleShatter(holder, "its ship was removed");
                return;
            }
            // a worn hat's pose follows its wearer and its body is under the world; clients only see Pocket's copy of it
            final ServerSubLevel carrier = loadedCarrier(driver);
            if ((carrier != null && IPPymCompat.isHeldBuild(carrier)) || (carrier == null && IPPymCompat.isDetachedId(driver.carrier))) {
                scheduleShatter(holder, IPShipPortalPocketCases.HELD_BUILD);
                return;
            }
            if (!driver.carrierSeen()) {
                if (shouldBeLoaded(new End(holder, thisSide), driver)) {
                    missingCarrier = driver.carrier;
                }
                continue;
            }
            // custom portals have no frame: they stay on their ship whatever happens to the blocks around them
            final Portal face = new End(holder, thisSide).face();
            if (face instanceof final BreakablePortalEntity breakable && tick % INTEGRITY_INTERVAL == 0 && !breakable.isIntactNow()) {
                scheduleShatter(holder, "its frame on the ship is broken");
                return;
            }
        }
        if (missingCarrier == null) {
            MISSING.remove(holder.getUUID());
            return;
        }
        final int missing = MISSING.merge(holder.getUUID(), 1, Integer::sum);
        if (missing == MISSING_CARRIER_TICKS) {
            REMOVED_CARRIERS.add(missingCarrier);
            scheduleShatter(holder, "its ship has not been loaded for " + MISSING_CARRIER_TICKS + " ticks");
        }
    }

    /**
     * Whether {@code end}'s ship would be loaded by now if it still existed. Sable keeps a ship loaded only while every
     * chunk it overlaps is block-ticking, so a ship that is merely unloaded must not count as missing: the chunks around
     * its last position have to tick and Sable must not be holding it, ready to load.
     */
    private static boolean shouldBeLoaded(final End end, final IPShipPortalDriver driver) {
        final ServerLevel level = MiscHelper.getServer().getLevel(driver.dimension);
        if (level == null) {
            return true;
        }
        final ChunkPos center = new ChunkPos(BlockPos.containing(end.worldState().position()));
        for (int x = center.x - MISSING_CHECK_CHUNKS; x <= center.x + MISSING_CHECK_CHUNKS; x++) {
            for (int z = center.z - MISSING_CHECK_CHUNKS; z <= center.z + MISSING_CHECK_CHUNKS; z++) {
                if (!PhysicsChunkTicketManager.isChunkLoadedEnough(level, x, z)) {
                    return false;
                }
            }
        }
        return !(SubLevelContainer.getContainer(level) instanceof final ServerSubLevelContainer container)
                || container.getHoldingChunkMap().getHoldingSubLevel(driver.carrier) == null;
    }

    /**
     * End of the server tick: a mounted portal follows its ship even when its holder's entity did not tick. Sable moves
     * ships in chunks that tick blocks, entities tick in fewer (the edge of the simulation distance, chunks still
     * loading), and a holder with its far end on a ship may be loaded only for the view from there. A portal left where
     * it was is swept through by its own ship. The animation runs here once, still in this tick, so it never runs twice.
     * The far end then lags its ship by a tick on the server while entities there tick.
     */
    private static void tickUntickedHolders(final MinecraftServer server) {
        for (final Portal holder : new ArrayList<>(HOLDERS.values())) {
            if (holder.isRemoved() || TICKED.contains(holder.getUUID())
                    || (driverOf(holder, false) == null && loadedCarrier(driverOf(holder)) == null)) {
                continue;
            }
            PortalExtension.get(holder).findLoadedLinks(holder);
            if (mergeHolders(holder) != holder) {
                continue;
            }
            holder.animation.tick(holder);
            PortalExtension.forClusterPortals(holder, IPPortalIndex::onPortalTick);
            check(holder, server.getTickCount());
        }
        TICKED.clear();
    }

    /**
     * A cluster has one holder. A second one appears when one end was mounted while the other end's portals were not
     * loaded (nobody could tell that end was on a ship already); once the two are linked, the one that has not ticked
     * this tick hands its mount to the other as its far end (two holders would both update the cluster, and IP clears
     * every driver of a portal updated twice in a tick).
     *
     * @return the holder that keeps the mount: {@code holder}, or the cluster's other holder
     */
    private static Portal mergeHolders(final Portal holder) {
        final PortalExtension ext = PortalExtension.get(holder);
        for (final Portal other : new Portal[]{ext.reversePortal, ext.parallelPortal, ext.flippedPortal}) {
            if (other == null || other == holder || other.isRemoved() || !isHolder(other)) {
                continue;
            }
            final boolean otherFirst = TICKED.contains(other.getUUID());
            final Portal into = otherFirst ? other : holder;
            final Portal from = otherFirst ? holder : other;
            final IPShipPortalDriver moved = driverOf(from);
            final boolean far = !isHolderSide(from, into);
            if (duplicates(into, from)) {
                LOGGER.info("[IPShipPortal] {} already carries the mounted end of {}: one holder is enough", into, from);
            } else if (moved != null && far && driverOf(into, false) == null && from.animation.thisSideReferenceState != null) {
                // the far end in the holder's terms: the end's plot state, with the holder's orientation convention
                // for its other side (its other side and the other portal's own side are the same end right now:
                // whichever updated last set the other with rectifyClusterPortals)
                final UnilateralPortalState plot = plotStateLike(from.animation.thisSideReferenceState,
                        from.getThisSideState(), into.getOtherSideState());
                into.animation.otherSideAnimations.add(moved);
                into.animation.otherSideReferenceState = plot;
                LOGGER.info("[IPShipPortal] {} takes the mount of {} on ship {} as its far end", into, from, moved.carrier);
            } else {
                LOGGER.warn("[IPShipPortal] {} and {} both hold the cluster; dropping the mount of {}", into, from, from);
            }
            from.animation.thisSideAnimations.removeIf(d -> d instanceof IPShipPortalDriver);
            from.animation.otherSideAnimations.removeIf(d -> d instanceof IPShipPortalDriver);
            from.animation.thisSideReferenceState = null;
            from.animation.otherSideReferenceState = null;
            HOLDERS.remove(from.getUUID());
            MISSING.remove(from.getUUID());
            HOLDERS.put(into.getUUID(), into);
            PortalExtension.forClusterPortals(into, Portal::reloadAndSyncToClientNextTick);
            return into;
        }
        return holder;
    }

    /**
     * Whether every mounted end of {@code from} is an end {@code into} already carries on the same ship (two portals of
     * one end mounted before IP linked them, as a portal gun's pair is).
     */
    private static boolean duplicates(final Portal into, final Portal from) {
        final boolean sameEnds = isHolderSide(from, into);
        boolean any = false;
        for (final boolean thisSide : SIDES) {
            final IPShipPortalDriver driver = driverOf(from, thisSide);
            if (driver == null) {
                continue;
            }
            any = true;
            final IPShipPortalDriver intoDriver = driverOf(into, thisSide == sameEnds);
            if (intoDriver == null || !intoDriver.carrier.equals(driver.carrier)) {
                return false;
            }
        }
        return any;
    }

    private static void onCarrierRemoved(final UUID carrierId) {
        MAYBE_REMOVED.add(carrierId);
    }

    private static boolean loadedAnywhere(final MinecraftServer server, final UUID shipId) {
        for (final ServerLevel level : server.getAllLevels()) {
            final SubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container != null && container.getSubLevel(shipId) != null) {
                return true;
            }
        }
        return false;
    }

    // ---- assembly and disassembly ----

    /**
     * Sable moves {@code blocks} by {@code transform} (assembly: world to a new plot; disassembly: plot to world; nested
     * assembly or splits: plot to plot). Called at the start of {@code SubLevelAssemblyHelper.moveBlocks}, before anything
     * moved. A lit world portal moved whole into a ship is mounted on it, unless its other side is already on a ship; a
     * mounted portal moved whole goes with its blocks (back to a static pair in the world, or onto the new ship). A
     * portal moved only partly breaks. Custom portals (no frame) go with the majority of the blocks they touch
     * ({@link #support}) and are never broken here.
     */
    public static void onBlocksMoving(final ServerLevel level, final SubLevelAssemblyHelper.AssemblyTransform transform,
                                      final Iterable<BlockPos> blocks, final List<Portal> worldPortals) {
        final List<End> ends = new ArrayList<>();
        for (final Portal holder : HOLDERS.values()) {
            if (holder.isRemoved()) {
                continue;
            }
            for (final boolean thisSide : SIDES) {
                final End end = new End(holder, thisSide);
                final IPShipPortalDriver driver = end.driver();
                if (driver != null && driver.dimension == level.dimension() && end.plotState() != null) {
                    ends.add(end);
                }
            }
        }
        if (worldPortals.isEmpty() && ends.isEmpty()) {
            return;
        }

        // the iterable may reuse a mutable position (BlockPos.betweenClosed), hence the copies
        final Set<BlockPos> moved = new HashSet<>();
        for (final BlockPos block : blocks) {
            moved.add(block.immutable());
        }
        if (moved.isEmpty()) {
            return;
        }

        for (final End end : ends) {
            if (end.holder().isRemoved() || end.driver() == null) {
                continue; // shattered with the other end
            }
            if (end.holder() instanceof BreakablePortalEntity) {
                if (end.face() instanceof final BreakablePortalEntity face && face.blockPortalShape != null) {
                    moveNetherMount(level, transform, moved, end, face);
                } else {
                    LOGGER.warn("[IPShipPortal] cannot tell whether {}'s far end moves: its portals there are not loaded", end.holder());
                }
            } else {
                moveCustomMount(level, transform, moved, end);
            }
        }

        final Set<UUID> handled = new HashSet<>();
        captureCustomPortals(level, transform, moved, worldPortals, handled);
        for (final Portal p : worldPortals) {
            if (!(p instanceof final BreakablePortalEntity portal) || portal.isRemoved() || handled.contains(portal.getUUID())) {
                continue;
            }
            final Coverage coverage = coverage(portal.blockPortalShape, moved);
            if (coverage == Coverage.NONE) {
                continue;
            }
            handled.add(portal.getUUID());
            final Portal flipped = PortalExtension.get(portal).flippedPortal;
            if (flipped != null) {
                handled.add(flipped.getUUID());
            }
            if (!IPShipPortals.isEnabled()) {
                LOGGER.info("[IPShipPortal] breaking {} because its blocks are being assembled into a physics object", portal);
                portal.breakPortalNow();
                continue;
            }
            if (coverage == Coverage.PARTIAL) {
                shatterNow(portal, "only part of its frame is being assembled into a ship");
                continue;
            }
            if (isEndMounted(portal)) {
                shatterNow(portal, "it is on a ship already");
                continue;
            }
            final BlockPortalShape plotShape = transformShape(portal.blockPortalShape, transform);
            final SubLevel carrier = Sable.HELPER.getContaining(level, plotShape.anchor);
            if (carrier == null) {
                shatterNow(portal, "its frame is being assembled into a plot without a ship");
                continue;
            }
            carryPortalBlocks(level, portal.blockPortalShape, plotShape, moved);
            setShipSideShape(portal, plotShape);
            // its other side may be on a ship already: then this is the cluster's far end
            mountEnd(portal, carrier.getUniqueId(), world -> transformState(world, transform));
        }
    }

    /**
     * A mounted nether portal end whose frame is among the moved blocks goes with it, or breaks if only part of it moves.
     * {@code face} is a portal on that end (its block shape is the end's frame).
     */
    private static void moveNetherMount(final ServerLevel level, final SubLevelAssemblyHelper.AssemblyTransform transform,
                                        final Set<BlockPos> moved, final End end, final BreakablePortalEntity face) {
        final Coverage coverage = coverage(face.blockPortalShape, moved);
        if (coverage == Coverage.NONE) {
            return;
        }
        if (coverage == Coverage.PARTIAL) {
            shatterNow(end.holder(), "its frame was split by a ship being assembled or disassembled");
            return;
        }
        final UnilateralPortalState newState = transformState(end.plotState(), transform);
        final BlockPortalShape newShape = transformShape(face.blockPortalShape, transform);
        carryPortalBlocks(level, face.blockPortalShape, newShape, moved);
        if (IPSableCompatHelper.isPlotSpacePosition(newState.position().x, newState.position().z)) {
            final SubLevel newCarrier = Sable.HELPER.getContaining(level, newShape.anchor);
            if (newCarrier == null) {
                shatterNow(end.holder(), "its frame moved into a plot without a ship");
                return;
            }
            setShipSideShape(face, newShape);
            attach(end.holder(), end.thisSide(), newCarrier.getUniqueId(), newState,
                    DeltaUnilateralPortalState.fromDiff(newState, end.worldState()));
        } else {
            detach(end.holder(), end.thisSide(), newState, newShape, "disassembled");
        }
    }

    /**
     * A mounted custom portal end goes with the majority of the blocks it touches: into the world on disassembly, onto
     * the new ship on a split. One that touches no blocks goes with its ship's disassembly.
     */
    private static void moveCustomMount(final ServerLevel level, final SubLevelAssemblyHelper.AssemblyTransform transform,
                                        final Set<BlockPos> moved, final End end) {
        final IPShipPortalDriver driver = end.driver();
        final UnilateralPortalState plotState = end.plotState();
        final Set<BlockPos> support = support(level, plotState).blocks();
        BlockPos anchor = carriedBlock(support, moved);
        if (support.isEmpty()) {
            final BlockPos any = moved.iterator().next();
            final SubLevel from = Sable.HELPER.getContaining(level, any);
            final BlockPos to = transform.apply(any);
            if (from != null && from.getUniqueId().equals(driver.carrier) && !IPSableCompatHelper.isPlotSpacePosition(to.getX(), to.getZ())) {
                anchor = any;
            }
        }
        if (anchor == null) {
            return;
        }
        final UnilateralPortalState newState = transformState(plotState, transform);
        final BlockPos newAnchor = transform.apply(anchor);
        if (!IPSableCompatHelper.isPlotSpacePosition(newAnchor.getX(), newAnchor.getZ())) {
            detach(end.holder(), end.thisSide(), newState, null, "disassembled");
            return;
        }
        final SubLevel newCarrier = Sable.HELPER.getContaining(level, newAnchor);
        if (newCarrier == null) {
            scheduleShatter(end.holder(), "its blocks moved into a plot without a ship");
            return;
        }
        attach(end.holder(), end.thisSide(), newCarrier.getUniqueId(), newState,
                DeltaUnilateralPortalState.fromDiff(newState, end.worldState()));
    }

    /**
     * Custom world portals whose blocks are being assembled into a ship are mounted on it, each end on its own: both ends
     * on the moved blocks go onto the new ship together, and an end whose other end is on a ship already becomes the
     * cluster's far end.
     */
    private static void captureCustomPortals(final ServerLevel level, final SubLevelAssemblyHelper.AssemblyTransform transform,
                                             final Set<BlockPos> moved, final List<Portal> worldPortals, final Set<UUID> handled) {
        if (!IPShipPortals.isEnabled()) {
            return;
        }
        final Map<Portal, BlockPos> captured = new LinkedHashMap<>();
        for (final Portal portal : worldPortals) {
            if (!isCustom(portal) || portal.isRemoved()) {
                continue;
            }
            final BlockPos anchor = carriedBlock(support(level, portal.getThisSideState()).blocks(), moved);
            if (anchor != null) {
                captured.put(portal, anchor);
            }
        }
        for (final Map.Entry<Portal, BlockPos> entry : captured.entrySet()) {
            final Portal portal = entry.getKey();
            if (handled.contains(portal.getUUID())) {
                continue;
            }
            final PortalExtension ext = PortalExtension.get(portal);
            handled.add(portal.getUUID());
            if (ext.flippedPortal != null) {
                handled.add(ext.flippedPortal.getUUID());
            }
            String refusal = qouteall.imm_ptl.core.compat.IPPortalShipSettings.of(portal).mountable() ? whyNotCustomMount(portal)
                    : "it is set not to be mounted on ships";
            final SubLevel carrier = refusal == null ? Sable.HELPER.getContaining(level, transform.apply(entry.getValue())) : null;
            if (refusal == null && carrier == null) {
                refusal = "its blocks are being assembled into a plot without a ship";
            }
            if (refusal != null) {
                LOGGER.info("[IPShipPortal] not mounting {} on the ship being assembled, it stays in the world: {}", portal, refusal);
                continue;
            }
            mountEnd(portal, carrier.getUniqueId(), world -> transformState(world, transform));
        }
    }

    // ---- custom portals ----

    /** How far from a custom portal's rectangle a block's cube may be and still hold the portal (its support). */
    private static final double SUPPORT_REACH = 0.5;
    private static final int SUPPORT_SAMPLES = 64;

    /**
     * A portal made with IP's portal wand or {@code /portal} commands: the plain portal entity type, not global, not a
     * mirror, an end portal or a nether portal (docs/lessons/ship-mounted-portals.md, "Custom portals").
     */
    public static boolean isCustom(final Portal portal) {
        return portal.getType() == Portal.ENTITY_TYPE && !portal.getIsGlobal();
    }

    /** @return why {@code portal}'s end of its cluster cannot be mounted on a ship, or null if it can (custom portals only) */
    @Nullable
    public static String whyNotCustomMount(final Portal portal) {
        if (!isCustom(portal)) {
            return "only portals made with the portal wand or /portal commands can be mounted";
        }
        if (!PortalExtension.get(portal).bindCluster) {
            return "its portals are not bound as a cluster (/portal set_portal_nbt {bindCluster:true})";
        }
        final Portal holder = portal.getAnimationHolder();
        if (holder != null && !isHolder(holder)) {
            return "it has an animation";
        }
        if (isEndMounted(portal)) {
            return "this side of it is on a ship already";
        }
        return null;
    }

    /**
     * The blocks around a custom portal ({@code state} in world or plot coordinates, read in {@code level}): those with
     * collision whose cube is within {@value #SUPPORT_REACH} of the portal's rectangle hold it ({@code blocks}), except
     * blocks in the opening (across the plane, centre inside the rectangle), which are passing through it
     * ({@code obstructed}): a ship straddling a portal never holds it. A frame overlapping the rectangle's edges a little
     * still holds it.
     */
    record Support(Set<BlockPos> blocks, boolean obstructed) {
    }

    private static final double SUPPORT_EPSILON = 0.05;

    static Support support(final Level level, final UnilateralPortalState state) {
        final Vec3 axisW = state.getAxisW();
        final Vec3 axisH = state.getAxisH();
        final Vec3 normal = state.getNormal();
        final double reachW = state.width() / 2 - SUPPORT_EPSILON;
        final double reachH = state.height() / 2 - SUPPORT_EPSILON;
        final double reachN = halfExtent(normal) - SUPPORT_EPSILON;
        final int nw = Math.max(1, Math.min(SUPPORT_SAMPLES, (int) Math.ceil(state.width() / 0.25)));
        final int nh = Math.max(1, Math.min(SUPPORT_SAMPLES, (int) Math.ceil(state.height() / 0.25)));
        final Set<BlockPos> checked = new HashSet<>();
        final Set<BlockPos> found = new HashSet<>();
        boolean obstructed = false;
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i <= nw; i++) {
            for (int j = 0; j <= nh; j++) {
                final Vec3 p = state.position()
                        .add(axisW.scale(state.width() * ((double) i / nw - 0.5)))
                        .add(axisH.scale(state.height() * ((double) j / nh - 0.5)));
                for (int x = Mth.floor(p.x - SUPPORT_REACH); x <= Mth.floor(p.x + SUPPORT_REACH); x++) {
                    for (int y = Mth.floor(p.y - SUPPORT_REACH); y <= Mth.floor(p.y + SUPPORT_REACH); y++) {
                        for (int z = Mth.floor(p.z - SUPPORT_REACH); z <= Mth.floor(p.z + SUPPORT_REACH); z++) {
                            pos.set(x, y, z);
                            if (!checked.add(pos.immutable())) {
                                continue;
                            }
                            final BlockState block = level.getBlockState(pos);
                            if (block.isAir() || block.getCollisionShape(level, pos).isEmpty()) {
                                continue;
                            }
                            final Vec3 c = Vec3.atCenterOf(pos).subtract(state.position());
                            if (Math.abs(c.dot(normal)) < reachN && Math.abs(c.dot(axisW)) < reachW && Math.abs(c.dot(axisH)) < reachH) {
                                obstructed = true;
                            } else {
                                found.add(pos.immutable());
                            }
                        }
                    }
                }
            }
        }
        return new Support(found, obstructed);
    }

    /** Half the extent of a unit block cube along the unit vector {@code d}. */
    private static double halfExtent(final Vec3 d) {
        return 0.5 * (Math.abs(d.x) + Math.abs(d.y) + Math.abs(d.z));
    }

    /** A moved block of {@code support} if more than half of it moves, else null. */
    @Nullable
    private static BlockPos carriedBlock(final Set<BlockPos> support, final Set<BlockPos> moved) {
        BlockPos any = null;
        int in = 0;
        for (final BlockPos pos : support) {
            if (moved.contains(pos)) {
                in++;
                any = pos;
            }
        }
        return in * 2 > support.size() ? any : null;
    }

    /**
     * Mounts each end of the custom portal {@code portal}'s cluster that is not on a ship yet and touches a ship's blocks
     * on that ship (the one it touches most), whichever end {@code portal} is on ({@code /immersive_portals_revamped
     * shipportals mount}). Both ends may go onto ships, one or two.
     *
     * @return null when mounted, else why not
     */
    @Nullable
    public static String mountCustom(final Portal portal) {
        if (!IPShipPortals.isEnabled()) {
            return "ship-mounted portals are switched off";
        }
        final PortalExtension ext = PortalExtension.get(portal);
        final List<ShipSide> sides = new ArrayList<>();
        String refusal = null;
        boolean anyFree = false;
        for (final Portal[] end : new Portal[][]{{portal, ext.flippedPortal}, {ext.reversePortal, ext.parallelPortal}}) {
            final Portal face = end[0] != null ? end[0] : end[1];
            if (face == null) {
                continue; // that end is not loaded
            }
            final String why = whyNotCustomMount(face);
            if (why != null) {
                refusal = refusal == null ? why : refusal;
                continue;
            }
            anyFree = true;
            final ShipSide side = shipSideOf(end[0], end[1]);
            if (side != null) {
                sides.add(side);
            }
        }
        if (sides.isEmpty()) {
            return anyFree ? "no side of it that is not on a ship yet touches a ship's blocks (a ship passing through it does not count)"
                    : refusal;
        }
        for (final ShipSide side : sides) {
            final Pose3dc pose = side.ship().logicalPose();
            mountEnd(side.portal(), side.ship().getUniqueId(), world -> toPlot(world, pose));
        }
        return null;
    }

    private record ShipSide(Portal portal, SubLevel ship, UnilateralPortalState plotState) {
    }

    /** The ship whose blocks hold one side of a cluster most (none passing through it), from either of its two faces. */
    @Nullable
    private static ShipSide shipSideOf(@Nullable final Portal face, @Nullable final Portal otherFace) {
        final ShipSide side = face == null ? null : shipSideOf(face);
        return side != null || otherFace == null ? side : shipSideOf(otherFace);
    }

    /** The ship whose blocks hold {@code portal}'s side most (none passing through it), or null. */
    @Nullable
    private static ShipSide shipSideOf(final Portal portal) {
        final Level level = portal.level();
        final UnilateralPortalState world = portal.getThisSideState();
        ShipSide best = null;
        int bestCount = 0;
        for (final SubLevel ship : Sable.HELPER.getAllIntersecting(level, new BoundingBox3d(portal.getBoundingBox().inflate(1.0)))) {
            if (ship.isRemoved() || IPPymCompat.isHeldBuild(ship)) {
                // no portal on a worn Pocket hat or a detached build (IPPymCompat.isHeldBuild)
                continue;
            }
            final UnilateralPortalState plot = toPlot(world, ship.logicalPose());
            final Support support = support(level, plot);
            if (!support.obstructed() && support.blocks().size() > bestCount) {
                best = new ShipSide(portal, ship, plot);
                bestCount = support.blocks().size();
            }
        }
        return best;
    }

    /**
     * Ends a custom portal's mount at both ends, for {@code why} (for the log): it stays where it is now.
     *
     * @return null when done, else why not
     */
    @Nullable
    public static String unmountCustom(final Portal portal, final String why) {
        final Portal holder = portal.getAnimationHolder();
        if (holder == null || !isHolder(holder)) {
            return "it is not mounted on a ship";
        }
        if (!isCustom(holder)) {
            return "nether portals on ships come off by disassembling the ship";
        }
        for (final boolean thisSide : SIDES) {
            if (driverOf(holder, thisSide) != null) {
                detach(holder, thisSide, new End(holder, thisSide).worldState(), null, why);
            }
        }
        return null;
    }

    /** {@code world} (a portal side in the world) in the plot of the ship at {@code pose}, sizes divided by its scale. */
    static UnilateralPortalState toPlot(final UnilateralPortalState world, final Pose3dc pose) {
        final double scale = IPShipScale.of(pose);
        return new UnilateralPortalState(world.dimension(), pose.transformPositionInverse(world.position()),
                PortalManipulation.getPortalOrientationQuaternion(pose.transformNormalInverse(world.getAxisW()).normalize(),
                        pose.transformNormalInverse(world.getAxisH()).normalize()),
                world.width() / scale, world.height() / scale, world.thickness() / scale);
    }

    /** How close [blocks] two plot states of an end must be to count as one place. */
    private static final double SAME_PLACE = 1.0E-6;

    /** Whether two states of a portal end are at one place with one size (orientation aside: a cluster's two sides of one end differ in it). */
    static boolean samePlace(final UnilateralPortalState a, final UnilateralPortalState b) {
        return a.dimension() == b.dimension() && a.position().distanceToSqr(b.position()) < SAME_PLACE * SAME_PLACE
                && Math.abs(a.width() - b.width()) < SAME_PLACE && Math.abs(a.height() - b.height()) < SAME_PLACE;
    }

    /**
     * Whether a holder other than {@code except} already has an end mounted on {@code carrierId} at {@code plot}: a
     * portal of the same end that IP has not linked into {@code except}'s cluster yet (a portal gun's partner, whose
     * destination is set to a portal on a ship before IP finds that they are reverse portals of each other).
     */
    static boolean carriesEnd(final Portal except, final UUID carrierId, final UnilateralPortalState plot) {
        for (final Portal holder : HOLDERS.values()) {
            if (holder == except || holder.isRemoved()) {
                continue;
            }
            for (final boolean thisSide : SIDES) {
                final IPShipPortalDriver driver = driverOf(holder, thisSide);
                final End end = new End(holder, thisSide);
                if (driver != null && driver.carrier.equals(carrierId) && end.plotState() != null
                        && samePlace(end.plotState(), plot)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** {@code plot} (a portal side in the plot of the ship at {@code pose}) in the world, sizes times its scale: {@link #toPlot} reversed. */
    static UnilateralPortalState fromPlot(final UnilateralPortalState plot, final Pose3dc pose) {
        final double scale = IPShipScale.of(pose);
        return new UnilateralPortalState(plot.dimension(), pose.transformPosition(plot.position()),
                PortalManipulation.getPortalOrientationQuaternion(pose.transformNormal(plot.getAxisW()).normalize(),
                        pose.transformNormal(plot.getAxisH()).normalize()),
                plot.width() * scale, plot.height() * scale, plot.thickness() * scale);
    }

    private enum Coverage { NONE, PARTIAL, WHOLE }

    /**
     * How much of a portal moves, judged by its frame: Create Aeronautics' assemblers (Create's contraption search) skip
     * blocks without collision, so they move a whole frame without its portal blocks ({@link #carryPortalBlocks}).
     */
    private static Coverage coverage(@Nullable final BlockPortalShape shape, final Set<BlockPos> moved) {
        if (shape == null) {
            return Coverage.NONE;
        }
        int in = 0;
        int total = 0;
        for (final BlockPos pos : shape.frameAreaWithoutCorner) {
            total++;
            if (moved.contains(pos)) {
                in++;
            }
        }
        if (in == total) {
            return Coverage.WHOLE;
        }
        if (in > 0) {
            return Coverage.PARTIAL;
        }
        for (final BlockPos pos : shape.area) {
            if (moved.contains(pos)) {
                return Coverage.PARTIAL;
            }
        }
        return Coverage.NONE;
    }

    /** Portal blocks to put back after the current block move: the level and the shape they go in. */
    private static final List<Map.Entry<ServerLevel, BlockPortalShape>> TO_FILL = new ArrayList<>();

    /**
     * A portal moves with its frame; its portal blocks that are not among the moved blocks (left out by the assembler)
     * are cleared where they are and put back at the destination once the move is done ({@link #afterBlocksMoved}).
     */
    private static void carryPortalBlocks(final ServerLevel level, final BlockPortalShape from, final BlockPortalShape to,
                                          final Set<BlockPos> moved) {
        boolean leftBehind = false;
        for (final BlockPos pos : from.area) {
            if (!moved.contains(pos)) {
                leftBehind = true;
                if (level.getBlockState(pos).getBlock() == PortalPlaceholderBlock.instance) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
        if (leftBehind) {
            TO_FILL.add(Map.entry(level, to));
        }
    }

    /** Sable's block move is done: puts back the portal blocks it did not carry. */
    public static void afterBlocksMoved() {
        if (TO_FILL.isEmpty()) {
            return;
        }
        final List<Map.Entry<ServerLevel, BlockPortalShape>> due = new ArrayList<>(TO_FILL);
        TO_FILL.clear();
        for (final Map.Entry<ServerLevel, BlockPortalShape> entry : due) {
            for (final BlockPos pos : entry.getValue().area) {
                if (entry.getKey().getBlockState(pos).isAir()) {
                    entry.getKey().setBlockAndUpdate(pos, PortalPlaceholderBlock.instance.defaultBlockState()
                            .setValue(PortalPlaceholderBlock.AXIS, entry.getValue().axis));
                }
            }
        }
    }

    private static UnilateralPortalState transformState(final UnilateralPortalState state,
                                                        final SubLevelAssemblyHelper.AssemblyTransform transform) {
        final Vec3 o = state.position();
        final Vec3 newOrigin = transform.apply(o);
        final Vec3 axisW = transform.apply(o.add(state.getAxisW())).subtract(newOrigin).normalize();
        final Vec3 axisH = transform.apply(o.add(state.getAxisH())).subtract(newOrigin).normalize();
        return new UnilateralPortalState(state.dimension(), newOrigin,
                PortalManipulation.getPortalOrientationQuaternion(axisW, axisH),
                state.width(), state.height(), state.thickness());
    }

    private static BlockPortalShape transformShape(final BlockPortalShape shape,
                                                   final SubLevelAssemblyHelper.AssemblyTransform transform) {
        final Set<BlockPos> area = shape.area.stream().map(transform::apply).collect(Collectors.toSet());
        Direction.Axis axis = shape.axis;
        if (axis != Direction.Axis.Y) {
            final Vec3 along = Vec3.atLowerCornerOf(Direction.get(Direction.AxisDirection.POSITIVE, axis).getNormal());
            final Vec3 turned = transform.apply(along).subtract(transform.apply(Vec3.ZERO));
            axis = Math.abs(turned.x) > Math.abs(turned.z) ? Direction.Axis.X : Direction.Axis.Z;
        }
        return new BlockPortalShape(area, axis);
    }

    /**
     * For the status command and headless tests: one line per loaded holder, with each end's position, whether it is on
     * a ship, and its distance from where its frame is on that ship now.
     */
    public static List<String> describe() {
        final List<String> lines = new ArrayList<>();
        for (final Portal holder : HOLDERS.values()) {
            if (!isHolder(holder)) {
                continue;
            }
            final Vec3 origin = holder.getOriginPos();
            final Portal reverse = PortalExtension.get(holder).reversePortal;
            final String back = reverse == null ? "far side not loaded"
                    : String.format("far side leads back %.6f from it", reverse.getDestPos().distanceTo(origin));
            lines.add(String.format("%s %s at %.4f %.4f %.4f (%s), leads to %s %s %.4f %.4f %.4f (%s), strain %.1f chunks",
                    holder.getUUID(), onShip(driverOf(holder, true)), origin.x, origin.y, origin.z, fromFrame(driverOf(holder, true), origin),
                    onShip(driverOf(holder, false)), holder.getDestDim().location(),
                    holder.getDestPos().x, holder.getDestPos().y, holder.getDestPos().z,
                    driverOf(holder, false) == null ? back : fromFrame(driverOf(holder, false), holder.getDestPos()) + ", " + back,
                    IPShipPortals.linkStrain(holder))
                    + String.format(", %.4f x %.4f, scale %.4f", holder.getWidth(), holder.getHeight(), holder.getScale()));
        }
        return lines;
    }

    /** For the mount command: the ships {@code portal}'s side and its other side are on. */
    public static String describeEnds(final Portal portal) {
        final Portal holder = portal.getAnimationHolder();
        if (holder == null) {
            return "not on a ship";
        }
        final boolean own = isHolderSide(portal, holder);
        return "this side " + onShip(driverOf(holder, own)) + ", the other side " + onShip(driverOf(holder, !own));
    }

    private static String onShip(@Nullable final IPShipPortalDriver driver) {
        return driver == null ? "fixed" : "on ship " + driver.carrier;
    }

    /** How far {@code origin} (an end's position) is from where its ship's pose puts its plot origin now. */
    private static String fromFrame(@Nullable final IPShipPortalDriver driver, final Vec3 origin) {
        if (driver == null) {
            return "fixed";
        }
        final ServerLevel level = MiscHelper.getServer().getLevel(driver.dimension);
        final SubLevelContainer container = level == null ? null : SubLevelContainer.getContainer(level);
        final SubLevel ship = container == null ? null : container.getSubLevel(driver.carrier);
        if (ship == null) {
            return "ship not loaded";
        }
        final org.joml.Vector3d expected = ship.logicalPose().transformPosition(
                new org.joml.Vector3d(driver.plotOrigin.x, driver.plotOrigin.y, driver.plotOrigin.z));
        return String.format("%.6f from its frame", origin.distanceTo(new Vec3(expected.x, expected.y, expected.z)));
    }
}
