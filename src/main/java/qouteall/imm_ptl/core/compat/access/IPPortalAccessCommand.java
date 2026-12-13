/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.access;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.logging.LogUtils;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import iprevamped.api.PortalAccessQueryEvent;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.IPRevampedIds;

import java.util.Set;
import java.util.TreeSet;

/**
 * Test hooks (operators only). {@code /immersive_portals_revamped access debug refuse <dimension> players|all} and
 * {@code refuse off}: a travel listener that cancels every travel into that dimension, of players or of every entity,
 * as a dimension-lock mod would ({@link IPPortalAccess}). {@code access debug close <dimension> players|all} and
 * {@code close off}: a {@code PortalAccessQueryEvent} listener closing that dimension ahead, as a progress-gating mod
 * would ({@link IPPortalAccessRules}). {@code access debug closedset}: each online player's closed set. Not test hooks,
 * for pack developers: {@code access flag set|clear <name>}, {@code access flag list}, {@code access rules} (the loaded
 * rule files and the ones that failed), {@code access check <player>} (each rule, closed or open for them, and what is
 * missing).
 */
public final class IPPortalAccessCommand {
    @Nullable
    private static volatile ResourceKey<Level> refused;
    private static volatile boolean refusesAll;
    private static boolean listening;
    @Nullable
    private static volatile ResourceKey<Level> closed;
    private static volatile boolean closesAll;
    private static boolean querying;
    private static boolean resetting;

    private IPPortalAccessCommand() {
    }

