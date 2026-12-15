/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.ducks.IEWorld;
import qouteall.imm_ptl.core.portal.Portal;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Mods that tick entities on worker threads (Async) would tick portals there too, several at once. A portal's server
 * tick teleports entities to other dimensions, changes shared maps (ship-mounted portals, framed portal blocks) and
 * places blocks, all of which assume the level's own thread. A portal reached off that thread is ticked later, on the
 * level's thread after the level's tick, when no worker runs ({@code MixinServerLevel.onTickNonPassenger}).
 */
public final class IPParallelEntityTicks {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<ServerLevel, Queue<Portal>> DEFERRED = new ConcurrentHashMap<>();
    private static volatile boolean deferredSaid;
    /** Async's {@code ParallelProcessor.isServerExecutionThread()}: whether this thread is one of its entity workers. */
    private static @Nullable MethodHandle asyncWorkerCheck;
    private static volatile boolean asyncWorkerCheckDone;

    private IPParallelEntityTicks() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(LevelTickEvent.Post.class, event -> {
            if (event.getLevel() instanceof final ServerLevel level) {
                runDeferred(level);
            }
        });
        NeoForge.EVENT_BUS.addListener(LevelEvent.Unload.class, event -> {
            if (event.getLevel() instanceof final ServerLevel level) {
                DEFERRED.remove(level);
            }
        });
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> DEFERRED.clear());
    }

    /** Whether the entity is a portal ticked off its level's thread: then it is queued and its tick must be skipped now. */
    public static boolean deferIfOffThread(final ServerLevel level, final Entity entity) {
        if (!(entity instanceof final Portal portal) || ((IEWorld) level).portal_getThread() == Thread.currentThread()) {
            return false;
        }
        DEFERRED.computeIfAbsent(level, key -> new ConcurrentLinkedQueue<>()).add(portal);
        if (!deferredSaid) {
            deferredSaid = true;
            LOGGER.info("[IPR] Portals are ticked off their level's thread (by {}): they tick on the level's thread "
                + "after its tick instead", Thread.currentThread().getName());
        }
        return true;
    }

    private static void runDeferred(final ServerLevel level) {
        final Queue<Portal> queue = DEFERRED.get(level);
        if (queue == null) {
            return;
        }
        Portal portal;
        while ((portal = queue.poll()) != null) {
            if (!portal.isRemoved() && portal.level() == level) {
                level.guardEntityTick(level::tickNonPassenger, portal);
            }
        }
    }

    /**
     * Whether this thread is an entity worker of Async. Those tick entities while the level's thread waits for them, and
     * entity tracking reaches {@code PacketRedirection} from them under Async's own lock, where the redirection (kept
     * per thread) is right, so its thread check does not apply there.
     */
    public static boolean isParallelEntityWorker() {
        if (!asyncWorkerCheckDone) {
            asyncWorkerCheck = findAsyncWorkerCheck();
            asyncWorkerCheckDone = true;
        }
        if (asyncWorkerCheck == null) {
            return false;
        }
        try {
            return (boolean) asyncWorkerCheck.invokeExact();
        }
        catch (final Throwable e) {
            return false;
        }
    }

    private static @Nullable MethodHandle findAsyncWorkerCheck() {
        if (!ModList.get().isLoaded("async")) {
            return null;
        }
        try {
            final Class<?> processor = Class.forName("com.axalotl.async.common.ParallelProcessor", false,
                IPParallelEntityTicks.class.getClassLoader());
            return MethodHandles.publicLookup().findStatic(processor, "isServerExecutionThread",
                MethodType.methodType(boolean.class));
        }
        catch (final ReflectiveOperationException | LinkageError e) {
            LOGGER.warn("[IPR] Async is loaded but its worker check was not found ({}): portal packet redirection "
                + "from its workers will be logged as off-thread", e.toString());
            return null;
        }
    }
}
