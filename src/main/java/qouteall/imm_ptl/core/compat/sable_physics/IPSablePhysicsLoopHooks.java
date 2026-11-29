/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_physics;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.physics.object.ArbitraryPhysicsObject;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Other mods' injections into Sable's per-level physics loop ({@code SubLevelPhysicsSystem.tickPipelinePhysics}),
 * run at the same points of the fused step, which replaces that loop (Cosmonautics hands a deep-space ship's
 * velocity to its orbit after {@code applyQueuedForces}).
 * <p>
 * Mixin merges each handler into {@code SubLevelPhysicsSystem} as a method marked {@code @MixinMerged(mixin = ...)},
 * without its {@code @Inject}; that annotation is read from the mixin class's own bytes. A handler is run here when
 * it is an {@code @Inject} at {@code HEAD}, {@code TAIL}/{@code RETURN} or before or after one of the calls the
 * fused step also makes, and every parameter after its {@code CallbackInfo} is a local the loop has there (the
 * sub-level, the substep's time step, a woken object). Any other hook into the loop is logged once as not run.
 */
public final class IPSablePhysicsLoopHooks {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String LOOP = "tickPipelinePhysics";
    private static final String MIXIN_MERGED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String OUR_MIXINS = "qouteall.";

    /** Where in the loop a handler runs: the call it is placed at, or the loop's head and end. */
    public enum Point {
        HEAD(null, null),
        TAIL(null, null),
        BEGIN("dev/ryanhcode/sable/sublevel/ServerSubLevel", "prePhysicsTickBegin"),
        MASS("dev/ryanhcode/sable/sublevel/ServerSubLevel", "updateMergedMassData"),
        PRE("dev/ryanhcode/sable/sublevel/ServerSubLevel", "prePhysicsTick"),
        PRE_EVENT("dev/ryanhcode/sable/platform/SableEventPublishPlatform", "prePhysicsTick"),
        FORCES("dev/ryanhcode/sable/sublevel/ServerSubLevel", "applyQueuedForces"),
        STEP("dev/ryanhcode/sable/api/physics/PhysicsPipeline", "physicsTick"),
        REMOVALS("dev/ryanhcode/sable/api/sublevel/ServerSubLevelContainer", "processSubLevelRemovals"),
        POSES("dev/ryanhcode/sable/sublevel/system/SubLevelPhysicsSystem", "updateAllPoses"),
        WAKE("dev/ryanhcode/sable/api/physics/object/ArbitraryPhysicsObject", "wakeUp"),
        POST_EVENT("dev/ryanhcode/sable/platform/SableEventPublishPlatform", "postPhysicsTick");

        private final @Nullable String owner;
        private final @Nullable String name;

        Point(final @Nullable String owner, final @Nullable String name) {
            this.owner = owner;
            this.name = name;
        }
    }

    private enum Arg { CONTAINER, CALLBACK, SUB_LEVEL, TIME_STEP, OBJECT }

    private record Hook(Method method, Arg[] args, String source) {
    }

    private static final Map<Point, List<Hook>> BEFORE = new EnumMap<>(Point.class);
    private static final Map<Point, List<Hook>> AFTER = new EnumMap<>(Point.class);
    private static volatile boolean scanned;
    private static boolean any;

    private IPSablePhysicsLoopHooks() {
    }

    /** True when some other mod hooks Sable's loop at a point this class runs; the fused step skips the calls otherwise. */
    public static boolean any() {
        scanOnce();
        return any;
    }

    public static void before(final Point point, final SubLevelPhysicsSystem system, final ServerSubLevelContainer container,
                              final @Nullable ServerSubLevel subLevel, final double timeStep, final @Nullable ArbitraryPhysicsObject object) {
        run(BEFORE.get(point), system, container, subLevel, timeStep, object);
    }

    public static void after(final Point point, final SubLevelPhysicsSystem system, final ServerSubLevelContainer container,
                             final @Nullable ServerSubLevel subLevel, final double timeStep, final @Nullable ArbitraryPhysicsObject object) {
        run(AFTER.get(point), system, container, subLevel, timeStep, object);
    }

    private static void run(final @Nullable List<Hook> hooks, final SubLevelPhysicsSystem system, final ServerSubLevelContainer container,
                            final @Nullable ServerSubLevel subLevel, final double timeStep, final @Nullable ArbitraryPhysicsObject object) {
        if (hooks == null) {
            return;
        }
        for (final Hook hook : hooks) {
            final Object[] values = new Object[hook.args().length];
            for (int i = 0; i < values.length; i++) {
                values[i] = switch (hook.args()[i]) {
                    case CONTAINER -> container;
                    case CALLBACK -> new CallbackInfo(LOOP, false);
                    case SUB_LEVEL -> subLevel;
                    case TIME_STEP -> timeStep;
                    case OBJECT -> object;
                };
            }
            try {
                hook.method().invoke(system, values);
            } catch (final ReflectiveOperationException e) {
                final Throwable cause = e.getCause() != null ? e.getCause() : e;
                if (cause instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new IllegalStateException(hook.source() + " failed in the fused physics step", cause);
            }
        }
    }

    private static synchronized void scanOnce() {
        if (scanned) {
            return;
        }
        scanned = true;
        for (final Method method : SubLevelPhysicsSystem.class.getDeclaredMethods()) {
            final String mixin = mergedFrom(method);
            if (mixin == null || mixin.startsWith(OUR_MIXINS)) {
                continue;
            }
            try {
                place(method, mixin);
            } catch (final Exception e) {
                LOGGER.warn("[IPPhysics] could not read {} (merged as {}); if it hooks Sable's physics loop, it does not run with our physics",
                        mixin, method.getName(), e);
            }
        }
        any = !BEFORE.isEmpty() || !AFTER.isEmpty();
    }

    private static @Nullable String mergedFrom(final Method method) {
        for (final var annotation : method.getDeclaredAnnotations()) {
            if (annotation.annotationType().getName().equals("org.spongepowered.asm.mixin.transformer.meta.MixinMerged")) {
                try {
                    return (String) annotation.annotationType().getMethod("mixin").invoke(annotation);
                } catch (final ReflectiveOperationException e) {
                    return null;
                }
            }
        }
        return null;
    }

    /** Finds the handler's {@code @Inject} in its mixin class and files it under its point, or logs why it cannot run. */
    private static void place(final Method method, final String mixin) throws Exception {
        // A merged handler is named handler$<id>$<mod id>$<name in the mixin> (Mixin's injector naming).
        final String[] parts = method.getName().split("\\$");
        if (parts.length < 4 || !parts[0].equals("handler")) {
            return; // not an injector handler (an accessor, a @Unique helper, ...)
        }
        final String modId = parts[2];
        final String original = parts[parts.length - 1];
        final ClassNode node = readMixin(mixin, modId);
        if (node == null) {
            LOGGER.warn("[IPPhysics] {} ({}): its mixin class could not be read; if it hooks Sable's physics loop, it does not run with our physics",
                    mixin, modId);
            return;
        }
        for (final MethodNode candidate : node.methods) {
            if (!candidate.name.equals(original)) {
                continue;
            }
            final AnnotationNode injector = injector(candidate);
            if (injector == null) {
                if (targetsLoop(candidate)) {
                    notRun(mixin, modId, original, "an injector other than @Inject");
                }
                return;
            }
            if (!listValue(injector, "method").stream().anyMatch(m -> ((String) m).startsWith(LOOP))) {
                return; // another method of the physics system: it still runs where Sable calls it
            }
            file(method, mixin, modId, original, injector);
            return;
        }
    }

    private static void file(final Method method, final String mixin, final String modId, final String original,
                             final AnnotationNode injector) {
        final List<Object> ats = listValue(injector, "at");
        if (ats.size() != 1) {
            notRun(mixin, modId, original, "more than one @At");
            return;
        }
        final AnnotationNode at = (AnnotationNode) ats.get(0);
        final String value = (String) value(at, "value");
        final String target = (String) value(at, "target");
        final String[] shift = (String[]) value(at, "shift");
        final boolean afterCall = shift != null && shift[1].equals("AFTER");
        if (shift != null && !shift[1].equals("AFTER") && !shift[1].equals("BEFORE")) {
            notRun(mixin, modId, original, "shift " + shift[1]);
            return;
        }

        final Point point;
        final Map<Point, List<Hook>> table;
        if ("HEAD".equals(value)) {
            point = Point.HEAD;
            table = BEFORE;
        } else if ("TAIL".equals(value) || "RETURN".equals(value)) {
            point = Point.TAIL;
            table = AFTER;
        } else if ("INVOKE".equals(value) && target != null) {
            point = pointOf(target);
            table = afterCall ? AFTER : BEFORE;
        } else {
            point = null;
            table = null;
        }
        if (point == null) {
            notRun(mixin, modId, original, "at " + value + (target != null ? " " + target : ""));
            return;
        }

        final Class<?>[] types = method.getParameterTypes();
        final Arg[] args = new Arg[types.length];
        for (int i = 0; i < types.length; i++) {
            final Class<?> type = types[i];
            final Arg arg;
            if (i == 0 && ServerSubLevelContainer.class.isAssignableFrom(type)) {
                arg = Arg.CONTAINER;
            } else if (CallbackInfo.class.isAssignableFrom(type)) {
                arg = Arg.CALLBACK;
            } else if (type == ServerSubLevel.class && hasSubLevel(point)) {
                arg = Arg.SUB_LEVEL;
            } else if (type == double.class && point != Point.HEAD && point != Point.TAIL) {
                arg = Arg.TIME_STEP;
            } else if (type == ArbitraryPhysicsObject.class && point == Point.WAKE) {
                arg = Arg.OBJECT;
            } else {
                notRun(mixin, modId, original, "a parameter of type " + type.getSimpleName() + " at " + point);
                return;
            }
            args[i] = arg;
        }
        method.setAccessible(true);
        table.computeIfAbsent(point, p -> new ArrayList<>()).add(new Hook(method, args, mixin + "." + original));
        LOGGER.info("[IPPhysics] {} ({}) hooks Sable's physics loop {} {}: run there in the fused step",
                mixin, modId, table == AFTER ? "after" : "before", point);
    }

    private static boolean hasSubLevel(final Point point) {
        return point == Point.BEGIN || point == Point.MASS || point == Point.PRE || point == Point.FORCES;
    }

    private static @Nullable Point pointOf(final String target) {
        final int semicolon = target.indexOf(';');
        final int paren = target.indexOf('(');
        if (!target.startsWith("L") || semicolon < 0 || paren < semicolon) {
            return null;
        }
        final String owner = target.substring(1, semicolon);
        final String name = target.substring(semicolon + 1, paren);
        for (final Point point : Point.values()) {
            if (name.equals(point.name) && owner.equals(point.owner)) {
                return point;
            }
        }
        return null;
    }

    private static void notRun(final String mixin, final String modId, final String handler, final String why) {
        LOGGER.warn("[IPPhysics] {}.{} ({}) hooks Sable's physics loop with {}: it does not run with our physics",
                mixin, handler, modId, why);
    }

    private static boolean targetsLoop(final MethodNode candidate) {
        if (candidate.visibleAnnotations == null && candidate.invisibleAnnotations == null) {
            return false;
        }
        final List<AnnotationNode> all = new ArrayList<>();
        if (candidate.visibleAnnotations != null) all.addAll(candidate.visibleAnnotations);
        if (candidate.invisibleAnnotations != null) all.addAll(candidate.invisibleAnnotations);
        for (final AnnotationNode annotation : all) {
            if (listValue(annotation, "method").stream().anyMatch(m -> m instanceof String s && s.startsWith(LOOP))) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable AnnotationNode injector(final MethodNode candidate) {
        final List<AnnotationNode> all = new ArrayList<>();
        if (candidate.visibleAnnotations != null) all.addAll(candidate.visibleAnnotations);
        if (candidate.invisibleAnnotations != null) all.addAll(candidate.invisibleAnnotations);
        for (final AnnotationNode annotation : all) {
            if (annotation.desc.equals(INJECT)) {
                return annotation;
            }
        }
        return null;
    }

    private static @Nullable Object value(final AnnotationNode annotation, final String key) {
        if (annotation.values == null) {
            return null;
        }
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) {
                return annotation.values.get(i + 1);
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> listValue(final AnnotationNode annotation, final String key) {
        final Object value = value(annotation, key);
        return value instanceof List<?> list ? (List<Object>) list : List.of();
    }

    /** The mixin class's bytes: through the class loader, else from its mod's file. */
    private static @Nullable ClassNode readMixin(final String mixin, final String modId) throws Exception {
        final String path = mixin.replace('.', '/') + ".class";
        byte[] bytes = null;
        try (InputStream in = SubLevelPhysicsSystem.class.getClassLoader().getResourceAsStream(path)) {
            if (in != null) {
                bytes = in.readAllBytes();
            }
        }
        if (bytes == null) {
            final var file = ModList.get().getModFileById(modId);
            if (file != null) {
                final Path found = file.getFile().findResource(path.split("/"));
                if (Files.exists(found)) {
                    bytes = Files.readAllBytes(found);
                }
            }
        }
        if (bytes == null) {
            return null;
        }
        final ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }
}
