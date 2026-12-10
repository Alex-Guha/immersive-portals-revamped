/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.access;

import com.mojang.logging.LogUtils;
import iprevamped.api.PortalAccessQueryEvent;
import iprevamped.api.PortalAccessTarget;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.q_misc_util.api.McRemoteProcedureCall;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Behind {@code iprevamped.api.IPPortalAccessAPI}: {@link PortalAccessQueryEvent}, asked ahead. Each online player has a
 * closed set (the targets the query closes for them: every dimension, and the kinds of portal within
 * {@value #NEAR} blocks and the global portals of their level), rebuilt on login, dimension change, an advancement,
 * {@code /reload}, a mod's {@code refresh} and every {@value #POLL_TICKS} ticks, and sent to the player's client when it
 * changes. With it the client neither predicts a closed crossing nor draws a closed portal ({@link IPPortalAccessClient}),
 * and {@link IPPortalAccess#allows} keeps the player out of the portal on both sides. No promise: the API is the promise.
 */
public final class IPPortalAccessRules {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final int POLL_TICKS = 20;
    /** How far [blocks] from a player portals count for their closed set. */
    static final double NEAR = 96.0;
    private static final String CLIENT = "qouteall.imm_ptl.core.compat.access.IPPortalAccessClient.RemoteCallables.";

    /** Server thread only: per player, the closed targets and what to tell them (null: our generic message). */
    private static final Map<UUID, Map<PortalAccessTarget, Component>> CLOSED_FOR = new HashMap<>();
    /** Server thread only: players to rebuild at the next tick. */
    private static final Set<UUID> DIRTY = new HashSet<>();
    private static boolean warned;

    /** Client thread only: what the server last sent for the local player, and which player that is. */
    private static volatile Set<PortalAccessTarget> clientClosed = Set.of();
    @Nullable
    private static volatile UUID clientPlayer;

    private IPPortalAccessRules() {
    }

    public static void init() {
        IPAccessRuleBook.init();
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> tick(event.getServer()));
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, event -> {
            if (event.getEntity() instanceof final ServerPlayer player) {
                CLOSED_FOR.remove(player.getUUID());
                rebuild(player, true);
            }
        });
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedOutEvent.class, event -> {
            CLOSED_FOR.remove(event.getEntity().getUUID());
            DIRTY.remove(event.getEntity().getUUID());
        });
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerChangedDimensionEvent.class, event -> DIRTY.add(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener(AdvancementEvent.AdvancementEarnEvent.class, event -> DIRTY.add(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener(OnDatapackSyncEvent.class, event -> {
            for (final ServerPlayer player : event.getPlayerList().getPlayers()) {
                DIRTY.add(player.getUUID());
            }
        });
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> {
            CLOSED_FOR.clear();
            DIRTY.clear();
        });
    }

    private static void tick(final MinecraftServer server) {
        final boolean poll = server.getTickCount() % POLL_TICKS == 0;
        if (!poll && DIRTY.isEmpty()) {
            return;
        }
        for (final ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (poll || DIRTY.contains(player.getUUID())) {
                rebuild(player, false);
            }
        }
        DIRTY.clear();
    }

    public static void refresh(final ServerPlayer player) {
        rebuild(player, false);
    }

    public static void refreshAll(final MinecraftServer server) {
        for (final ServerPlayer player : server.getPlayerList().getPlayers()) {
            rebuild(player, false);
        }
    }

    /**
     * Asks {@link PortalAccessQueryEvent} now. A listener that throws counts as open (logged once).
     *
     * @return null when open, else what to tell the entity
     */
    @Nullable
    public static Component query(final Entity entity, final PortalAccessTarget target) {
        final PortalAccessQueryEvent event;
        try {
            event = NeoForge.EVENT_BUS.post(new PortalAccessQueryEvent(entity, target));
        } catch (final RuntimeException e) {
            if (!warned) {
                warned = true;
                LOGGER.error("[IPAccess] a portal access query listener threw (logged once); counted as open", e);
            }
            return null;
        }
        if (!event.isClosed()) {
            return null;
        }
        return event.message() != null ? event.message() : IPPortalAccess.closedMessage(target.destination());
    }

    public static boolean isClosed(final Entity entity, final PortalAccessTarget target) {
        if (entity.level().isClientSide()) {
            return entity.getUUID().equals(clientPlayer) && closesOnClient(target);
        }
        return query(entity, target) != null;
    }

    /**
     * @return what to tell {@code entity}, a player, when its closed set closes {@code portal}; null when it does not
     * (or {@code entity} is not a player, or on the client for another than the local player)
     */
    @Nullable
    static Component closedBySet(final Entity entity, final Portal portal) {
        if (portal.getDestDim() == null) {
            return null;
        }
        if (entity.level().isClientSide()) {
            if (!entity.getUUID().equals(clientPlayer)) {
                return null;
            }
            return closesOnClient(PortalAccessTarget.of(portal)) ? Component.empty() : null;
        }
        final Map<PortalAccessTarget, Component> closed = CLOSED_FOR.get(entity.getUUID());
        if (closed == null || closed.isEmpty()) {
            return null;
        }
        final Component byKind = closed.get(PortalAccessTarget.of(portal));
        return byKind != null ? byKind : closed.get(PortalAccessTarget.dimension(portal.getDestDim()));
    }

    /** Client: whether the local player's closed set closes portals of {@code target}'s kind (or its dimension). */
    static boolean closesOnClient(final PortalAccessTarget target) {
        final Set<PortalAccessTarget> closed = clientClosed;
        return !closed.isEmpty() && (closed.contains(target) || closed.contains(PortalAccessTarget.dimension(target.destination())));
    }

    private static void rebuild(final ServerPlayer player, final boolean alwaysSend) {
        final Set<PortalAccessTarget> asked = new LinkedHashSet<>();
        for (final ServerLevel level : player.server.getAllLevels()) {
            asked.add(PortalAccessTarget.dimension(level.dimension()));
        }
        final Level level = player.level();
        for (final Portal portal : level.getEntitiesOfClass(Portal.class, player.getBoundingBox().inflate(NEAR))) {
            if (portal.getDestDim() != null) {
                asked.add(PortalAccessTarget.of(portal));
            }
        }
        for (final Portal portal : GlobalPortalStorage.getGlobalPortals(level)) {
            if (portal.getDestDim() != null) {
                asked.add(PortalAccessTarget.of(portal));
            }
        }
        final Map<PortalAccessTarget, Component> closed = new HashMap<>();
        for (final PortalAccessTarget target : asked) {
            final Component message = query(player, target);
            if (message != null) {
                closed.put(target, message);
            }
        }
        final Map<PortalAccessTarget, Component> old = CLOSED_FOR.put(player.getUUID(), closed);
        if (alwaysSend || old == null || !old.keySet().equals(closed.keySet())) {
            McRemoteProcedureCall.tellClientToInvoke(player, CLIENT + "closedSet", player.getUUID(), write(closed.keySet()));
            if (!closed.isEmpty() || (old != null && !old.isEmpty())) {
                LOGGER.info("[IPAccess] closed for {}: {}", player.getName().getString(), closed.isEmpty() ? "nothing" : closed.keySet());
            }
        }
    }

    private static CompoundTag write(final Set<PortalAccessTarget> targets) {
        final ListTag list = new ListTag();
        for (final PortalAccessTarget target : targets) {
            final CompoundTag entry = new CompoundTag();
            entry.putString("dim", target.destination().location().toString());
            if (target.isAnyPortal()) {
                entry.putBoolean("any", true);
            } else {
                if (target.portalTag() != null) {
                    entry.putString("tag", target.portalTag());
                }
                entry.putBoolean("stack", target.isStackSide());
            }
            list.add(entry);
        }
        final CompoundTag tag = new CompoundTag();
        tag.put("closed", list);
        return tag;
    }

    /** Client: the server's closed set for {@code player}, the local player. */
    static void receive(final UUID player, final CompoundTag tag) {
        final Set<PortalAccessTarget> closed = new HashSet<>();
        for (final Tag element : tag.getList("closed", Tag.TAG_COMPOUND)) {
            final CompoundTag entry = (CompoundTag) element;
            final ResourceLocation id = ResourceLocation.tryParse(entry.getString("dim"));
            if (id == null) {
                continue;
            }
            final ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, id);
            closed.add(entry.getBoolean("any") ? PortalAccessTarget.dimension(dimension)
                    : PortalAccessTarget.kind(dimension, entry.contains("tag") ? entry.getString("tag") : null, entry.getBoolean("stack")));
        }
        clientPlayer = player;
        clientClosed = Set.copyOf(closed);
    }

    /** For tests: the closed set the server holds for {@code player}. */
    static List<PortalAccessTarget> closedTargets(final ServerPlayer player) {
        final Map<PortalAccessTarget, Component> closed = CLOSED_FOR.get(player.getUUID());
        return closed == null ? List.of() : List.copyOf(closed.keySet());
    }
}
