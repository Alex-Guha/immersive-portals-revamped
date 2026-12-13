/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_straddle;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import iprevamped.api.IPShipCrossingAPI;
import iprevamped.api.IPStraddleAPI;
import iprevamped.api.ShipPortalCheckEvent;
import iprevamped.api.ShipUse;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.IPMixinReport;
import qouteall.imm_ptl.core.compat.IPRevampedIds;
import qouteall.imm_ptl.core.compat.create_integration.IPElevatorPortals;
import qouteall.imm_ptl.core.compat.sable_integration.IPPymCompat;
import qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipJoints;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipRagdollGuard;
import qouteall.imm_ptl.core.compat.sable_integration.IPShipRopeCompat;
import qouteall.imm_ptl.core.compat.sable_integration.IPWalkerCompat;
import qouteall.imm_ptl.core.compat.sable_physics.IPPhysicsBackend;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * {@code /immersive_portals_revamped compat}, {@code /immersive_portals_revamped straddle on|off|status},
 * {@code /immersive_portals_revamped straddle debug on|off} and the test hooks under
 * {@code /immersive_portals_revamped straddle debug}: {@code rope <from> <to>}, {@code swivel}, {@code dock},
 * {@code joints}, {@code plotpos write <pos>|read}, {@code sessions}, {@code check ignore|refuse|off},
 * {@code api on|off}, {@code walkers}, {@code ragdolls}, {@code ragdoll <pos> [velocity]}, {@code walkerdrive <keys>},
 * {@code walker <type> <pos> [facing]}, {@code simassemble <assembler> <from>}, {@code assembler <pos>},
 * {@code elevator <pulley> [floor]}, {@code reroot <index>} and {@code pymdrive <scale> <ticks>} (operators only).
 * Registered only with Sable present.
 */
public final class IPStraddleCommand {
    private IPStraddleCommand() {
    }

    public static void register(final CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(IPRevampedIds.MOD_ID)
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
                                .then(Commands.literal("plotpos")
                                        .then(Commands.literal("write").then(Commands.argument("pos", Vec3Argument.vec3(false))
                                                .executes(IPStraddleCommand::writePlotPositions)))
                                        .then(Commands.literal("read").executes(IPStraddleCommand::readPlotPositions)))
                                .then(Commands.literal("sessions").executes(IPStraddleCommand::listSessions))
                                .then(Commands.literal("check")
                                        .then(Commands.literal("ignore").executes(context -> setCheck(context, ShipUse.IGNORE)))
                                        .then(Commands.literal("refuse").executes(context -> setCheck(context, ShipUse.REFUSE)))
                                        .then(Commands.literal("off").executes(context -> setCheck(context, null))))
                                .then(Commands.literal("api")
                                        .then(Commands.literal("on").executes(context -> setApiLog(context, true)))
                                        .then(Commands.literal("off").executes(context -> setApiLog(context, false))))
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
        if (!ModList.get().isLoaded("create")
            || !IPElevatorPortals.debugClick(context.getSource().getLevel(), pulley)) {
            context.getSource().sendFailure(Component.literal("No elevator pulley at " + pulley.toShortString()));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("Clicked the elevator pulley at " + pulley.toShortString()), true);
        return 1;
    }

