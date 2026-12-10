/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.IPRevampedIds;
import qouteall.imm_ptl.core.compat.access.IPPortalAccess;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A ship's crew: the players last aboard it ({@link IPShipAccess}), kept with the ship in Sable's save (its user data,
 * which our hand-off carries to the other dimension with the rest of the ship), so a restart keeps it. Whoever boards
 * becomes the crew, replacing the last one; a ship nobody has been aboard has none.
 * <p>
 * With nobody aboard, a ship uses only the portals its whole crew may go through, so a ship whose riders stepped off
 * near a portal they are kept out of never drifts on without them into a dimension they can't reach: it flies through
 * the frame, or floats on a closed stack floor ({@link IPClosedFloorSea}). A crew member is asked only our own rules
 * ({@link IPPortalAccess#rulesRefusal}: no event is posted for a player who is not crossing, since a dimension-lock mod
 * would tell them so out of nowhere); what the crossing events said when they were last asked aboard is remembered per
 * target dimension (forgotten once they enter that dimension), and so is what our rules said, for while they are
 * offline. A crew member let in since can always take the ship by boarding it.
 */
final class IPShipCrew {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** The ship's user-data key. */
    private static final String KEY = IPRevampedIds.MOD_ID + ":crew";
    private static final String PLAYER = "player";
    /** Target dimensions the crossing events refused this member for, when last asked aboard. */
    private static final String EVENTS = "refused_by_events";
    /** Target dimensions our rules refused this member for, when last asked aboard (read while they are offline). */
    private static final String RULES = "refused_by_rules";

    /** How often [ticks] every ship near a player is checked for who is aboard. */
    private static final int SAMPLE_TICKS = 10;
    /** A ship kept out by its crew is logged again once it has been away from the portal this long [game ticks]. */
    private static final long LOG_AGAIN_TICKS = 40;

    private record Member(UUID player, Set<String> refusedByEvents, Set<String> refusedByRules) {
        Member(final UUID player) {
            this(player, new LinkedHashSet<>(), new LinkedHashSet<>());
        }
    }

    private record Logged(UUID portal, long gameTime) {
    }

    /** Server thread only: the portal a crewless ship was last logged as kept out of. */
    private static final Map<UUID, Logged> LOGGED = new HashMap<>();
    /** Server thread only: the dimension each player was in at the last sample. */
    private static final Map<UUID, ResourceKey<Level>> LAST_DIMENSION = new HashMap<>();

    private IPShipCrew() {
    }

    /** Every {@link #SAMPLE_TICKS}: the players aboard each loaded ship become its crew. */
    static void tick(final MinecraftServer server, final long tick) {
        if (tick % SAMPLE_TICKS != 0) {
            return;
        }
        enteredDimensions(server);
        for (final ServerLevel level : server.getAllLevels()) {
            if (level.players().isEmpty()) {
                continue;
            }
            final SubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            for (final SubLevel subLevel : container.getAllSubLevels()) {
                if (subLevel instanceof final ServerSubLevel ship && !ship.isRemoved() && !IPShipPortalRules.ignoresEveryPortal(ship)) {
                    final List<ServerPlayer> aboard = IPShipAccess.aboard(ship, level);
                    if (!aboard.isEmpty()) {
                        boarded(ship, aboard);
                    }
                }
            }
        }
        if (!LOGGED.isEmpty()) {
            final long now = server.overworld().getGameTime();
            LOGGED.values().removeIf(logged -> now - logged.gameTime() > LOG_AGAIN_TICKS || now < logged.gameTime());
        }
    }

    /**
     * A player who entered a dimension since the last sample may go there, whatever the crossing events said when they
     * were last asked aboard: the loaded ships they are crew of forget that refusal, so a ship held for them follows
     * once they have gone ahead on foot.
     */
    private static void enteredDimensions(final MinecraftServer server) {
        final List<ServerPlayer> players = server.getPlayerList().getPlayers();
        LAST_DIMENSION.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        for (final ServerPlayer player : players) {
            final ResourceKey<Level> now = player.level().dimension();
            final ResourceKey<Level> before = LAST_DIMENSION.put(player.getUUID(), now);
            if (before != null && !before.equals(now)) {
                forgetRefusal(server, player.getUUID(), now.location().toString());
            }
        }
    }

    private static void forgetRefusal(final MinecraftServer server, final UUID player, final String target) {
        for (final ServerLevel level : server.getAllLevels()) {
            final SubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            for (final SubLevel subLevel : container.getAllSubLevels()) {
                if (subLevel instanceof final ServerSubLevel ship && !ship.isRemoved()) {
                    final List<Member> crew = read(ship);
                    final Member member = find(crew, player);
                    if (member != null && member.refusedByEvents().remove(target)) {
                        write(ship, crew);
                    }
                }
            }
        }
    }

    /** {@code aboard} (not empty) are aboard {@code ship} now: they are its crew. */
    static void boarded(final ServerSubLevel ship, final List<ServerPlayer> aboard) {
        final List<Member> crew = read(ship);
        if (crew.size() == aboard.size() && aboard.stream().allMatch(player -> find(crew, player.getUUID()) != null)) {
            return;
        }
        final List<Member> next = new ArrayList<>(aboard.size());
        for (final ServerPlayer player : aboard) {
            final Member kept = find(crew, player.getUUID());
            next.add(kept != null ? kept : new Member(player.getUUID()));
        }
        write(ship, next);
    }

    /**
     * {@code player}, aboard {@code ship}, was asked about {@code portal}: {@code refused} whether they may not go, and
     * {@code byRules} whether our rules said so (the crossing events were then not asked). Remembered for while they are
     * not aboard.
     */
    static void asked(final ServerSubLevel ship, final ServerPlayer player, final Portal portal, final boolean refused, final boolean byRules) {
        if (portal.getDestDim() == null) {
            return;
        }
        final List<Member> crew = read(ship);
        final Member member = find(crew, player.getUUID());
        if (member == null) {
            return;
        }
        final String target = portal.getDestDim().location().toString();
        boolean changed = byRules ? member.refusedByRules().add(target) : member.refusedByRules().remove(target);
        if (!byRules) {
            changed |= refused ? member.refusedByEvents().add(target) : member.refusedByEvents().remove(target);
        }
        if (changed) {
            write(ship, crew);
        }
    }

    /**
     * Whether {@code ship}, with nobody aboard, stays out of {@code portal} for its crew (see the class): a member online
     * is asked our rules now, one offline what our rules said when last asked aboard; either is kept out where the
     * crossing events refused them when last asked aboard.
     */
    static boolean keepsOut(final ServerSubLevel ship, final Portal portal, final ServerLevel level) {
        if (portal.getDestDim() == null) {
            return false;
        }
        final List<Member> crew = read(ship);
        if (crew.isEmpty()) {
            return false;
        }
        final String target = portal.getDestDim().location().toString();
        for (final Member member : crew) {
            final ServerPlayer online = level.getServer().getPlayerList().getPlayer(member.player());
            final boolean refused = member.refusedByEvents().contains(target)
                || (online != null ? IPPortalAccess.rulesRefusal(online, portal) != null : member.refusedByRules().contains(target));
            if (refused) {
                logKept(ship, portal, level, online != null ? online.getName().getString() : member.player().toString());
                return true;
            }
        }
        return false;
    }

    private static void logKept(final ServerSubLevel ship, final Portal portal, final ServerLevel level, final String who) {
        final long now = level.getGameTime();
        final Logged last = LOGGED.get(ship.getUniqueId());
        if (last == null || !last.portal().equals(portal.getUUID())) {
            LOGGER.info("[IPAccess] ship {} with nobody aboard stays out of portal {} to {}: its crew member {} may not go",
                ship.getUniqueId(), portal.getUUID(), Objects.requireNonNull(portal.getDestDim()).location(), who);
        }
        LOGGED.put(ship.getUniqueId(), new Logged(portal.getUUID(), now));
    }

    @Nullable
    private static Member find(final List<Member> crew, final UUID player) {
        for (final Member member : crew) {
            if (member.player().equals(player)) {
                return member;
            }
        }
        return null;
    }

    private static List<Member> read(final ServerSubLevel ship) {
        final CompoundTag data = ship.getUserDataTag();
        if (data == null || !data.contains(KEY, Tag.TAG_LIST)) {
            return new ArrayList<>(0);
        }
        final ListTag list = data.getList(KEY, Tag.TAG_COMPOUND);
        final List<Member> crew = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            final CompoundTag entry = list.getCompound(i);
            if (!entry.hasUUID(PLAYER)) {
                continue;
            }
            final Member member = new Member(entry.getUUID(PLAYER));
            readDimensions(entry, EVENTS, member.refusedByEvents());
            readDimensions(entry, RULES, member.refusedByRules());
            crew.add(member);
        }
        return crew;
    }

    private static void readDimensions(final CompoundTag entry, final String key, final Set<String> into) {
        final ListTag list = entry.getList(key, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            into.add(list.getString(i));
        }
    }

    private static void write(final ServerSubLevel ship, final List<Member> crew) {
        CompoundTag data = ship.getUserDataTag();
        if (data == null) {
            data = new CompoundTag();
            ship.setUserDataTag(data);
        }
        final ListTag list = new ListTag();
        for (final Member member : crew) {
            final CompoundTag entry = new CompoundTag();
            entry.putUUID(PLAYER, member.player());
            entry.put(EVENTS, dimensions(member.refusedByEvents()));
            entry.put(RULES, dimensions(member.refusedByRules()));
            list.add(entry);
        }
        data.put(KEY, list);
    }

    private static ListTag dimensions(final Set<String> dimensions) {
        final ListTag list = new ListTag();
        for (final String dimension : dimensions) {
            list.add(StringTag.valueOf(dimension));
        }
        return list;
    }
}
