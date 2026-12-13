/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.access;

import iprevamped.api.PortalAccessTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.render.renderer.PortalRenderer;

import java.util.Set;
import java.util.UUID;

/**
 * The client side of {@link IPPortalAccess} and {@link IPPortalAccessRules}: what the server tells this client about the
 * local player, and a portal closed for the local player is not drawn (an empty frame, as unlit). Everything here is
 * about the local player only; it ends when the client leaves the server or world. The common classes read it only on
 * the client ({@code level().isClientSide()}): a dedicated server must not load this class.
 */
public final class IPPortalAccessClient {
    /** How long the client holds the local player on a refused floor without hearing from the server again. */
    private static final int FLOOR_TICKS = 200;

    /** The local player, whom everything below is about, as the server named it. */
    @Nullable
    private static volatile UUID localPlayer;
    /** The local player's closed set, as the server last sent it ({@link IPPortalAccessRules}). */
    private static volatile Set<PortalAccessTarget> closedSet = Set.of();
    /** Client thread only: the portal whose crossing the server last refused the local player, and when they were last near it. */
    @Nullable
    private static IPPortalAccess.Closed closed;
    /** Client thread only: the floor that holds the local player, and when the server last said so. */
    @Nullable
    private static IPPortalAccess.Closed floorClosed;

    private IPPortalAccessClient() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> clear());
        NeoForge.EVENT_BUS.addListener(PortalRenderer.PortalRenderingPredicateEvent.class, event -> {
            final LocalPlayer player = Minecraft.getInstance().player;
            if (player != null && IPPortalAccessRules.closedBySet(player, event.portal) != null) {
                event.setCanRender(false);
            }
        });
    }

    /** Leaving a server or world, whose refusals and closed set end with it. */
    private static void clear() {
        localPlayer = null;
        closedSet = Set.of();
        closed = null;
        floorClosed = null;
    }

    static boolean isLocalPlayer(final Entity entity) {
        return entity.getUUID().equals(localPlayer);
    }

    /** Whether the local player's closed set closes portals of {@code target}'s kind (or its dimension). */
    static boolean closesBySet(final PortalAccessTarget target) {
        final Set<PortalAccessTarget> set = closedSet;
        return !set.isEmpty() && (set.contains(target) || set.contains(PortalAccessTarget.dimension(target.destination())));
    }

    /** The portal whose crossing the server refused {@code entity}, when it is the local player, else null. */
    @Nullable
    static IPPortalAccess.Closed closedFor(final Entity entity) {
        return isLocalPlayer(entity) ? closed : null;
    }

    /** The refused portal takes the local player again ({@link IPPortalAccess#allows}). */
    static void reopen() {
        closed = null;
    }

    /** Whether the server holds {@code entity}, the local player, on the floor or ceiling {@code floor} now. */
    static boolean heldOnFloor(final Entity entity, final Portal floor) {
        final IPPortalAccess.Closed held = floorClosed;
        return held != null && isLocalPlayer(entity) && held.portal.equals(floor.getUUID())
            && IPPortalAccess.within(entity.tickCount - held.lastNear, FLOOR_TICKS);
    }

    public static final class RemoteCallables {
        private RemoteCallables() {
        }

        /** The server refused the local player's crossing of {@code portal}: stop predicting it (IPPortalAccess). */
        public static void closedForYou(final UUID portal) {
            final LocalPlayer player = Minecraft.getInstance().player;
            if (player != null) {
                localPlayer = player.getUUID();
                closed = new IPPortalAccess.Closed(portal, player.tickCount);
            }
        }

        /** The server holds the local player on the dimension stack floor {@code floor} (IPPortalAccess.floorRefusal). */
        public static void floorClosedForYou(final UUID floor) {
            final LocalPlayer player = Minecraft.getInstance().player;
            if (player != null) {
                localPlayer = player.getUUID();
                floorClosed = new IPPortalAccess.Closed(floor, player.tickCount);
            }
        }

        /** The server lets the local player down through the floor {@code floor} again. */
        public static void floorOpenForYou(final UUID floor) {
            final LocalPlayer player = Minecraft.getInstance().player;
            if (player != null) {
                localPlayer = player.getUUID();
                floorClosed = null;
            }
        }

        /** What is closed for the local player {@code player} now (IPPortalAccessRules). */
        public static void closedSet(final UUID player, final CompoundTag tag) {
            localPlayer = player;
            closedSet = IPPortalAccessRules.read(tag);
        }
    }
}
