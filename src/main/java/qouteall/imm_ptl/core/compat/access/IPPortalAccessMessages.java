/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.access;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * What a refused crossing tells ({@link IPPortalAccess}), and whom: the refused player on the action bar and the log, at
 * most once in {@link #TELL_INTERVAL_TICKS}; the others aboard a ship or vehicle kept back for one of them, who it is;
 * and the generic message for a refusal that gave none of its own.
 */
public final class IPPortalAccessMessages {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** At most one message and one log line per entity in this many ticks. */
    private static final int TELL_INTERVAL_TICKS = 60;

    /** Server thread only: when each entity was last told. */
    private static final Map<Entity, Integer> LAST_TOLD = new WeakHashMap<>();
    /** Server thread only: the portal a player aboard a refused ship was last told about, and when it last refused. */
    private static final Map<Entity, IPPortalAccess.Closed> TOLD_ABOARD = new WeakHashMap<>();
    /** Server thread only: non-player entity types whose refusal has been logged once. */
    private static final Set<EntityType<?>> FIRST_LOGGED = new HashSet<>();

    private IPPortalAccessMessages() {
    }

    /** Tells {@code entity} (a player, on the action bar) and the log why, at most once in {@link #TELL_INTERVAL_TICKS}. */
    static void tell(final Entity entity, final ResourceKey<Level> target, @Nullable final Portal portal, final Component message) {
        final Integer told = LAST_TOLD.get(entity);
        if (told != null && IPPortalAccess.within(entity.tickCount - told, TELL_INTERVAL_TICKS)) {
            return;
        }
        LAST_TOLD.put(entity, entity.tickCount);
        // players at info; a mob at a closed stack floor would otherwise log a line every few seconds for good
        if (entity instanceof ServerPlayer || LOGGER.isDebugEnabled() || FIRST_LOGGED.add(entity.getType())) {
            LOGGER.info("[IPAccess] {} may not go from {} to {}{}: {}", entity.getName().getString(), entity.level().dimension().location(),
                target.location(), portal == null ? "" : " through portal " + portal.getUUID(), message.getString());
        }
        if (entity instanceof final ServerPlayer player) {
            player.displayClientMessage(message, true);
        }
    }

    /** Tells {@code entity} why {@code portal} is closed for it, rate-limited (a closed stack floor it stands on). */
    static void tellAt(final Entity entity, final Portal portal, final Component message) {
        // players only: a mob or item resting on a closed floor would log a line every few seconds for good
        if (entity instanceof ServerPlayer) {
            tell(entity, portal.getDestDim(), portal, message);
        }
    }

    /**
     * A ship with {@code refused} aboard is kept from {@code portal}: tells them {@code message}, and the others aboard
     * whom it is that keeps the ship on this side, once as the ship reaches the portal (its caller tells only while the
     * hull touches the portal, not while the ship is merely near it). A ship at the portal is asked about it every tick,
     * so a player is told again only once the ship has been away from it for {@link IPPortalAccess#CLOSED_TICKS}.
     */
    public static void tellAboard(final ServerPlayer refused, final List<ServerPlayer> aboard, final Portal portal, final Component message) {
        if (firstRefusalAboard(refused, portal)) {
            tell(refused, portal.getDestDim(), portal, message);
        }
        final Component others = Component.translatable("immersive_portals_revamped.access.ship_refused", refused.getDisplayName(),
            dimensionName(portal.getDestDim()));
        for (final ServerPlayer player : aboard) {
            if (player != refused && firstRefusalAboard(player, portal)) {
                tell(player, portal.getDestDim(), portal, others);
            }
        }
    }

    private static boolean firstRefusalAboard(final ServerPlayer player, final Portal portal) {
        final IPPortalAccess.Closed told = TOLD_ABOARD.get(player);
        if (told != null && told.portal.equals(portal.getUUID())
            && IPPortalAccess.within(player.tickCount - told.lastNear, IPPortalAccess.CLOSED_TICKS)) {
            told.lastNear = player.tickCount;
            return false;
        }
        TOLD_ABOARD.put(player, new IPPortalAccess.Closed(portal.getUUID(), player.tickCount));
        return true;
    }

    /**
     * A vehicle (a Create elevator) with {@code refused} aboard stays where it is: tells them {@code message}, and the
     * others aboard whom it is that keeps it there ({@code othersKey}: the refused player's name, then the dimension).
     */
    public static void tellVehicleRefused(final ServerPlayer refused, final List<ServerPlayer> aboard, final ResourceKey<Level> target,
                                          final Component message, final String othersKey) {
        tell(refused, target, null, message);
        final Component others = Component.translatable(othersKey, refused.getDisplayName(), dimensionName(target));
        for (final ServerPlayer player : aboard) {
            if (player != refused) {
                tell(player, target, null, others);
            }
        }
    }

    /** What a refusal says when nobody gave a message of its own. */
    public static Component closedMessage(final ResourceKey<Level> target) {
        return Component.translatable("immersive_portals_revamped.access.closed", dimensionName(target));
    }

    private static Component dimensionName(final ResourceKey<Level> dimension) {
        final ResourceLocation id = dimension.location();
        return Component.translatableWithFallback("immersive_portals_revamped.dimension." + id.getNamespace() + "." + id.getPath(),
            id.toString());
    }
}
