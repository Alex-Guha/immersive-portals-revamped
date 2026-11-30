/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_straddle;

import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipRagdollGuard;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import qouteall.imm_ptl.core.compat.IPMixinReport;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipJoints;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipRopeCompat;
import qouteall.imm_ptl.core.compat.sable_integration.IPWalkerCompat;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import qouteall.imm_ptl.core.compat.sable_physics.IPPhysicsBackend;

/**
 * {@code /ip_aeronautics straddle on|off|status}, {@code /ip_aeronautics straddle debug on|off} and the test hooks
 * {@code /ip_aeronautics straddle debug rope <from> <to>}, {@code debug swivel}, {@code debug joints},
 * {@code debug walker <type> <pos> [facing]}, {@code debug walkers}, {@code debug walkerdrive <keys>},
 * {@code debug simassemble <assembler> <from>}, {@code debug reroot <n>}, {@code debug assembler <pos>},
 * {@code debug elevator <pulley> [floor]} and {@code debug pymdrive <scale> <ticks>} (operators only).
 * Registered only with Sable present.
 */
public final class IPStraddleCommand {
    private IPStraddleCommand() {
    }

    public static void register(final CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("ip_aeronautics")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("compat").executes(IPStraddleCommand::compat))
                .then(Commands.literal("straddle")
                        .then(Commands.literal("on").executes(context -> setEnabled(context, true)))
                        .then(Commands.literal("off").executes(context -> setEnabled(context, false)))
                        .then(Commands.literal("status").executes(IPStraddleCommand::status))
                        .then(Commands.literal("debug")
                                .then(Commands.literal("on").executes(context -> setDebug(context, true)))
                                .then(Commands.literal("off").executes(context -> setDebug(context, false)))
                                .then(Commands.literal("rope")
                                        .then(Commands.argument("from", BlockPosArgument.blockPos())
                                                .then(Commands.argument("to", BlockPosArgument.blockPos())
                                                        .executes(IPStraddleCommand::tieRope))))
                                .then(Commands.literal("swivel").executes(IPStraddleCommand::assembleSwivels))
                                .then(Commands.literal("dock").executes(IPStraddleCommand::dockConnectors))
                                .then(Commands.literal("joints").executes(IPStraddleCommand::listJoints))
                                .then(Commands.literal("walkers").executes(IPStraddleCommand::listWalkers))
                                .then(Commands.literal("ragdolls").executes(IPStraddleCommand::listRagdolls))
                                .then(Commands.literal("ragdoll")
                                        .then(Commands.argument("pos", Vec3Argument.vec3())
                                                .executes(context -> spawnRagdoll(context, Vec3.ZERO))
                                                .then(Commands.argument("velocity", Vec3Argument.vec3(false))
                                                        .executes(context -> spawnRagdoll(context,
                                                                Vec3Argument.getVec3(context, "velocity"))))))
                                .then(Commands.literal("walkerdrive")
                                        .then(Commands.argument("keys", IntegerArgumentType.integer(0))
                                                .executes(IPStraddleCommand::driveWalkers)))
                                .then(Commands.literal("walker")
                                        .then(Commands.argument("type", StringArgumentType.word())
                                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                        .executes(context -> buildWalker(context, Direction.NORTH))
                                                        .then(Commands.argument("facing", StringArgumentType.word())
                                                                .executes(context -> buildWalker(context,
                                                                        Direction.byName(StringArgumentType.getString(context, "facing"))))))))
                                .then(Commands.literal("simassemble")
                                        .then(Commands.argument("assembler", BlockPosArgument.blockPos())
                                                .then(Commands.argument("from", BlockPosArgument.blockPos())
                                                        .executes(IPStraddleCommand::simAssemble))))
                                .then(Commands.literal("assembler")
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(IPStraddleCommand::clickAssembler)))
                                .then(Commands.literal("elevator")
                                        .then(Commands.argument("pulley", BlockPosArgument.blockPos())
                                                .executes(IPStraddleCommand::clickElevator)
                                                .then(Commands.argument("floor", IntegerArgumentType.integer(0))
                                                        .executes(IPStraddleCommand::targetElevator))))
                                .then(Commands.literal("reroot")
                                        .then(Commands.argument("index", IntegerArgumentType.integer())
                                                .executes(IPStraddleCommand::reroot)))
                                .then(Commands.literal("pymdrive")
                                        .then(Commands.argument("scale", DoubleArgumentType.doubleArg(0.0))
                                                .then(Commands.argument("ticks", IntegerArgumentType.integer(1))
                                                        .executes(IPStraddleCommand::pymDrive)))))));
    }

    /** Which of our hooks in other mods are alive, as far as their classes have loaded. */
    private static int compat(final CommandContext<CommandSourceStack> context) {
        for (final String line : IPMixinReport.summary()) {
            context.getSource().sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    private static int setEnabled(final CommandContext<CommandSourceStack> context, final boolean on) {
        IPStraddle.setEnabled(context.getSource().getServer(), on);
        return status(context);
    }

    private static int setDebug(final CommandContext<CommandSourceStack> context, final boolean on) {
        IPStraddle.setDebugOutline(on);
        return status(context);
    }

    /** Test hook: assembles a ship as Simulated's physics assembler does (contraptions on it included). */
    private static int simAssemble(final CommandContext<CommandSourceStack> context) {
        final BlockPos assembler = BlockPosArgument.getBlockPos(context, "assembler");
        final BlockPos from = BlockPosArgument.getBlockPos(context, "from");
        final String error = IPShipJoints.simAssemble(context.getSource().getLevel(), assembler, from);
        if (error != null) {
            context.getSource().sendFailure(Component.literal("Not assembled: " + error));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("Assembled from " + from.toShortString()), true);
        return 1;
    }

    /** Test hook: builds one of Let It Walk's demo walkers ({@code built_spider}, ...) at a position. */
    private static int buildWalker(final CommandContext<CommandSourceStack> context, final Direction facing) {
        if (facing == null || facing.getAxis().isVertical()) {
            context.getSource().sendFailure(Component.literal("Facing must be north, south, east or west"));
            return 0;
        }
        final String result = IPWalkerCompat.buildDemo(context.getSource().getLevel(), BlockPosArgument.getBlockPos(context, "pos"), facing,
                StringArgumentType.getString(context, "type"));
        context.getSource().sendSuccess(() -> Component.literal("Walker: " + result), true);
        return 1;
    }

    /** Test hook: every walker in the level takes these keys as a pilot's (cruise: bit 19). */
    private static int driveWalkers(final CommandContext<CommandSourceStack> context) {
        final int driven = IPWalkerCompat.drive(context.getSource().getLevel(), IntegerArgumentType.getInteger(context, "keys"));
        context.getSource().sendSuccess(() -> Component.literal("Walkers driven: " + driven), true);
        return driven;
    }

    /** Test hook: the walker cores in the level, and whether their legs' joints point into their ships' plots. */
    private static int listWalkers(final CommandContext<CommandSourceStack> context) {
        for (final String line : IPWalkerCompat.describe(context.getSource().getLevel())) {
            context.getSource().sendSuccess(() -> Component.literal(line), true);
        }
        return 1;
    }

    private static int listRagdolls(final CommandContext<CommandSourceStack> context) {
        for (final String line : IPShipRagdollGuard.describe(context.getSource().getServer())) {
            context.getSource().sendSuccess(() -> Component.literal(line), true);
        }
        return 1;
    }

    /** Test hook: a Sable Player Ragdoll with no player, thrown at a velocity in m/s. */
    private static int spawnRagdoll(final CommandContext<CommandSourceStack> context, final Vec3 velocity) {
        final String result = IPShipRagdollGuard.spawnDemo(context.getSource().getLevel(), Vec3Argument.getVec3(context, "pos"), velocity);
        context.getSource().sendSuccess(() -> Component.literal("Ragdoll: " + result), true);
        return 1;
    }

    /** Test hook: clicks a physics assembler as a player does. */
    private static int clickAssembler(final CommandContext<CommandSourceStack> context) {
        final String result = IPShipJoints.clickAssembler(context.getSource().getLevel(), BlockPosArgument.getBlockPos(context, "pos"));
        context.getSource().sendSuccess(() -> Component.literal("Assembler: " + result), true);
        return 1;
    }

    /** Test hook: clicks a Create elevator pulley, as a player does to start or stop it. */
    private static int clickElevator(final CommandContext<CommandSourceStack> context) {
        final BlockPos pulley = BlockPosArgument.getBlockPos(context, "pulley");
        if (!net.neoforged.fml.ModList.get().isLoaded("create")
            || !qouteall.imm_ptl.core.compat.create_integration.IPElevatorPortals.debugClick(context.getSource().getLevel(), pulley)) {
            context.getSource().sendFailure(Component.literal("No elevator pulley at " + pulley.toShortString()));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("Clicked the elevator pulley at " + pulley.toShortString()), true);
        return 1;
    }

    /** Test hook: picks the n-th floor from the bottom on a Create elevator's car, as its controls do. */
    private static int targetElevator(final CommandContext<CommandSourceStack> context) {
        final BlockPos pulley = BlockPosArgument.getBlockPos(context, "pulley");
        final String done = net.neoforged.fml.ModList.get().isLoaded("create")
            ? qouteall.imm_ptl.core.compat.create_integration.IPElevatorPortals.debugTarget(
                context.getSource().getLevel(), pulley, IntegerArgumentType.getInteger(context, "floor"))
            : null;
        if (done == null) {
            context.getSource().sendFailure(Component.literal("No running elevator with that floor at " + pulley.toShortString()));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("Called " + done), true);
        return 1;
    }

    /** Test hook: makes the n-th portal block of each ship carrying portal blocks its heat-map root. */
    private static int reroot(final CommandContext<CommandSourceStack> context) {
        final var lines = IPHeatMapDebug.reroot(context.getSource().getLevel(), IntegerArgumentType.getInteger(context, "index"));
        lines.forEach(line -> context.getSource().sendSuccess(() -> Component.literal(line), true));
        return lines.size();
    }

    /** Test hook: a Pym scale driver holds every ship of the command's dimension at a scale for some ticks. */
    private static int pymDrive(final CommandContext<CommandSourceStack> context) {
        final double scale = DoubleArgumentType.getDouble(context, "scale");
        final int ticks = IntegerArgumentType.getInteger(context, "ticks");
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(context.getSource().getLevel());
        int count = 0;
        for (final ServerSubLevel ship : container == null ? java.util.List.<ServerSubLevel>of() : container.getAllSubLevels()) {
            final String error = qouteall.imm_ptl.core.compat.sable_integration.IPPymCompat.debugDrive(ship, scale, ticks);
            if (error != null) {
                context.getSource().sendFailure(Component.literal("Not driven: " + error));
                return count;
            }
            count++;
        }
        final int driven = count;
        context.getSource().sendSuccess(() -> Component.literal("Driving " + driven + " ship(s) at scale " + scale + " for " + ticks + " ticks"), true);
        return driven;
    }

    /** Test hook: ties the rope holders at two positions (on ships or in the world) with a rope. */
    private static int tieRope(final CommandContext<CommandSourceStack> context) {
        final BlockPos from = BlockPosArgument.getBlockPos(context, "from");
        final BlockPos to = BlockPosArgument.getBlockPos(context, "to");
        final String error = IPShipRopeCompat.tie(context.getSource().getLevel(), from, to);
        if (error != null) {
            context.getSource().sendFailure(Component.literal("No rope: " + error));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("Tied " + from.toShortString() + " to " + to.toShortString()), true);
        return 1;
    }

    /** Test hook: assembles every unassembled swivel bearing on the ships of the command's dimension. */
    private static int assembleSwivels(final CommandContext<CommandSourceStack> context) {
        final int count = IPShipJoints.assembleSwivelBearings(context.getSource().getLevel());
        context.getSource().sendSuccess(() -> Component.literal("Assembling " + count + " swivel bearing(s)"), true);
        return count;
    }

    /** Test hook: docks the first two docking connectors on the ships of the command's dimension. */
    private static int dockConnectors(final CommandContext<CommandSourceStack> context) {
        final boolean done = IPShipJoints.dockConnectors(context.getSource().getLevel());
        context.getSource().sendSuccess(() -> Component.literal(done ? "Docked two connectors" : "No two connectors to dock"), true);
        return done ? 1 : 0;
    }

    /** Test hook: lists the ships of the command's dimension joined to other ships, with their partners. */
    private static int listJoints(final CommandContext<CommandSourceStack> context) {
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(context.getSource().getLevel());
        int jointed = 0;
        if (container != null) {
            for (final ServerSubLevel ship : container.getAllSubLevels()) {
                final var partners = IPShipJoints.partners(ship);
                if (!partners.isEmpty()) {
                    jointed++;
                    final String line = "Ship " + ship.getUniqueId() + " jointed to " + partners;
                    context.getSource().sendSuccess(() -> Component.literal(line), true);
                }
                final var connected = IPShipJoints.connected(ship);
                if (!connected.isEmpty()) {
                    final String line = "Ship " + ship.getUniqueId() + " connected to " + connected;
                    context.getSource().sendSuccess(() -> Component.literal(line), true);
                }
            }
            for (final String line : IPShipJoints.describeSprings(context.getSource().getLevel())) {
                context.getSource().sendSuccess(() -> Component.literal(line), true);
            }
        }
        final int total = jointed;
        context.getSource().sendSuccess(() -> Component.literal(total + " jointed ship(s) in "
                + context.getSource().getLevel().dimension().location()), true);
        return total;
    }

    private static int status(final CommandContext<CommandSourceStack> context) {
        final boolean backend = IPPhysicsBackend.isOwnBackendActive();
        final String text = "Ship straddling: " + (IPStraddle.isEnabled() ? "on" : "off")
                + (backend ? "" : " (inactive: the ipa_rapier physics backend is not running, ships use the one-step crossing)")
                + ", debug outline: " + (IPStraddle.isDebugOutline() ? "on" : "off")
                + ", sessions: " + IPStraddleSessions.keys().size();
        context.getSource().sendSuccess(() -> Component.literal(text), true);
        return IPStraddle.isAvailable() ? 1 : 0;
    }
}
