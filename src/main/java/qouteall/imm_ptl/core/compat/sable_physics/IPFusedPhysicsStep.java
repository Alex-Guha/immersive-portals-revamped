/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 * The substep loop follows IPSable 0.5.0's IplFusedStep by r2smith141 (Apache License 2.0).
 */
package qouteall.imm_ptl.core.compat.sable_physics;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.physics.object.ArbitraryPhysicsObject;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelObserver;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline;
import dev.ryanhcode.sable.platform.SableEventPublishPlatform;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import net.minecraft.ReportedException;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.mixin_sable.IPSubLevelContainerAccessor;
import qouteall.imm_ptl.core.compat.mixin_sable.IPSubLevelPhysicsSystemAccessor;
import qouteall.imm_ptl.core.compat.sable_physics.IPSablePhysicsLoopHooks.Point;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The fused physics step (docs/lessons/physics-backend.md). With our ipa_rapier backend every level's pipeline is a
 * chart of one shared native world, which must be stepped once per substep for all levels together, with every
 * level's forces applied before that step and every level's poses read after it.
 * <p>
 * Sable runs each level's sub-level container tick at the head of that level's own tick: the sub-levels' own ticks
 * (bounding boxes, extreme-Y removal), queued removals, then the observers (the physics system first: tickets,
 * {@code lastPose}, actors, all substeps; then tracking, ticket loading, Aeronautics' balloons, ...), then the
 * holding chunk map. Here the first such container tick in a server tick runs every level's container tick, in
 * {@code getAllLevels()} order, phase by phase:
 * <ol>
 *     <li>every level's sub-level ticks and removals;</li>
 *     <li>every level's physics system tick, its substep loop ({@code tickPipelinePhysics}) collected instead of run,
 *     then the collected loops interleaved, one native world step per substep (armed on the last pipeline, so every
 *     chart's contraption poses are uploaded first);</li>
 *     <li>every level's remaining observers and holding chunk map.</li>
 * </ol>
 * The other levels' own container ticks are skipped. So each level still sees exactly Sable's order (a fresh
 * sub-level's bounding box is set before the physics tickets read it; {@code lastPose} is taken right before its
 * physics, which Sable uses for ship velocity and to carry entities standing on ships). Only the moment changes: a
 * non-first level's Sable tick runs at the head of the first level's tick in the same server tick, before any
 * level's gameplay, instead of at the head of its own; forces queued by gameplay land in the next tick either way.
 * <p>
 * A paused level skips its physics phases, but its bodies keep moving with the shared world (logged once).
 */
public final class IPFusedPhysicsStep {
    private static final Logger LOGGER = LogUtils.getLogger();

    private record Entry(ServerLevel level, SubLevelPhysicsSystem system, ServerSubLevelContainer container) {
    }

    /**
     * Every level's pipeline is a chart of one shared native world, stepped once per substep. Cleared for every
     * pipeline but the last of a substep, whose {@code physicsTick} then does only its chart's upkeep
     * ({@code MixinSableRapierPipeline_OwnBackend}).
     */
    public static boolean stepWorld = true;

    private static final List<Entry> COLLECTED = new ArrayList<>();

    /**
     * A ship added to a level during an earlier level's part of the fused substeps (Cosmonautics builds a ship in deep
     * space from the Overworld's physics event). In Sable's own order that level's physics tick came after, and its
     * head took the ship's {@code lastPose}; here that head ran before the ship existed.
     */
    private static final class Late {
        final ServerSubLevel ship;
        final SubLevelPhysicsSystem target;
        boolean taken;

        Late(final ServerSubLevel ship, final SubLevelPhysicsSystem target) {
            this.ship = ship;
            this.target = target;
        }
    }

    private static final List<Late> LATE = new ArrayList<>();
    /** The entries of the fused substeps running now, else null. */
    private static @Nullable List<Entry> stepping;
    private static boolean driving;
    // Weak: singleplayer starts a new server per world in the same JVM, with tick counts restarting at 0.
    private static WeakReference<MinecraftServer> lastServer = new WeakReference<>(null);
    private static int lastTick = -1;
    private static boolean loggedPaused;
    private static boolean loggedSubsteps;

    private IPFusedPhysicsStep() {
    }

    /**
     * Head of {@code ServerSubLevelContainer.tick}.
     *
     * @return true to skip that tick (it ran, or runs now, inside the fused step)
     */
    public static boolean onContainerTick(final ServerSubLevelContainer container) {
        if (driving || !IPPhysicsBackend.isOwnBackendActive()) {
            return false;
        }

        final MinecraftServer server = container.getLevel().getServer();
        final int tick = server.getTickCount();
        if (server == lastServer.get() && tick == lastTick) {
            return true;
        }
        lastServer = new WeakReference<>(server);
        lastTick = tick;

        drive(server);
        return true;
    }

    /**
     * Head of {@code SubLevelPhysicsSystem.tickPipelinePhysics}.
     *
     * @return true to skip it: it runs later, interleaved with the other levels' loops
     */
    public static boolean collect(final SubLevelPhysicsSystem system, final ServerSubLevelContainer container) {
        if (!driving) {
            return false;
        }
        COLLECTED.add(new Entry(system.getLevel(), system, container));
        return true;
    }

    private static void drive(final MinecraftServer server) {
        driving = true;
        COLLECTED.clear();
        try {
            final List<ServerSubLevelContainer> containers = new ArrayList<>();
            for (final ServerLevel level : server.getAllLevels()) {
                final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
                if (container != null) {
                    containers.add(container);
                }
            }

            // Phase 1, as in SubLevelContainer.tick: the sub-levels' own ticks, then queued removals.
            for (final ServerSubLevelContainer container : containers) {
                container.getAllSubLevels().forEach(SubLevel::tick);
                container.processSubLevelRemovals();
            }

            // Phase 2: every level's physics system tick (substep loops collected), then the fused substeps.
            boolean anyPaused = false;
            for (final ServerSubLevelContainer container : containers) {
                for (final SubLevelObserver observer : observers(container)) {
                    if (observer instanceof final SubLevelPhysicsSystem system) {
                        anyPaused |= system.getPaused();
                        system.tick(container);
                    }
                }
            }

            if (anyPaused && !loggedPaused) {
                loggedPaused = true;
                LOGGER.info("[IPPhysics] a dimension has physics paused: its phases are skipped, but its bodies keep "
                        + "moving with the shared physics world (logged once)");
            }

            if (!COLLECTED.isEmpty()) {
                stepAll(List.copyOf(COLLECTED));
            }

            // Phase 3: the remaining observers in their order, then ServerSubLevelContainer.tick's holding map.
            for (final ServerSubLevelContainer container : containers) {
                for (final SubLevelObserver observer : observers(container)) {
                    if (!(observer instanceof SubLevelPhysicsSystem)) {
                        observer.tick(container);
                    }
                }
                container.getHoldingChunkMap().processChanges();
            }
        } finally {
            COLLECTED.clear();
            driving = false;
        }
    }

    private static List<SubLevelObserver> observers(final ServerSubLevelContainer container) {
        // A copy: an observer may add or remove observers while ticking.
        return List.copyOf(((IPSubLevelContainerAccessor) container).ip_getObservers());
    }

    /**
     * Tail of {@code SubLevelPhysicsSystem.onSubLevelAdded}: notes a ship added to {@code target}'s level while an
     * earlier level's phase of the fused substeps runs ({@link Late}).
     */
    public static void onSubLevelAdded(final SubLevelPhysicsSystem target, final SubLevel subLevel) {
        final List<Entry> entries = stepping;
        if (entries == null || !(subLevel instanceof final ServerSubLevel ship)) {
            return;
        }
        final int creator = indexOf(entries, SubLevelPhysicsSystem.currentlySteppingSystem);
        final int own = indexOf(entries, target);
        if (creator >= 0 && own > creator) {
            LATE.add(new Late(ship, target));
        }
    }

    private static int indexOf(final List<Entry> entries, @Nullable final SubLevelPhysicsSystem system) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).system() == system) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Takes the {@code lastPose} of the late ships of {@code system}'s level (all of them when null), as the head of
     * that level's physics tick would have in Sable's order: before its next phase here, or at the end of the step.
     * At the end their {@code lastPose} also gets their rotation point, which their first mass update may have set
     * since: the client starts a new ship from {@code lastPose} and pose, and extrapolates from the pair.
     */
    private static void takeLatePoses(@Nullable final SubLevelPhysicsSystem system) {
        for (final Late late : LATE) {
            if (late.ship.isRemoved() || (system != null && late.target != system)) {
                continue;
            }
            if (!late.taken) {
                late.taken = true;
                late.ship.updateLastPose();
                LOGGER.info("[IPPhysics] ship {} added to {} during another dimension's physics: its last pose taken as in Sable's order",
                        late.ship.getUniqueId(), late.ship.getLevel().dimension().location());
            }
            if (system == null && late.ship.lastPose() instanceof final Pose3d last) {
                last.rotationPoint().set(late.ship.logicalPose().rotationPoint());
            }
        }
    }

    private static void stepAll(final List<Entry> entries) {
        stepping = entries;
        try {
            stepAllInner(entries);
        } finally {
            stepping = null;
            takeLatePoses(null);
            LATE.clear();
        }
    }

    private static void stepAllInner(final List<Entry> entries) {
        final int substeps = entries.get(0).system().getConfig().substepsPerTick;
        if (!loggedSubsteps) {
            for (final Entry entry : entries) {
                if (entry.system().getConfig().substepsPerTick != substeps) {
                    loggedSubsteps = true;
                    LOGGER.warn("[IPPhysics] substeps per tick differ between dimensions; all use {} from {} (logged once)",
                            substeps, entries.get(0).level().dimension().location());
                    break;
                }
            }
        }
        final double timeStep = 1.0 / 20.0 / substeps;

        // The world step goes with the last of our pipelines (all of them, unless a level kept Sable's own).
        int armed = -1;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).system().getPipeline() instanceof RapierPhysicsPipeline) {
                armed = i;
            }
        }
        final int armedIndex = armed;

        final boolean hooks = IPSablePhysicsLoopHooks.any();
        for (final Entry entry : entries) {
            guarded(entry, () -> {
                if (hooks) {
                    IPSablePhysicsLoopHooks.before(Point.HEAD, entry.system(), entry.container(), null, timeStep, null);
                }
                entry.system().getPipeline().prePhysicsTicks();
            });
        }

        for (int substep = 0; substep < substeps; substep++) {
            for (final Entry entry : entries) {
                // As in Sable: currentSubstep is set before the phases (getPartialPhysicsTick reads it).
                ((IPSubLevelPhysicsSystemAccessor) entry.system()).ip_setCurrentSubstep(substep);
                guarded(entry, () -> preSubstep(entry, timeStep, hooks));
            }

            SubLevelPhysicsSystem.IN_PHYSICS_STEP = true;
            try {
                for (int i = 0; i < entries.size(); i++) {
                    final Entry entry = entries.get(i);
                    final boolean last = i == armedIndex;
                    guarded(entry, () -> {
                        stepWorld = last;
                        try {
                            if (hooks) {
                                IPSablePhysicsLoopHooks.before(Point.STEP, entry.system(), entry.container(), null, timeStep, null);
                            }
                            entry.system().getPipeline().physicsTick(timeStep);
                            if (hooks) {
                                IPSablePhysicsLoopHooks.after(Point.STEP, entry.system(), entry.container(), null, timeStep, null);
                            }
                        } finally {
                            stepWorld = true;
                        }
                    });
                }
            } finally {
                SubLevelPhysicsSystem.IN_PHYSICS_STEP = false;
            }

            for (final Entry entry : entries) {
                guarded(entry, () -> postSubstep(entry, timeStep, hooks));
            }
        }

        for (final Entry entry : entries) {
            guarded(entry, () -> entry.system().getPipeline().postPhysicsTicks());
            ((IPSubLevelPhysicsSystemAccessor) entry.system()).ip_setCurrentSubstep(substeps);
            if (hooks) {
                guarded(entry, () -> IPSablePhysicsLoopHooks.after(Point.TAIL, entry.system(), entry.container(), null, timeStep, null));
            }
        }
    }

    /**
     * The first half of one iteration of Sable's {@code tickPipelinePhysics} loop, up to the pipeline step, with other
     * mods' hooks into that loop at the same calls ({@link IPSablePhysicsLoopHooks}).
     */
    private static void preSubstep(final Entry entry, final double timeStep, final boolean hooks) {
        final SubLevelPhysicsSystem system = entry.system();
        final ServerSubLevelContainer container = entry.container();

        for (final ServerSubLevel subLevel : container.getAllSubLevels()) {
            if (subLevel.isRemoved()) continue;
            if (hooks) IPSablePhysicsLoopHooks.before(Point.BEGIN, system, container, subLevel, timeStep, null);
            subLevel.prePhysicsTickBegin();
            if (hooks) IPSablePhysicsLoopHooks.after(Point.BEGIN, system, container, subLevel, timeStep, null);
        }

        for (final ServerSubLevel subLevel : container.getAllSubLevels()) {
            if (subLevel.isRemoved()) continue;
            if (hooks) IPSablePhysicsLoopHooks.before(Point.MASS, system, container, subLevel, timeStep, null);
            subLevel.updateMergedMassData((float) system.getPartialPhysicsTick());
            if (hooks) IPSablePhysicsLoopHooks.after(Point.MASS, system, container, subLevel, timeStep, null);
        }

        for (final ServerSubLevel subLevel : container.getAllSubLevels()) {
            if (subLevel.isRemoved()) continue;
            if (hooks) IPSablePhysicsLoopHooks.before(Point.PRE, system, container, subLevel, timeStep, null);
            subLevel.prePhysicsTick(system, system.getPhysicsHandle(subLevel), timeStep);
            if (hooks) IPSablePhysicsLoopHooks.after(Point.PRE, system, container, subLevel, timeStep, null);
        }

        if (hooks) IPSablePhysicsLoopHooks.before(Point.PRE_EVENT, system, container, null, timeStep, null);
        SableEventPublishPlatform.INSTANCE.prePhysicsTick(system, timeStep);
        if (hooks) IPSablePhysicsLoopHooks.after(Point.PRE_EVENT, system, container, null, timeStep, null);

        for (final ServerSubLevel subLevel : container.getAllSubLevels()) {
            if (subLevel.isRemoved()) continue;
            if (hooks) IPSablePhysicsLoopHooks.before(Point.FORCES, system, container, subLevel, timeStep, null);
            subLevel.applyQueuedForces(system, system.getPhysicsHandle(subLevel), timeStep);
            if (hooks) IPSablePhysicsLoopHooks.after(Point.FORCES, system, container, subLevel, timeStep, null);
        }
    }

    /**
     * The second half of one iteration of Sable's {@code tickPipelinePhysics} loop, after the pipeline step.
     */
    private static void postSubstep(final Entry entry, final double timeStep, final boolean hooks) {
        final SubLevelPhysicsSystem system = entry.system();
        final ServerSubLevelContainer container = entry.container();
        final IPSubLevelPhysicsSystemAccessor access = (IPSubLevelPhysicsSystemAccessor) system;

        if (hooks) IPSablePhysicsLoopHooks.before(Point.REMOVALS, system, container, null, timeStep, null);
        container.processSubLevelRemovals();
        if (hooks) IPSablePhysicsLoopHooks.after(Point.REMOVALS, system, container, null, timeStep, null);
        if (hooks) IPSablePhysicsLoopHooks.before(Point.POSES, system, container, null, timeStep, null);
        access.ip_updateAllPoses(container);
        if (hooks) IPSablePhysicsLoopHooks.after(Point.POSES, system, container, null, timeStep, null);

        final Collection<ArbitraryPhysicsObject> wakeUps = access.ip_getQueuedWakeUps();
        for (final ArbitraryPhysicsObject object : wakeUps) {
            if (hooks) IPSablePhysicsLoopHooks.before(Point.WAKE, system, container, null, timeStep, object);
            object.wakeUp();
            if (hooks) IPSablePhysicsLoopHooks.after(Point.WAKE, system, container, null, timeStep, object);
        }
        wakeUps.clear();

        if (hooks) IPSablePhysicsLoopHooks.before(Point.POST_EVENT, system, container, null, timeStep, null);
        SableEventPublishPlatform.INSTANCE.postPhysicsTick(system, timeStep);
        if (hooks) IPSablePhysicsLoopHooks.after(Point.POST_EVENT, system, container, null, timeStep, null);
    }

    /**
     * Sable's crash report for its physics tick, naming the level whose phase failed.
     */
    private static void guarded(final Entry entry, final Runnable phase) {
        if (!LATE.isEmpty()) {
            takeLatePoses(entry.system());
        }
        SubLevelPhysicsSystem.currentlySteppingSystem = entry.system();
        try {
            phase.run();
        } catch (final Exception e) {
            final CrashReport crashReport = CrashReport.forThrowable(e, "Sable ticking physics (fused step)");
            final CrashReportCategory category = crashReport.addCategory("Current physics state");
            category.setDetail("Dimension", entry.level().dimension());
            throw new ReportedException(crashReport);
        } finally {
            SubLevelPhysicsSystem.currentlySteppingSystem = null;
        }
    }
}
