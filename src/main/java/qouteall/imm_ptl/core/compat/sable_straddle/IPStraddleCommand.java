/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_straddle;

import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import qouteall.imm_ptl.core.compat.IPRevampedIds;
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
 * {@code /immersive_portals_revamped straddle on|off|status}, {@code /immersive_portals_revamped straddle debug on|off}
 * and the test hooks {@code /immersive_portals_revamped straddle debug rope <from> <to>}, {@code debug swivel},
 * {@code debug joints}, {@code debug walker <type> <pos> [facing]}, {@code debug walkers}, {@code debug walkerdrive
 * <keys>}, {@code debug simassemble <assembler> <from>}, {@code debug reroot <n>}, {@code debug assembler <pos>},
 * {@code debug elevator <pulley> [floor]} and {@code debug pymdrive <scale> <ticks>} (operators only).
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
                                        .then(Commands.literal("write").then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.Vec3Argument.vec3(false))
                                                .executes(context -> plotPositions(context, true))))
                                        .then(Commands.literal("read").executes(IPStraddleCommand::readPlotPositions)))
                                .then(Commands.literal("sessions").executes(IPStraddleCommand::listSessions))
                                .then(Commands.literal("check")
                                        .then(Commands.literal("ignore").executes(context -> setCheck(context, iprevamped.api.ShipPortalCheckEvent.Decision.IGNORE_PORTAL)))
                                        .then(Commands.literal("refuse").executes(context -> setCheck(context, iprevamped.api.ShipPortalCheckEvent.Decision.REFUSE)))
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
    /**
     * Every ship's sessions as the public API gives them ({@code iprevamped.api.IPStraddleAPI}), with which session
     * the corners of its world box furthest past and furthest before each plane belong to ({@code sessionAt}).
     */
    private static int listSessions(final CommandContext<CommandSourceStack> context) {
        int count = 0;
        for (final net.minecraft.server.level.ServerLevel level : context.getSource().getServer().getAllLevels()) {
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            for (final ServerSubLevel ship : container.getAllSubLevels()) {
                final var box = qouteall.imm_ptl.core.compat.sable_integration.IPSableBridge.worldAabb(ship);
                final int planes = IPStraddleCut.sourceLocalPlanes(level, ship, ship.logicalPose()).size();
                for (final iprevamped.api.IPStraddleAPI.ShipSession session : iprevamped.api.IPStraddleAPI.sessionsOf(ship)) {
                    count++;
                    net.minecraft.world.phys.Vec3 far = null;
                    net.minecraft.world.phys.Vec3 near = null;
                    for (int corner = 0; corner < 8; corner++) {
                        final var c = new net.minecraft.world.phys.Vec3((corner & 1) == 0 ? box.minX : box.maxX,
                                (corner & 2) == 0 ? box.minY : box.maxY, (corner & 4) == 0 ? box.minZ : box.maxZ);
                        final double d = session.planeNormal().dot(c.subtract(session.planePoint()));
                        far = far == null || d > session.planeNormal().dot(far.subtract(session.planePoint())) ? c : far;
                        near = near == null || d < session.planeNormal().dot(near.subtract(session.planePoint())) ? c : near;
                    }
                    final var farAt = iprevamped.api.IPStraddleAPI.sessionAt(ship, far);
                    final var nearAt = iprevamped.api.IPStraddleAPI.sessionAt(ship, near);
                    final var carriers = session.carriers();
                    final String line = String.format(java.util.Locale.ROOT,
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

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    @org.jetbrains.annotations.Nullable
    private static iprevamped.api.ShipPortalCheckEvent.Decision checkAnswer;
    private static boolean checkRegistered;

    /** Test hook: answers every {@code iprevamped.api.ShipPortalCheckEvent} with {@code answer}, as a mod's listener would (null: no answer). */
    private static int setCheck(final CommandContext<CommandSourceStack> context,
                                @org.jetbrains.annotations.Nullable final iprevamped.api.ShipPortalCheckEvent.Decision answer) {
        checkAnswer = answer;
        if (answer != null && !checkRegistered) {
            checkRegistered = true;
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(iprevamped.api.ShipPortalCheckEvent.class, event -> {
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
     * Test hook: logs every call of {@code iprevamped.api.IPShipCrossingAPI}'s listeners (a listener registered once, as a
     * mod would, that logs while this is on).
     */
    private static int setApiLog(final CommandContext<CommandSourceStack> context, final boolean on) {
        apiLog = on;
        if (on && !apiLogRegistered) {
            apiLogRegistered = true;
            iprevamped.api.IPShipCrossingAPI.addListener(new iprevamped.api.IPShipCrossingAPI.Listener() {
                @Override
                public void beforeMove(final iprevamped.api.IPShipCrossingAPI.ShipMove move) {
                    if (apiLog) {
                        final net.minecraft.world.phys.Vec3 at = new net.minecraft.world.phys.Vec3(move.oldPose().position().x(),
                                move.oldPose().position().y(), move.oldPose().position().z());
                        LOGGER.info("[IPStraddleAPI] beforeMove ship {} {} -> {}, travelling {}, centre maps to {}", move.ship().getUniqueId(),
                                move.source().dimension().location(), move.destination().dimension().location(), move.travelling().size(),
                                move.mapPoint(at));
                    }
                }

                @Override
                public void afterMoved(final iprevamped.api.IPShipCrossingAPI.GroupMoved moved) {
                    if (apiLog) {
                        LOGGER.info("[IPStraddleAPI] afterMoved {} -> {}, shifts {}, stayed {}", moved.source().dimension().location(),
                                moved.destination().dimension().location(), moved.shifts(), moved.stayed());
                    }
                }

                @Override
                public void moveFailed(final iprevamped.api.IPShipCrossingAPI.ShipMove move,
                                       final dev.ryanhcode.sable.sublevel.ServerSubLevel restored, final net.minecraft.core.BlockPos shift) {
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
     * Test hook for the saved plot positions pass ({@code IPSavedPlotPositions}): {@code write} saves the position of the
     * block entity on the ship at world position {@code pos} into its NeoForge data in every form a mod might use (an
     * {@code int[3]}, an {@code {X,Y,Z}} compound, a long, an item stack's custom data, a list of {@code {x,y,z}}) plus a
     * control far outside the plot; {@code read}, after a move, says whether each still names the block entity.
     */
    private static int plotPositions(final CommandContext<CommandSourceStack> context, final boolean write) {
        final net.minecraft.server.level.ServerLevel level = context.getSource().getLevel();
        final net.minecraft.world.phys.Vec3 at = net.minecraft.commands.arguments.coordinates.Vec3Argument.getVec3(context, "pos");
        net.minecraft.world.level.block.entity.BlockEntity found = null;
        final ServerSubLevelContainer ships = SubLevelContainer.getContainer(level);
        for (final dev.ryanhcode.sable.sublevel.SubLevel ship : ships == null ? java.util.List.<ServerSubLevel>of() : ships.getAllSubLevels()) {
            final net.minecraft.core.BlockPos plot = net.minecraft.core.BlockPos.containing(ship.logicalPose().transformPositionInverse(at));
            final net.minecraft.world.level.block.entity.BlockEntity blockEntity = level.getBlockEntity(plot);
            if (blockEntity != null) {
                found = blockEntity;
            }
        }
        if (found == null) {
            context.getSource().sendFailure(Component.literal("No block entity on a ship at " + at));
            return 0;
        }
        final net.minecraft.core.BlockPos own = found.getBlockPos();
        final net.minecraft.nbt.CompoundTag data = found.getPersistentData();
        {
            data.putIntArray("ipTestArray", new int[]{own.getX(), own.getY(), own.getZ()});
            final net.minecraft.nbt.CompoundTag upper = new net.minecraft.nbt.CompoundTag();
            upper.putInt("X", own.getX());
            upper.putInt("Y", own.getY());
            upper.putInt("Z", own.getZ());
            data.put("ipTestUpper", upper);
            data.putLong("ipTestLong", own.asLong());
            final net.minecraft.nbt.CompoundTag stack = new net.minecraft.nbt.CompoundTag();
            stack.putString("id", "minecraft:stick");
            final net.minecraft.nbt.CompoundTag custom = new net.minecraft.nbt.CompoundTag();
            custom.putIntArray("link", new int[]{own.getX(), own.getY(), own.getZ()});
            stack.put("custom", custom);
            data.put("ipTestStack", stack);
            final net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
            final net.minecraft.nbt.CompoundTag lower = new net.minecraft.nbt.CompoundTag();
            lower.putInt("x", own.getX());
            lower.putInt("y", own.getY());
            lower.putInt("z", own.getZ());
            list.add(lower);
            data.put("ipTestList", list);
            data.putIntArray("ipTestControl", new int[]{own.getX() + 1_000_000, own.getY(), own.getZ()});
            // a GlobalPos: the dimension beside the position follows the ship; one naming another dimension stays
            final net.minecraft.nbt.CompoundTag global = new net.minecraft.nbt.CompoundTag();
            global.putString("dimension", found.getLevel().dimension().location().toString());
            global.putIntArray("pos", new int[]{own.getX(), own.getY(), own.getZ()});
            data.put("ipTestGlobal", global);
            final net.minecraft.nbt.CompoundTag otherGlobal = new net.minecraft.nbt.CompoundTag();
            otherGlobal.putString("dimension", "minecraft:the_nether");
            otherGlobal.putIntArray("pos", new int[]{own.getX(), own.getY(), own.getZ()});
            data.put("ipTestGlobalOther", otherGlobal);
            found.setChanged();
            context.getSource().sendSuccess(() -> Component.literal("Saved plot position " + own.toShortString() + " in six forms"), true);
            return 1;
        }
    }

    /** Test hook, the other half of {@code plotpos write}: finds the block entity on any ship that holds the test data, and checks it. */
    private static int readPlotPositions(final CommandContext<CommandSourceStack> context) {
        int found = 0;
        for (final net.minecraft.server.level.ServerLevel level : context.getSource().getServer().getAllLevels()) {
            final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            for (final ServerSubLevel ship : container.getAllSubLevels()) {
                for (final var holder : ship.getPlot().getLoadedChunks()) {
                    for (final net.minecraft.world.level.block.entity.BlockEntity blockEntity : holder.getChunk().getBlockEntities().values()) {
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

    private static int checkPlotPositions(final CommandContext<CommandSourceStack> context,
                                          final net.minecraft.world.level.block.entity.BlockEntity found) {
        final net.minecraft.core.BlockPos own = found.getBlockPos();
        final net.minecraft.nbt.CompoundTag data = found.getPersistentData();
        final java.util.List<String> wrong = new java.util.ArrayList<>();
        final int[] array = data.getIntArray("ipTestArray");
        if (!java.util.Arrays.equals(array, new int[]{own.getX(), own.getY(), own.getZ()})) {
            wrong.add("int[3] " + java.util.Arrays.toString(array));
        }
        final net.minecraft.nbt.CompoundTag upper = data.getCompound("ipTestUpper");
        if (upper.getInt("X") != own.getX() || upper.getInt("Y") != own.getY() || upper.getInt("Z") != own.getZ()) {
            wrong.add("{X,Y,Z} " + upper);
        }
        if (data.getLong("ipTestLong") != own.asLong()) {
            wrong.add("long " + net.minecraft.core.BlockPos.of(data.getLong("ipTestLong")).toShortString());
        }
        if (!java.util.Arrays.equals(data.getCompound("ipTestStack").getCompound("custom").getIntArray("link"), new int[]{own.getX(), own.getY(), own.getZ()})) {
            wrong.add("stack " + data.getCompound("ipTestStack"));
        }
        final net.minecraft.nbt.CompoundTag lower = data.getList("ipTestList", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        if (lower.getInt("x") != own.getX() || lower.getInt("y") != own.getY() || lower.getInt("z") != own.getZ()) {
            wrong.add("list " + lower);
        }
        if (data.contains("ipTestGlobal")) {
            final net.minecraft.nbt.CompoundTag global = data.getCompound("ipTestGlobal");
            if (!java.util.Arrays.equals(global.getIntArray("pos"), new int[]{own.getX(), own.getY(), own.getZ()})
                    || !global.getString("dimension").equals(found.getLevel().dimension().location().toString())) {
                wrong.add("GlobalPos " + global);
            }
        }
        final int[] control = data.getIntArray("ipTestControl");
        final String text = "Plot position " + own.toShortString() + " in " + found.getLevel().dimension().location() + ": "
                + (wrong.isEmpty() ? "all forms match" : "wrong: " + wrong) + "; control " + java.util.Arrays.toString(control)
                + ", other GlobalPos " + data.getCompound("ipTestGlobalOther").getString("dimension");
        context.getSource().sendSuccess(() -> Component.literal(text), true);
        return wrong.isEmpty() ? 1 : 0;
    }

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