    public static void register(final CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(IPRevampedIds.MOD_ID)
            .requires(source -> source.hasPermission(2))
            .then(Commands.literal("access")
                .then(Commands.literal("flag")
                    .then(Commands.literal("set").then(Commands.argument("name", StringArgumentType.word())
                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(knownFlags(context.getSource().getServer()), builder))
                        .executes(context -> setFlag(context.getSource(), StringArgumentType.getString(context, "name"), true))))
                    .then(Commands.literal("clear").then(Commands.argument("name", StringArgumentType.word())
                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(knownFlags(context.getSource().getServer()), builder))
                        .executes(context -> setFlag(context.getSource(), StringArgumentType.getString(context, "name"), false))))
                    .then(Commands.literal("list").executes(context -> {
                        final var flags = IPAccessFlags.get(context.getSource().getServer()).all();
                        context.getSource().sendSuccess(() -> Component.literal("[IPAccess] world flags: "
                            + (flags.isEmpty() ? "none" : String.join(", ", flags))), false);
                        return flags.size();
                    })))
                .then(Commands.literal("rules").executes(context -> rules(context.getSource())))
                .then(Commands.literal("check").then(Commands.argument("player", EntityArgument.player())
                    .executes(context -> check(context.getSource(), EntityArgument.getPlayer(context, "player")))))
                .then(Commands.literal("debug")
                    .then(Commands.literal("closedset").executes(context -> {
                        for (final ServerPlayer player : context.getSource().getServer().getPlayerList().getPlayers()) {
                            context.getSource().sendSuccess(() -> Component.literal("[IPAccess] closed for "
                                + player.getName().getString() + ": " + IPPortalAccessRules.closedTargets(player)), false);
                        }
                        return 1;
                    }))
                    .then(Commands.literal("close")
                        .then(Commands.literal("off").executes(context -> {
                            closed = null;
                            IPPortalAccessRules.refreshAll(context.getSource().getServer());
                            context.getSource().sendSuccess(() -> Component.literal("[IPAccess] test closing off"), true);
                            return 1;
                        }))
                        .then(Commands.argument("dimension", DimensionArgument.dimension())
                            .then(Commands.literal("players").executes(context -> close(context.getSource(),
                                DimensionArgument.getDimension(context, "dimension").dimension(), false)))
                            .then(Commands.literal("all").executes(context -> close(context.getSource(),
                                DimensionArgument.getDimension(context, "dimension").dimension(), true)))))
                    .then(Commands.literal("refuse")
                        .then(Commands.literal("off").executes(context -> {
                            refused = null;
                            context.getSource().sendSuccess(() -> Component.literal("[IPAccess] test refusal off"), true);
                            return 1;
                        }))
                        .then(Commands.argument("dimension", DimensionArgument.dimension())
                            .then(Commands.literal("players").executes(context -> refuse(context.getSource(),
                                DimensionArgument.getDimension(context, "dimension").dimension(), false)))
                            .then(Commands.literal("all").executes(context -> refuse(context.getSource(),
                                DimensionArgument.getDimension(context, "dimension").dimension(), true))))))));
    }

    private static int setFlag(final CommandSourceStack source, final String name, final boolean on) {
        final boolean changed = IPAccessFlags.get(source.getServer()).set(name, on);
        if (changed) {
            IPPortalAccessRules.refreshAll(source.getServer());
        }
        source.sendSuccess(() -> Component.literal("[IPAccess] flag " + name + (on ? " set" : " cleared")
            + (changed ? "" : " (it already was)")), true);
        return changed ? 1 : 0;
    }

    private static int rules(final CommandSourceStack source) {
        final var rules = IPAccessRuleBook.rules();
        source.sendSuccess(() -> Component.literal("[IPAccess] " + rules.size() + " rule(s)"), false);
        for (final IPAccessRule rule : rules) {
            source.sendSuccess(() -> Component.literal("  " + rule.id() + ": " + describe(rule)), false);
        }
        for (final String error : IPAccessRuleBook.errors()) {
            source.sendFailure(Component.literal("  not loaded: " + error));
        }
        return rules.size();
    }

    private static String describe(final IPAccessRule rule) {
        return rule.describeTarget() + ", gates " + (rule.gatesEnter() ? "enter" : "") + (rule.gatesEnter() && rule.gatesCreate() ? "+" : "")
            + (rule.gatesCreate() ? "create" : "") + ", " + (rule.allEntities() ? "all entities" : "players")
            + ", unlock " + (rule.unlock() == null ? "never" : rule.unlock().toString())
            + (rule.bypassCreative() ? "" : ", no creative bypass");
    }

    /** What is closed for {@code player}, by which rule, and what is missing. */
    private static int check(final CommandSourceStack source, final ServerPlayer player) {
        final var server = source.getServer();
        int closedCount = 0;
        for (final IPAccessRule rule : IPAccessRuleBook.rules()) {
            final boolean closes = IPAccessRuleBook.closes(rule, player, server);
            final String missing = rule.unlock() == null ? "no unlock: closed until the file is removed" : rule.unlock().missing(player, server);
            if (closes) {
                closedCount++;
            }
            final String line = "  " + rule.id() + " (" + rule.describeTarget() + "): " + (closes ? "closed, missing " + missing
                : "open" + (rule.bypassCreative() && (player.isCreative() || player.isSpectator()) ? " (creative or spectator)" : ""));
            source.sendSuccess(() -> Component.literal(line), false);
        }
        final int count = closedCount;
        source.sendSuccess(() -> Component.literal("[IPAccess] " + player.getName().getString() + ": " + count
            + " rule(s) closed; closed set now " + IPPortalAccessRules.closedTargets(player)), false);
        return closedCount;
    }

    /** The flags the loaded rules read and those set in the world, for the flag commands' suggestions. */
    private static Set<String> knownFlags(final MinecraftServer server) {
        final Set<String> flags = new TreeSet<>(IPAccessFlags.get(server).all());
        for (final IPAccessRule rule : IPAccessRuleBook.rules()) {
            IPAccessRequirement.flags(rule.unlock(), flags);
        }
        return flags;
    }

    /** The test hooks' state is the server's: a world opened next in the same game starts without it. */
    private static void resetOnStop() {
        if (!resetting) {
            resetting = true;
            NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> {
                refused = null;
                closed = null;
            });
        }
    }

    /** A query listener closing {@code dimension} for players or every entity, as a progress-gating mod would. */
    private static int close(final CommandSourceStack source, final ResourceKey<Level> dimension, final boolean all) {
        resetOnStop();
        if (!querying) {
            querying = true;
            NeoForge.EVENT_BUS.addListener(PortalAccessQueryEvent.class, event -> {
                final ResourceKey<Level> target = closed;
                if (target != null && event.target().destination() == target && (closesAll || event.entity() instanceof Player)) {
                    event.close(null);
                }
            });
        }
        closesAll = all;
        closed = dimension;
        IPPortalAccessRules.refreshAll(source.getServer());
        source.sendSuccess(() -> Component.literal("[IPAccess] test closing: " + dimension.location() + " is closed for "
            + (all ? "every entity" : "players")), true);
        return 1;
    }

    private static int refuse(final CommandSourceStack source, final ResourceKey<Level> dimension, final boolean all) {
        resetOnStop();
        if (!listening) {
            listening = true;
            NeoForge.EVENT_BUS.addListener(EntityTravelToDimensionEvent.class, event -> {
                final ResourceKey<Level> target = refused;
                if (target != null && event.getDimension() == target && (refusesAll || event.getEntity() instanceof Player)) {
                    event.setCanceled(true);
                    // each time it is asked: a test can tell a ship flying past (never asked) from one reaching the portal
                    LogUtils.getLogger().info("[IPAccess] test refusal: kept {} out of {}", event.getEntity().getName().getString(),
                        target.location());
                }
            });
        }
        refusesAll = all;
        refused = dimension;
        source.sendSuccess(() -> Component.literal("[IPAccess] test refusal: travel of " + (all ? "every entity" : "players")
            + " into " + dimension.location() + " is cancelled"), true);
        return 1;
    }
}