    /** Test hook: picks the n-th floor from the bottom on a Create elevator's car, as its controls do. */
    private static int targetElevator(final CommandContext<CommandSourceStack> context) {
        final BlockPos pulley = BlockPosArgument.getBlockPos(context, "pulley");
        final String done = ModList.get().isLoaded("create")
            ? IPElevatorPortals.debugTarget(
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
        for (final ServerSubLevel ship : container == null ? List.<ServerSubLevel>of() : container.getAllSubLevels()) {
            final String error = IPPymCompat.debugDrive(ship, scale, ticks);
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

    /**
     * Test hook: every ship's sessions as the public API gives them ({@code IPStraddleAPI}), with which session
     * the corners of its world box furthest past and furthest before each plane belong to ({@code sessionAt}).
     */
    private static int listSessions(final CommandContext<CommandSourceStack> context) {
        int count = 0;
        for (final ServerLevel level : context.getSource().getServer().getAllLevels()) {
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            for (final ServerSubLevel ship : container.getAllSubLevels()) {
                final var box = IPSableBridge.worldAabb(ship);
                final int planes = IPStraddleCut.sourceLocalPlanes(level, ship, ship.logicalPose()).size();
                for (final IPStraddleAPI.ShipSession session : IPStraddleAPI.sessionsOf(ship)) {
                    count++;
                    Vec3 far = null;
                    Vec3 near = null;
                    for (int corner = 0; corner < 8; corner++) {
                        final var c = new Vec3((corner & 1) == 0 ? box.minX : box.maxX,
                                (corner & 2) == 0 ? box.minY : box.maxY, (corner & 4) == 0 ? box.minZ : box.maxZ);
                        final double d = session.planeNormal().dot(c.subtract(session.planePoint()));
                        far = far == null || d > session.planeNormal().dot(far.subtract(session.planePoint())) ? c : far;
                        near = near == null || d < session.planeNormal().dot(near.subtract(session.planePoint())) ? c : near;
                    }
                    final var farAt = IPStraddleAPI.sessionAt(ship, far);
                    final var nearAt = IPStraddleAPI.sessionAt(ship, near);
                    final var carriers = session.carriers();
                    final String line = String.format(Locale.ROOT,
                            "Session of ship %s in %s: portal %s to %s, plane %.2f %.2f %.2f normal %.3f %.3f %.3f, half %.2f x %.2f, scale %.3f, carriers %s; far corner past %s (%s), near corner past %s (%s); %d cut plane(s)",
                            ship.getUniqueId(), level.dimension().location(), session.portal(), session.destDim().location(),
                            session.planePoint().x, session.planePoint().y, session.planePoint().z,
                            session.planeNormal().x, session.planeNormal().y, session.planeNormal().z,
                            session.halfW(), session.halfH(), session.map().scale(),
                            carriers == null ? "none" : carriers.source() + " -> " + carriers.destination() + " (scale " + carriers.map().scale() + ")",
                            session.isPast(far), farAt == null ? "no session" : farAt.portal().equals(session.portal()) ? "this session" : "portal " + farAt.portal(),
                            session.isPast(near), nearAt == null ? "no session" : nearAt.portal().equals(session.portal()) ? "this session" : "portal " + nearAt.portal(),
                            planes);
                    context.getSource().sendSuccess(() -> Component.literal(line), true);
                }
            }
        }
        final int sessions = count;
        context.getSource().sendSuccess(() -> Component.literal(sessions + " session(s)"), true);
        return sessions;
    }

    private static final Logger LOGGER = LogUtils.getLogger();
    @Nullable
    private static ShipUse checkAnswer;
    private static boolean checkRegistered;

    /** Test hook: answers every {@code ShipPortalCheckEvent} with {@code answer}, as a mod's listener would (null: no answer). */
    private static int setCheck(final CommandContext<CommandSourceStack> context,
                                @Nullable final ShipUse answer) {
        checkAnswer = answer;
        if (answer != null && !checkRegistered) {
            checkRegistered = true;
            NeoForge.EVENT_BUS.addListener(ShipPortalCheckEvent.class, event -> {
                if (checkAnswer != null) {
                    event.decide(checkAnswer);
                }
            });
        }
        context.getSource().sendSuccess(() -> Component.literal("Ship portal check answered with: " + (answer == null ? "nothing" : answer)), true);
        return 1;
    }

    private static boolean apiLog;
    private static boolean apiLogRegistered;

    /**
     * Test hook: logs every call of {@code IPShipCrossingAPI}'s listeners (a listener registered once, as a
     * mod would, that logs while this is on).
     */
    private static int setApiLog(final CommandContext<CommandSourceStack> context, final boolean on) {
        apiLog = on;
        if (on && !apiLogRegistered) {
            apiLogRegistered = true;
            IPShipCrossingAPI.addListener(new IPShipCrossingAPI.Listener() {
                @Override
                public void beforeMove(final IPShipCrossingAPI.ShipMove move) {
                    if (apiLog) {
                        final Vec3 at = new Vec3(move.oldPose().position().x(),
                                move.oldPose().position().y(), move.oldPose().position().z());
                        LOGGER.info("[IPStraddleAPI] beforeMove ship {} {} -> {}, travelling {}, centre maps to {}", move.ship().getUniqueId(),
                                move.source().dimension().location(), move.destination().dimension().location(), move.travelling().size(),
                                move.mapPoint(at));
                    }
                }

                @Override
                public void afterMoved(final IPShipCrossingAPI.GroupMoved moved) {
                    if (apiLog) {
                        LOGGER.info("[IPStraddleAPI] afterMoved {} -> {}, shifts {}, stayed {}", moved.source().dimension().location(),
                                moved.destination().dimension().location(), moved.shifts(), moved.stayed());
                    }
                }

                @Override
                public void moveFailed(final IPShipCrossingAPI.ShipMove move,
                                       final ServerSubLevel restored, final BlockPos shift) {
                    if (apiLog) {
                        LOGGER.info("[IPStraddleAPI] moveFailed ship {}, restored {}, shift {}", move.ship().getUniqueId(),
                                restored != null, shift);
                    }
                }
            });
        }
        context.getSource().sendSuccess(() -> Component.literal("Logging ship crossing API calls: " + (on ? "on" : "off")), true);
        return 1;
    }

    /**
     * Test hook for the saved plot positions pass ({@code IPSavedPlotPositions}), {@code plotpos write <pos>}: saves the
     * position of the block entity on the ship at world position {@code pos} into its NeoForge data in every form a mod
     * might use (an {@code int[3]}, an {@code {X,Y,Z}} compound, a long, an item stack's custom data, a list of
     * {@code {x,y,z}}, a {@code GlobalPos} in its own dimension and one in another) plus a control far outside the plot.
     */
    private static int writePlotPositions(final CommandContext<CommandSourceStack> context) {
        final ServerLevel level = context.getSource().getLevel();
        final Vec3 at = Vec3Argument.getVec3(context, "pos");
        BlockEntity found = null;
        final ServerSubLevelContainer ships = SubLevelContainer.getContainer(level);
        for (final SubLevel ship : ships == null ? List.<ServerSubLevel>of() : ships.getAllSubLevels()) {
            final BlockPos plot = BlockPos.containing(ship.logicalPose().transformPositionInverse(at));
            final BlockEntity blockEntity = level.getBlockEntity(plot);
            if (blockEntity != null) {
                found = blockEntity;
            }
        }
        if (found == null) {
            context.getSource().sendFailure(Component.literal("No block entity on a ship at " + at));
            return 0;
        }
        final BlockPos own = found.getBlockPos();
        final CompoundTag data = found.getPersistentData();
        data.putIntArray("ipTestArray", new int[]{own.getX(), own.getY(), own.getZ()});
        final CompoundTag upper = new CompoundTag();
        upper.putInt("X", own.getX());
        upper.putInt("Y", own.getY());
        upper.putInt("Z", own.getZ());
        data.put("ipTestUpper", upper);
        data.putLong("ipTestLong", own.asLong());
        final CompoundTag stack = new CompoundTag();
        stack.putString("id", "minecraft:stick");
        final CompoundTag custom = new CompoundTag();
        custom.putIntArray("link", new int[]{own.getX(), own.getY(), own.getZ()});
        stack.put("custom", custom);
        data.put("ipTestStack", stack);
        final ListTag list = new ListTag();
        final CompoundTag lower = new CompoundTag();
        lower.putInt("x", own.getX());
        lower.putInt("y", own.getY());
        lower.putInt("z", own.getZ());
        list.add(lower);
        data.put("ipTestList", list);
        data.putIntArray("ipTestControl", new int[]{own.getX() + 1_000_000, own.getY(), own.getZ()});
        // a GlobalPos: the dimension beside the position follows the ship; one naming another dimension stays
        final CompoundTag global = new CompoundTag();
        global.putString("dimension", found.getLevel().dimension().location().toString());
        global.putIntArray("pos", new int[]{own.getX(), own.getY(), own.getZ()});
        data.put("ipTestGlobal", global);
        final CompoundTag otherGlobal = new CompoundTag();
        otherGlobal.putString("dimension", "minecraft:the_nether");
        otherGlobal.putIntArray("pos", new int[]{own.getX(), own.getY(), own.getZ()});
        data.put("ipTestGlobalOther", otherGlobal);
        found.setChanged();
        context.getSource().sendSuccess(() -> Component.literal("Saved plot position " + own.toShortString() + " in six forms"), true);
        return 1;
    }

    /**
     * Test hook, {@code plotpos read}, the other half of {@code plotpos write} after a move: finds every block entity on a
     * ship that holds the test data, and says whether each form still names it.
     */
    private static int readPlotPositions(final CommandContext<CommandSourceStack> context) {
        int found = 0;
        for (final ServerLevel level : context.getSource().getServer().getAllLevels()) {
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            for (final ServerSubLevel ship : container.getAllSubLevels()) {
                for (final var holder : ship.getPlot().getLoadedChunks()) {
                    for (final BlockEntity blockEntity : holder.getChunk().getBlockEntities().values()) {
                        if (blockEntity.getPersistentData().contains("ipTestArray")) {
                            found++;
                            checkPlotPositions(context, blockEntity);
                        }
                    }
                }
            }
        }
        if (found == 0) {
            context.getSource().sendFailure(Component.literal("No block entity on a ship holds the test positions"));
        }
        return found;
    }

    /** Says whether each form of the test data on {@code found} still names it (and where the controls point). */
    private static void checkPlotPositions(final CommandContext<CommandSourceStack> context, final BlockEntity found) {
        final BlockPos own = found.getBlockPos();
        final CompoundTag data = found.getPersistentData();
        final List<String> wrong = new ArrayList<>();
        final int[] array = data.getIntArray("ipTestArray");
        if (!Arrays.equals(array, new int[]{own.getX(), own.getY(), own.getZ()})) {
            wrong.add("int[3] " + Arrays.toString(array));
        }
        final CompoundTag upper = data.getCompound("ipTestUpper");
        if (upper.getInt("X") != own.getX() || upper.getInt("Y") != own.getY() || upper.getInt("Z") != own.getZ()) {
            wrong.add("{X,Y,Z} " + upper);
        }
        if (data.getLong("ipTestLong") != own.asLong()) {
            wrong.add("long " + BlockPos.of(data.getLong("ipTestLong")).toShortString());
        }
        if (!Arrays.equals(data.getCompound("ipTestStack").getCompound("custom").getIntArray("link"), new int[]{own.getX(), own.getY(), own.getZ()})) {
            wrong.add("stack " + data.getCompound("ipTestStack"));
        }
        final CompoundTag lower = data.getList("ipTestList", Tag.TAG_COMPOUND).getCompound(0);
        if (lower.getInt("x") != own.getX() || lower.getInt("y") != own.getY() || lower.getInt("z") != own.getZ()) {
            wrong.add("list " + lower);
        }
        if (data.contains("ipTestGlobal")) {
            final CompoundTag global = data.getCompound("ipTestGlobal");
            if (!Arrays.equals(global.getIntArray("pos"), new int[]{own.getX(), own.getY(), own.getZ()})
                    || !global.getString("dimension").equals(found.getLevel().dimension().location().toString())) {
                wrong.add("GlobalPos " + global);
            }
        }
        final int[] control = data.getIntArray("ipTestControl");
        final String text = "Plot position " + own.toShortString() + " in " + found.getLevel().dimension().location() + ": "
                + (wrong.isEmpty() ? "all forms match" : "wrong: " + wrong) + "; control " + Arrays.toString(control)
                + ", other GlobalPos " + data.getCompound("ipTestGlobalOther").getString("dimension");
        context.getSource().sendSuccess(() -> Component.literal(text), true);
    }

    /**
     * Test hook: lists the ships of the command's dimension joined to other ships, with their partners, and the springs
     * between them.
     */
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
