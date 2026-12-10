/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.access;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.logging.LogUtils;
import iprevamped.api.PortalAccessQueryEvent;
import iprevamped.api.PortalAccessTarget;
import iprevamped.api.PortalCreationEvent;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import qouteall.imm_ptl.core.compat.IPRevampedIds;

/**
 * The access rule files of the loaded datapacks ({@link IPAccessRule}), and our built-in listener of
 * {@code PortalAccessQueryEvent} that answers from them: a rule closes its target for an entity until its requirement
 * holds. Non-players are judged by the player they belong to (a thrown or dropped item's thrower, a projectile's or a
 * tamed animal's owner, a leashed mob's holder) when the rule says {@code entities: all}, else by the world alone; with
 * {@code entities: players} they pass. The {@code create} gate answers {@code PortalCreationEvent} the same way, for the
 * player it is judged by. With no rule files these listeners return at once.
 */
final class IPAccessRuleBook {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String DIRECTORY = IPRevampedIds.MOD_ID + "/access";

    private static volatile List<IPAccessRule> rules = List.of();
    private static volatile List<String> errors = List.of();

    private IPAccessRuleBook() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener(AddReloadListenerEvent.class, event -> event.addListener(new Loader(event.getRegistryAccess())));
        NeoForge.EVENT_BUS.addListener(PortalAccessQueryEvent.class, IPAccessRuleBook::onQuery);
        NeoForge.EVENT_BUS.addListener(PortalCreationEvent.class, IPAccessRuleBook::onCreation);
        NeoForge.EVENT_BUS.addListener(ServerStartedEvent.class, event -> warnUnconnected(event.getServer()));
    }

    static List<IPAccessRule> rules() {
        return rules;
    }

    static List<String> errors() {
        return errors;
    }

    private static void onQuery(final PortalAccessQueryEvent event) {
        final List<IPAccessRule> loaded = rules;
        if (loaded.isEmpty() || event.isClosed()) {
            return;
        }
        final Entity entity = event.entity();
        final MinecraftServer server = entity.getServer();
        if (server == null) {
            return;
        }
        final IPAccessRule closing = closing(loaded, entity, event, server);
        if (closing != null) {
            event.close(closing.message());
        }
    }

    @Nullable
    private static IPAccessRule closing(final List<IPAccessRule> loaded, final Entity entity, final PortalAccessQueryEvent event,
                                        final MinecraftServer server) {
        for (final IPAccessRule rule : loaded) {
            if (rule.gatesEnter() && rule.matches(event.target(), entity.level().dimension(), server) && closes(rule, entity, server)) {
                return rule;
            }
        }
        return null;
    }

    /** Whether {@code rule} (already about the target) keeps {@code entity} out now. */
    static boolean closes(final IPAccessRule rule, final Entity entity, final MinecraftServer server) {
        if (!(entity instanceof Player) && !rule.allEntities()) {
            return false;
        }
        return closesFor(rule, entity instanceof final ServerPlayer player ? player : playerOf(entity), server);
    }

    /** Whether {@code rule} holds against {@code judged} (null: the world alone, player requirements unmet). */
    private static boolean closesFor(final IPAccessRule rule, @Nullable final ServerPlayer judged, final MinecraftServer server) {
        if (judged != null && rule.bypassCreative() && (judged.isCreative() || judged.isSpectator())) {
            return false;
        }
        return rule.unlock() == null || !rule.unlock().test(judged, server);
    }

    /** Our rules' {@code create} gate. */
    private static void onCreation(final PortalCreationEvent event) {
        final List<IPAccessRule> loaded = rules;
        if (loaded.isEmpty() || event.isCanceled()) {
            return;
        }
        final MinecraftServer server = event.level().getServer();
        final PortalAccessTarget target = PortalAccessTarget.kind(event.destination(),
            event.generation() == null ? null : event.generation().toString(), false);
        for (final IPAccessRule rule : loaded) {
            if (rule.gatesCreate() && rule.matches(target, event.level().dimension(), server) && closesFor(rule, event.player(), server)) {
                event.setCanceled(true);
                event.setMessage(rule.message());
                return;
            }
        }
    }

    /** The online player a non-player belongs to, or null. */
    @Nullable
    private static ServerPlayer playerOf(final Entity entity) {
        Entity owner = null;
        if (entity instanceof final TraceableEntity traceable) {
            owner = traceable.getOwner();
        } else if (entity instanceof final OwnableEntity ownable) {
            owner = ownable.getOwner();
        }
        if (owner == null && entity instanceof final Leashable leashable) {
            owner = leashable.getLeashHolder();
        }
        return owner instanceof final ServerPlayer player ? player : null;
    }

    private static void warnUnconnected(final MinecraftServer server) {
        for (final IPAccessRule rule : rules) {
            if (rule.kind() == IPAccessRule.Kind.STACK_SIDE && rule.otherSide(server) == null) {
                LOGGER.warn("[IPAccess] rule {}: the {} is not connected in this world's dimension stack; the rule does nothing",
                    rule.id(), rule.describeTarget());
            }
        }
    }

    private static final class Loader extends SimpleJsonResourceReloadListener {
        private final RegistryAccess registries;

        Loader(final RegistryAccess registries) {
            super(new Gson(), DIRECTORY);
            this.registries = registries;
        }

        @Override
        protected void apply(final Map<ResourceLocation, JsonElement> files, final ResourceManager manager, final ProfilerFiller profiler) {
            final List<IPAccessRule> parsed = new ArrayList<>();
            final List<String> failed = new ArrayList<>();
            for (final Map.Entry<ResourceLocation, JsonElement> file : files.entrySet()) {
                try {
                    parsed.add(IPAccessRule.parse(file.getKey(), file.getValue(), this.registries));
                } catch (final RuntimeException e) {
                    final String error = file.getKey() + ": " + e.getMessage();
                    failed.add(error);
                    LOGGER.error("[IPAccess] rule {} not loaded: {}", file.getKey(), e.getMessage());
                }
            }
            rules = List.copyOf(parsed);
            errors = List.copyOf(failed);
            if (!parsed.isEmpty() || !failed.isEmpty()) {
                LOGGER.info("[IPAccess] {} access rule(s) loaded{}", parsed.size(), failed.isEmpty() ? "" : ", " + failed.size() + " with errors");
            }
        }
    }
}
