/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.simibubi.create.Create;
import com.simibubi.create.content.redstone.link.IRedstoneLinkable;
import com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler;
import com.simibubi.create.infrastructure.config.AllConfigs;
import net.createmod.catnip.data.Couple;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import qouteall.imm_ptl.core.compat.IPPortalReach;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Create's redstone links (and linked controllers, and Simulated's typewriter, which join the same networks) through
 * portals (`docs/plans/redstone-links-across-portals.md`): a link reaches a link of the same frequency in front of a
 * portal's exit when the path through the portal is within the link range ({@link IPPortalReach}). Create keeps one
 * network per level and updates it on events (a link joining, leaving, a transmitter changing): the update of a link
 * near a portal also takes in the transmitters through it, and gives the listeners through it what they see
 * ({@code MixinRedstoneLinkNetworkHandler_Portals}). What events miss (a portal made, removed or moving, a far chunk
 * loading, a ship carrying a link) is caught every {@value #REFRESH_TICKS} ticks for the listeners near a portal;
 * listeners far from every portal are never touched, so links away from portals work exactly as before. Server only.
 */
public final class IPCreateLinkPortals {
    private static final int REFRESH_TICKS = 10;
    /** What a listener was last given here, and its level. */
    private record Given(ServerLevel level, int power) {
    }

    /** Server thread only: the listeners given a value here (near a portal, or reached through one), by listener. */
    private static final Map<IRedstoneLinkable, Given> GIVEN = new WeakHashMap<>();

    private IPCreateLinkPortals() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, e -> {
            if (e.getServer().getTickCount() % REFRESH_TICKS == 0) {
                refresh(e.getServer());
            }
        });
    }

    static int linkRange() {
        return AllConfigs.server().logistics.linkRange.get();
    }

    /**
     * A link on the other side of a portal from a link: its level, the path between them, and the direction from the
     * first link to where the path enters the portal on its side (where the signal comes from).
     */
    public record Across(ServerLevel level, IRedstoneLinkable link, double path, Vec3 towards) {
    }

    /**
     * The links of {@code link}'s frequency on the other side of a portal within range of it: through the portals near
     * it, and back through the portals of other levels that lead to it (a portal is a window both ways).
     */
    public static List<Across> across(final ServerLevel level, final IRedstoneLinkable link) {
        final Vec3 at = IPPortalReach.worldPos(level, link.getLocation());
        final double range = linkRange();
        final List<Across> found = new ArrayList<>();
        for (final Portal portal : IPPortalReach.portalsNear(level, at, range, null)) {
            final ServerLevel far = level.getServer().getLevel(portal.getDestDim());
            if (far != null) {
                for (final IRedstoneLinkable member : List.copyOf(members(far, link.getNetworkKey()))) {
                    final Vec3 there = IPPortalReach.worldPos(far, member.getLocation());
                    final double path = IPPortalReach.pathLength(portal, at, there);
                    if (member != link && member.isAlive() && path <= range) {
                        final Vec3 through = IPPortalReach.throughPoint(portal, at, portal.inverseTransformPoint(there));
                        found.add(new Across(far, member, path, through.subtract(at)));
                    }
                }
            }
        }
        for (final Portal portal : IPPortalReach.portalsInto(level, at, range)) {
            final ServerLevel source = level.getServer().getLevel(portal.getOriginDim());
            if (source != null) {
                for (final IRedstoneLinkable member : List.copyOf(members(source, link.getNetworkKey()))) {
                    final Vec3 there = IPPortalReach.worldPos(source, member.getLocation());
                    final double path = IPPortalReach.pathLength(portal, there, at);
                    if (member != link && member.isAlive() && path <= range) {
                        final Vec3 through = IPPortalReach.throughPoint(portal, there, portal.inverseTransformPoint(at));
                        found.add(new Across(source, member, path, portal.transformPoint(through).subtract(at)));
                    }
                }
            }
        }
        return found;
    }

    /** The strongest transmitter of {@code link}'s frequency through a portal within range of it, 0 for none. */
    public static int remotePower(final ServerLevel level, final IRedstoneLinkable link) {
        int power = 0;
        for (final Across across : across(level, link)) {
            power = Math.max(power, across.link().getTransmittedStrength());
        }
        return power;
    }

    /** What {@code listener} receives seen from itself: the strongest transmitter in range, straight or through a portal. */
    static int powerFor(final ServerLevel level, final IRedstoneLinkable listener) {
        final Vec3 at = IPPortalReach.worldPos(level, listener.getLocation());
        final double range = linkRange();
        int power = 0;
        for (final IRedstoneLinkable member : members(level, listener.getNetworkKey())) {
            if (member != listener && member.isAlive() && member.getTransmittedStrength() > power
                    && IPPortalReach.worldPos(level, member.getLocation()).distanceToSqr(at) < range * range) {
                power = member.getTransmittedStrength();
            }
        }
        return Math.max(power, remotePower(level, listener));
    }

    /** After {@code actor}'s network was updated: the listeners through a portal within range get what they see. */
    public static void pushThrough(final ServerLevel level, final IRedstoneLinkable actor) {
        for (final Across across : across(level, actor)) {
            if (across.link().isListening()) {
                give(across.level(), across.link(), powerFor(across.level(), across.link()));
            }
        }
    }

    /** The listeners near a portal, given what they see now (portals come, go and move without telling Create). */
    private static void refresh(final MinecraftServer server) {
        // last refresh's listeners: those not taken up again below (no portal near any more) get what they see now
        // and are left to their own network
        final Map<IRedstoneLinkable, Given> before = new HashMap<>(GIVEN);
        boolean anyPortal = false;
        for (final ServerLevel level : server.getAllLevels()) {
            anyPortal |= !IPPortalReach.portalsOf(level).isEmpty();
        }
        if (!anyPortal) {
            letGo(before);
            return;
        }
        for (final ServerLevel level : server.getAllLevels()) {
            final List<Portal> portals = IPPortalReach.portalsOf(level);
            final Map<Couple<RedstoneLinkNetworkHandler.Frequency>, Set<IRedstoneLinkable>> networks =
                    Create.REDSTONE_LINK_NETWORK_HANDLER.networksIn(level);
            for (final Set<IRedstoneLinkable> network : List.copyOf(networks.values())) {
                for (final IRedstoneLinkable member : List.copyOf(network)) {
                    if (member.isAlive() && member.isListening() && nearAPortal(level, member, portals)) {
                        give(level, member, powerFor(level, member));
                        before.remove(member);
                    }
                }
            }
        }
        letGo(before);
    }

    private static boolean nearAPortal(final ServerLevel level, final IRedstoneLinkable link, final List<Portal> portals) {
        final Vec3 at = IPPortalReach.worldPos(level, link.getLocation());
        final double range = linkRange();
        for (final Portal portal : portals) {
            if (portal.getDistanceToNearestPointInPortal(at) <= range) {
                return true;
            }
        }
        return !IPPortalReach.portalsInto(level, at, range).isEmpty();
    }

    /** Listeners no longer near a portal: what they see now, and forgotten. */
    private static void letGo(final Map<IRedstoneLinkable, Given> listeners) {
        for (final Map.Entry<IRedstoneLinkable, Given> entry : listeners.entrySet()) {
            final IRedstoneLinkable listener = entry.getKey();
            GIVEN.remove(listener);
            if (listener.isAlive() && listener.isListening()) {
                final int power = powerFor(entry.getValue().level(), listener);
                if (power != entry.getValue().power()) {
                    listener.setReceivedStrength(power);
                }
            }
        }
    }

    private static void give(final ServerLevel level, final IRedstoneLinkable listener, final int power) {
        final Given before = GIVEN.put(listener, new Given(level, power));
        if (before == null || before.power() != power) {
            listener.setReceivedStrength(power);
        }
    }

    private static Set<IRedstoneLinkable> members(final ServerLevel level, final Couple<RedstoneLinkNetworkHandler.Frequency> key) {
        final Set<IRedstoneLinkable> members = Create.REDSTONE_LINK_NETWORK_HANDLER.networksIn(level).get(key);
        return members == null ? Set.of() : members;
    }
}
