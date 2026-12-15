/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mounted_portals;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.Vector3d;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.commands.PortalCommand;
import qouteall.imm_ptl.core.compat.IPRevampedIds;
import qouteall.imm_ptl.core.platform_specific.IPConfig;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalExtension;
import qouteall.imm_ptl.peripheral.wand.PortalWandInteraction;
import qouteall.imm_ptl.peripheral.wand.ProtoPortal;
import qouteall.imm_ptl.peripheral.wand.ProtoPortalSide;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * {@code /immersive_portals_revamped shipportals on|off|limited [range]|status}, {@code mount|unmount [portals]}
 * (custom portals: the one the player looks at, or the given portal entities) and the test hooks
 * {@code /immersive_portals_revamped shipportals debug light <pos>}, {@code debug wand <a> <b> <c> <dimension> <d> <e>
 * <f>} and {@code debug disassemble <pos> <goal> <quarterTurns>}
 * (operators only). Registered only with Sable present.
 */
public final class IPShipPortalCommand {
    private IPShipPortalCommand() {
    }

    public static void register(final CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(IPRevampedIds.MOD_ID)
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("shipportals")
                        .then(Commands.literal("on").executes(context -> setMode(context, IPGlobal.ShipPortalMode.unlimited)))
                        .then(Commands.literal("off").executes(context -> setMode(context, IPGlobal.ShipPortalMode.off)))
                        .then(Commands.literal("limited")
                                .executes(context -> setMode(context, IPGlobal.ShipPortalMode.limited))
                                .then(Commands.argument("range", IntegerArgumentType.integer(IPConfig.SHIP_PORTAL_RANGE_MIN, IPConfig.SHIP_PORTAL_RANGE_MAX))
                                        .executes(context -> {
                                            IPShipPortals.setRange(IntegerArgumentType.getInteger(context, "range"));
                                            return setMode(context, IPGlobal.ShipPortalMode.limited);
                                        })))
                        .then(Commands.literal("status").executes(IPShipPortalCommand::status))
                        .then(Commands.literal("mount")
                                .executes(context -> mount(context, true, pointed(context)))
                                .then(Commands.argument("portals", EntityArgument.entities())
                                        .executes(context -> mount(context, true, EntityArgument.getEntities(context, "portals")))))
                        .then(Commands.literal("unmount")
                                .executes(context -> mount(context, false, pointed(context)))
                                .then(Commands.argument("portals", EntityArgument.entities())
                                        .executes(context -> mount(context, false, EntityArgument.getEntities(context, "portals")))))
                        .then(Commands.literal("debug")
                                .then(Commands.literal("light")
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(IPShipPortalCommand::light)))
                                .then(Commands.literal("random-tick")
                                        .then(Commands.argument("from", BlockPosArgument.blockPos())
                                                .then(Commands.argument("to", BlockPosArgument.blockPos())
                                                        .executes(IPShipPortalCommand::randomTick))))
                                .then(Commands.literal("assemble-solid")
                                        .then(Commands.argument("from", BlockPosArgument.blockPos())
                                                .then(Commands.argument("to", BlockPosArgument.blockPos())
                                                        .executes(IPShipPortalCommand::assembleSolid))))
                                .then(Commands.literal("wand")
                                        .then(wandCorners("a", "b", "c", Commands.argument("dimension", DimensionArgument.dimension())
                                                .then(wandCorners("d", "e", "f", null)))))
                                .then(Commands.literal("pocket")
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(IPShipPortalCommand::pocket)))
                                .then(Commands.literal("place")
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .then(Commands.argument("face", StringArgumentType.word())
                                                        .then(Commands.argument("item", ResourceLocationArgument.id())
                                                                .executes(IPShipPortalCommand::place)))))
                                .then(Commands.literal("gunfire")
                                        .then(Commands.argument("from", Vec3Argument.vec3(false))
                                                .then(Commands.argument("at", Vec3Argument.vec3(false))
                                                        .then(Commands.argument("side", StringArgumentType.word())
                                                                .executes(IPShipPortalCommand::gunFire)))))
                                .then(Commands.literal("portals")
                                        .then(Commands.argument("pos", Vec3Argument.vec3(false))
                                                .then(Commands.argument("radius", IntegerArgumentType.integer(1, 512))
                                                        .executes(IPShipPortalCommand::listPortals))))
                                .then(Commands.literal("unpocket")
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(IPShipPortalCommand::unpocket)))
                                .then(Commands.literal("apimount")
                                        .then(Commands.argument("portals", EntityArgument.entities())
                                                .then(Commands.argument("shipPos", net.minecraft.commands.arguments.coordinates.Vec3Argument.vec3(false))
                                                        .executes(IPShipPortalCommand::apiMount))))
                                .then(Commands.literal("disassemble")
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .then(Commands.argument("goal", BlockPosArgument.blockPos())
                                                        .then(Commands.argument("quarterTurns", IntegerArgumentType.integer(0, 3))
                                                                .executes(IPShipPortalCommand::disassemble))))))));
    }

    /**
     * Test hook: mounts the near end of each given portal's cluster on the ship at world position {@code shipPos} through
     * {@code iprevamped.api.IPShipPortalsAPI.mount}, with the plot pose another mod would work out (the portal's present
     * pose in the ship's plot), against which the same mount by {@code shipportals mount} can be compared.
     */
    private static int apiMount(final CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        final ServerLevel level = context.getSource().getLevel();
        final Vec3 at = net.minecraft.commands.arguments.coordinates.Vec3Argument.getVec3(context, "shipPos");
        ServerSubLevel found = null;
        for (final SubLevel candidate : Sable.HELPER.getAllIntersecting(level, new BoundingBox3d(new AABB(at, at).inflate(0.01)))) {
            if (candidate instanceof final ServerSubLevel server
                    && Sable.HELPER.getContaining(level, candidate.logicalPose().transformPositionInverse(at)) == candidate) {
                found = server;
            }
        }
        if (found == null) {
            context.getSource().sendFailure(Component.literal("No ship at " + at));
            return 0;
        }
        final ServerSubLevel ship = found;
        int done = 0;
        for (final Entity entity : EntityArgument.getEntities(context, "portals")) {
            if (!(entity instanceof final Portal portal)) {
                continue;
            }
            final Pose3dc pose = ship.logicalPose();
            final Vec3 plotPos = pose.transformPositionInverse(portal.getOriginPos());
            final qouteall.q_misc_util.my_util.DQuaternion orientation = qouteall.imm_ptl.core.portal.PortalManipulation.getPortalOrientationQuaternion(
                    pose.transformNormalInverse(portal.getAxisW()).normalize(), pose.transformNormalInverse(portal.getAxisH()).normalize());
            final String refusal = iprevamped.api.IPShipPortalsAPI.mount(portal, iprevamped.api.IPShipPortalsAPI.End.NEAR, ship, plotPos, orientation);
            if (refusal != null) {
                context.getSource().sendFailure(Component.literal("Portal " + portal.getUUID() + " not mounted by the API: " + refusal));
                continue;
            }
            done++;
            final UUID carrier = iprevamped.api.IPShipPortalsAPI.carrierOf(portal, iprevamped.api.IPShipPortalsAPI.End.NEAR);
            context.getSource().sendSuccess(() -> Component.literal("Portal " + portal.getUUID() + " mounted by the API on " + carrier), true);
            // mountOf gives back what mount took; mounting again with it keeps the same driver (does nothing)
            final iprevamped.api.IPShipPortalsAPI.Mount near = iprevamped.api.IPShipPortalsAPI.mountOf(portal, iprevamped.api.IPShipPortalsAPI.End.NEAR);
            final iprevamped.api.IPShipPortalsAPI.Mount far = iprevamped.api.IPShipPortalsAPI.mountOf(portal, iprevamped.api.IPShipPortalsAPI.End.FAR);
            final Portal holder = portal.getAnimationHolder() != null ? portal.getAnimationHolder() : portal;
            final IPShipPortalDriver before = IPShipPortalAnchors.driverOf(holder, IPShipPortalAnchors.isHolderSide(portal, holder));
            final String again = near == null ? "no mount"
                    : iprevamped.api.IPShipPortalsAPI.mount(portal, iprevamped.api.IPShipPortalsAPI.End.NEAR, ship, near.plotPos(), near.plotOrientation());
            final IPShipPortalDriver after = IPShipPortalAnchors.driverOf(holder, IPShipPortalAnchors.isHolderSide(portal, holder));
            final String moved = iprevamped.api.IPShipPortalsAPI.mount(portal, iprevamped.api.IPShipPortalsAPI.End.NEAR, ship,
                    plotPos.add(0.0, 0.0, 0.0), orientation);
            final IPShipPortalDriver last = IPShipPortalAnchors.driverOf(holder, IPShipPortalAnchors.isHolderSide(portal, holder));
            context.getSource().sendSuccess(() -> Component.literal(String.format(
                    "API mountOf: near %s, plot pos given %s, matches %s; far %s; mounted again: %s, same driver %s; with the pose recomputed: %s, same driver %s",
                    near == null ? "none" : near.carrier(), plotPos, near != null && near.plotPos().distanceTo(plotPos) < 1.0e-9,
                    far == null ? "none" : far.carrier(), again == null ? "ok" : again, before == after,
                    moved == null ? "ok" : moved, after == last)), true);
        }
        return done;
    }

    /** Three corner arguments of {@code debug wand}, then {@code next} (or the command's end). */
    private static com.mojang.brigadier.builder.ArgumentBuilder<CommandSourceStack, ?> wandCorners(
            final String a, final String b, final String c,
            @org.jetbrains.annotations.Nullable final com.mojang.brigadier.builder.ArgumentBuilder<CommandSourceStack, ?> next) {
        final com.mojang.brigadier.builder.ArgumentBuilder<CommandSourceStack, ?> last = Commands.argument(c, Vec3Argument.vec3(false));
        if (next == null) {
            last.executes(IPShipPortalCommand::wand);
        } else {
            last.then(next);
        }
        return Commands.argument(a, Vec3Argument.vec3(false)).then(Commands.argument(b, Vec3Argument.vec3(false)).then(last));
    }

    /** The portal the player running the command looks at (IP's own targeting), as a one-element list, or empty. */
    private static Collection<? extends Entity> pointed(final CommandContext<CommandSourceStack> context) {
        if (context.getSource().getEntity() instanceof final ServerPlayer player) {
            final Portal portal = PortalCommand.getPlayerPointingPortal(player, false);
            if (portal != null) {
                return List.of(portal);
            }
        }
        return List.of();
    }

    /**
     * {@code mount}: mounts each custom portal's side on the ship whose blocks it touches (docs/lessons/ship-mounted-portals.md).
     * {@code unmount}: leaves each mounted custom portal in the world where it is. One portal per cluster.
     */
    private static int mount(final CommandContext<CommandSourceStack> context, final boolean mount,
                             final Collection<? extends Entity> targets) {
        final List<Portal> portals = new ArrayList<>();
        final Set<UUID> seen = new HashSet<>();
        for (final Entity entity : targets) {
            if (entity instanceof final Portal portal && seen.add(portal.getUUID())) {
                portals.add(portal);
                PortalExtension.forClusterPortals(portal, p -> seen.add(p.getUUID()));
            }
        }
        if (portals.isEmpty()) {
            context.getSource().sendFailure(Component.literal("No portal: look at one, or give portal entities"));
            return 0;
        }
        int done = 0;
        for (final Portal portal : portals) {
            final String refusal = mount ? IPShipPortalAnchors.mountCustom(portal) : IPShipPortalAnchors.unmountCustom(portal, "unmounted by command");
            if (refusal != null) {
                context.getSource().sendFailure(Component.literal("Portal " + portal.getUUID() + " not "
                        + (mount ? "mounted: " : "unmounted: ") + refusal));
                continue;
            }
            done++;
            final String text = mount
                    ? "Portal " + portal.getUUID() + " mounted: " + IPShipPortalAnchors.describeEnds(portal)
                    : "Portal " + portal.getUUID() + " unmounted; it stays where it is";
            context.getSource().sendSuccess(() -> Component.literal(text), true);
        }
        return done;
    }

    private static int setMode(final CommandContext<CommandSourceStack> context, final IPGlobal.ShipPortalMode mode) {
        IPShipPortals.setMode(mode);
        return status(context);
    }

    private static int status(final CommandContext<CommandSourceStack> context) {
        final String mode = switch (IPShipPortals.mode()) {
            case off -> "off";
            case limited -> "on, limited to a range of " + IPConfig.getConfig().shipPortalRangeChunks + " chunks";
            case unlimited -> "on";
        };
        final String text = "Ship-mounted portals: " + mode
                + (IPShipPortals.propertyOverride() != null ? " (set by -D" + IPShipPortals.ENABLE_PROPERTY + ")" : "");
        context.getSource().sendSuccess(() -> Component.literal(text), true);
        for (final String line : IPShipPortalAnchors.describe()) {
            context.getSource().sendSuccess(() -> Component.literal("Mounted portal " + line), true);
        }
        return IPShipPortals.isEnabled() ? 1 : 0;
    }

    /**
     * Test hook: the portal wand's portal creation ({@link PortalWandInteraction#createFromProtoPortal}, the server half)
     * with the corners a, b, c (left bottom, right bottom, left top) of the first side in the command's level and d, e, f
     * of the second in {@code dimension}, given in world coordinates. A side whose first corner is on a ship gets its
     * corners in that ship's plot, as the wand's client sends them ({@code IPShipPortalWandClient}).
     */
    private static int wand(final CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        final CommandSourceStack source = context.getSource();
        final ProtoPortal proto = new ProtoPortal();
        proto.firstSide = wandSide(source.getLevel(), Vec3Argument.getVec3(context, "a"),
                Vec3Argument.getVec3(context, "b"), Vec3Argument.getVec3(context, "c"));
        proto.secondSide = wandSide(DimensionArgument.getDimension(context, "dimension"), Vec3Argument.getVec3(context, "d"),
                Vec3Argument.getVec3(context, "e"), Vec3Argument.getVec3(context, "f"));
        final boolean made = PortalWandInteraction.createFromProtoPortal(proto,
                message -> source.sendSuccess(() -> Component.literal("Wand: ").append(message), true));
        return made ? 1 : 0;
    }

    private static ProtoPortalSide wandSide(final ServerLevel level, final Vec3 leftBottom, final Vec3 rightBottom, final Vec3 leftTop) {
        for (final SubLevel ship : Sable.HELPER.getAllIntersecting(level, new BoundingBox3d(new AABB(leftBottom, leftBottom).inflate(0.01)))) {
            final Pose3dc pose = ship.logicalPose();
            if (Sable.HELPER.getContaining(level, pose.transformPositionInverse(leftBottom)) == ship) {
                final ProtoPortalSide side = new ProtoPortalSide(level.dimension(), pose.transformPositionInverse(leftBottom));
                side.rightBottom = pose.transformPositionInverse(rightBottom);
                side.leftTop = pose.transformPositionInverse(leftTop);
                return side;
            }
        }
        final ProtoPortalSide side = new ProtoPortalSide(level.dimension(), leftBottom);
        side.rightBottom = rightBottom;
        side.leftTop = leftTop;
        return side;
    }

    /**
     * Test hook: disassembles the ship whose block is at world position {@code pos} the way Create Aeronautics' physics
     * assembler does ({@code SimAssemblyHelper.disassembleSubLevel}), putting that block at {@code goal}, turned by
     * {@code quarterTurns} clockwise. Needs Simulated.
     */
    private static int disassemble(final CommandContext<CommandSourceStack> context) {
        if (!ModList.get().isLoaded("simulated")) {
            context.getSource().sendFailure(Component.literal("Needs Simulated (Create Aeronautics)"));
            return 0;
        }
        final ServerLevel level = context.getSource().getLevel();
        final BlockPos world = BlockPosArgument.getBlockPos(context, "pos");
        final BlockPos goal = BlockPosArgument.getBlockPos(context, "goal");
        final Rotation rotation = Rotation.values()[IntegerArgumentType.getInteger(context, "quarterTurns")];
        for (final SubLevel ship : Sable.HELPER.getAllIntersecting(level, new BoundingBox3d(world))) {
            final Vector3d local = ship.logicalPose().transformPositionInverse(
                    new Vector3d(world.getX() + 0.5, world.getY() + 0.5, world.getZ() + 0.5));
            final BlockPos plot = BlockPos.containing(local.x, local.y, local.z);
            if (Sable.HELPER.getContaining(level, plot) != ship || level.getBlockState(plot).isAir()) {
                continue;
            }
            dev.simulated_team.simulated.util.SimAssemblyHelper.disassembleSubLevel(level, ship, plot, goal, rotation, false);
            context.getSource().sendSuccess(() -> Component.literal(
                    "Disassembled ship " + ship.getUniqueId() + " from plot " + plot.toShortString() + " to " + goal.toShortString()), true);
            return 1;
        }
        context.getSource().sendFailure(Component.literal("No ship block at " + world.toShortString()));
        return 0;
    }

    /**
     * Test hook: assembles the blocks in a box the way Create Aeronautics' assemblers select them (Create's contraption
     * search leaves out blocks without collision, such as portal blocks) through Sable's assembly.
     */
    private static int assembleSolid(final CommandContext<CommandSourceStack> context) {
        final ServerLevel level = context.getSource().getLevel();
        final BlockPos from = BlockPosArgument.getBlockPos(context, "from");
        final BlockPos to = BlockPosArgument.getBlockPos(context, "to");
        final java.util.List<BlockPos> blocks = new java.util.ArrayList<>();
        for (final BlockPos pos : BlockPos.betweenClosed(from, to)) {
            final net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
            if (!state.isAir() && !state.getCollisionShape(level, pos).isEmpty()) {
                blocks.add(pos.immutable());
            }
        }
        if (blocks.isEmpty()) {
            context.getSource().sendFailure(Component.literal("Nothing solid to assemble"));
            return 0;
        }
        final dev.ryanhcode.sable.companion.math.BoundingBox3i bounds = dev.ryanhcode.sable.companion.math.BoundingBox3i.from(blocks);
        dev.ryanhcode.sable.api.SubLevelAssemblyHelper.assembleBlocks(level, blocks.get(0), blocks, bounds);
        context.getSource().sendSuccess(() -> Component.literal("Assembled " + blocks.size() + " solid blocks"), true);
        return 1;
    }

    /**
     * Test hook: places fire on the ship block that is at the given world position, as flint and steel would (headless
     * tests cannot click). Fire placed in a ship's plot lights a portal frame through the same path as in the world.
     */
    /**
     * {@code debug pocket <pos>}: a fake player packs the ship nearest to the world position {@code pos} (within 4
     * blocks) into a Create: Pocket Sized cardboard box, as a player's sneaking right-click on it with the box does. The
     * ship must be small enough for Pocket (1/16). The packed case stays in the fake player's hand for {@code unpocket}.
     */
    private static int pocket(final CommandContext<CommandSourceStack> context) {
        final ServerLevel level = context.getSource().getLevel();
        final BlockPos world = BlockPosArgument.getBlockPos(context, "pos");
        final Item box = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("pocket", "empty_box"));
        if (box == Items.AIR) {
            context.getSource().sendFailure(Component.literal("Create: Pocket Sized is not loaded"));
            return 0;
        }
        SubLevel nearest = null;
        double best = Double.MAX_VALUE;
        for (final SubLevel ship : Sable.HELPER.getAllIntersecting(level, new BoundingBox3d(new AABB(world).inflate(4)))) {
            final double distance = ship.logicalPose().position().distanceSquared(world.getX() + 0.5, world.getY() + 0.5, world.getZ() + 0.5);
            if (distance < best) {
                best = distance;
                nearest = ship;
            }
        }
        if (nearest == null) {
            context.getSource().sendFailure(Component.literal("No ship near " + world.toShortString()));
            return 0;
        }
        final UUID id = nearest.getUniqueId();
        final BoundingBox3ic bounds = nearest.getPlot().getBoundingBox();
        final BlockPos plot = new BlockPos((bounds.minX() + bounds.maxX()) / 2, (bounds.minY() + bounds.maxY()) / 2,
                (bounds.minZ() + bounds.maxZ()) / 2);
        final FakePlayer player = FakePlayerFactory.getMinecraft(level);
        player.setPos(Vec3.atCenterOf(world));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(box));
        player.setShiftKeyDown(true);
        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, plot,
                new BlockHitResult(Vec3.atCenterOf(plot), Direction.UP, plot, false)));
        player.setShiftKeyDown(false);
        final ItemStack held = player.getMainHandItem();
        if (held.is(box)) {
            context.getSource().sendFailure(Component.literal("Ship " + id + " was not packed"));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("Ship " + id + " packed into " + held), true);
        return 1;
    }

    /**
     * {@code debug gunfire <from> <at> <blue|orange>}: a fake player with its eyes at {@code from}, looking at {@code at},
     * fires Immersive Portal Gun's gun (blue: its attack, orange: its use), as a player's click does on the server.
     */
    private static int gunFire(final CommandContext<CommandSourceStack> context) {
        final ServerLevel level = context.getSource().getLevel();
        final Item gun = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("portalgun", "portal_gun"));
        if (gun == Items.AIR) {
            context.getSource().sendFailure(Component.literal("Immersive Portal Gun is not loaded"));
            return 0;
        }
        final String side = StringArgumentType.getString(context, "side");
        final Vec3 from = Vec3Argument.getVec3(context, "from");
        final Vec3 look = Vec3Argument.getVec3(context, "at").subtract(from).normalize();
        final FakePlayer player = FakePlayerFactory.getMinecraft(level);
        player.setPos(from.x, from.y - player.getEyeHeight(), from.z);
        player.setYRot((float) Math.toDegrees(Math.atan2(-look.x, look.z)));
        // a living entity looks along its head's yaw (getViewYRot), not its body's
        player.setYHeadRot(player.getYRot());
        player.yHeadRotO = player.getYRot();
        player.setXRot((float) Math.toDegrees(-Math.asin(look.y)));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(gun));
        String result;
        try {
            if (side.equals("orange")) {
                gun.use(level, player, InteractionHand.MAIN_HAND);
                result = "fired";
            } else if (side.equals("blue")) {
                gun.getClass().getMethod("onAttack", net.minecraft.world.entity.player.Player.class,
                        net.minecraft.world.level.Level.class, InteractionHand.class).invoke(gun, player, level, InteractionHand.MAIN_HAND);
                result = "fired";
            } else {
                result = "unknown side " + side;
            }
        } catch (final ReflectiveOperationException e) {
            result = "failed: " + e;
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        final String text = "Gun " + side + " from " + from + " looking " + look + ": " + result;
        context.getSource().sendSuccess(() -> Component.literal(text), true);
        return 1;
    }

    /**
     * {@code debug portals <pos> <radius>}: every portal entity of the command's level within {@code radius} of
     * {@code pos} (a ship-side portal is where its ship put it), with where it leads and which ship carries each end.
     */
    private static int listPortals(final CommandContext<CommandSourceStack> context) {
        final ServerLevel level = context.getSource().getLevel();
        final Vec3 pos = Vec3Argument.getVec3(context, "pos");
        final int radius = IntegerArgumentType.getInteger(context, "radius");
        final List<Portal> portals = level.getEntitiesOfClass(Portal.class, new AABB(pos, pos).inflate(radius));
        portals.sort(java.util.Comparator.comparing(p -> p.getUUID().toString()));
        for (final Portal portal : portals) {
            final String text = String.format(java.util.Locale.ROOT,
                    "Portal %s %s origin %.4f %.4f %.4f normal %s -> %s %.4f %.4f %.4f teleportable %s visible %s carriers %s / %s links %s",
                    portal.getType().builtInRegistryHolder().key().location(), portal.getUUID(),
                    portal.getOriginPos().x, portal.getOriginPos().y, portal.getOriginPos().z, shortVec(portal.getNormal()),
                    portal.getDestDim().location(), portal.getDestPos().x, portal.getDestPos().y, portal.getDestPos().z,
                    portal.isTeleportable(), portal.isVisible(),
                    IPShipPortals.ownSideCarrier(portal), IPShipPortals.farSideCarrier(portal), links(portal));
            context.getSource().sendSuccess(() -> Component.literal(text), false);
        }
        final int count = portals.size();
        context.getSource().sendSuccess(() -> Component.literal(count + " portals near " + pos), false);
        return count;
    }

    /** The portal's cluster links (first 8 characters of each id) and its animation holder's, for the portal list. */
    private static String links(final Portal portal) {
        final PortalExtension ext = PortalExtension.get(portal);
        final Portal holder = portal.getAnimationHolder();
        return "flipped " + shortId(ext.flippedPortalId) + " reverse " + shortId(ext.reversePortalId) + " parallel "
                + shortId(ext.parallelPortalId) + " holder " + (holder == null ? "none" : shortId(holder.getUUID()));
    }

    private static String shortId(final UUID id) {
        return id == null ? "-" : id.toString().substring(0, 8);
    }

    private static String shortVec(final Vec3 v) {
        return String.format(java.util.Locale.ROOT, "(%.3f %.3f %.3f)", v.x, v.y, v.z);
    }

    /**
     * {@code debug place <pos> <face> <item>}: a fake player standing four blocks out from {@code face} (clear of a block placed in line) of the block at
     * {@code pos} right-clicks that face with one {@code item}, as a player's use of it there (the block's own use
     * first, then the item's), so Create's placement helpers and block placement run as in game.
     */
    private static int place(final CommandContext<CommandSourceStack> context) {
        final ServerLevel level = context.getSource().getLevel();
        final BlockPos pos = BlockPosArgument.getBlockPos(context, "pos");
        final Direction face = Direction.byName(StringArgumentType.getString(context, "face"));
        final Item item = BuiltInRegistries.ITEM.get(ResourceLocationArgument.getId(context, "item"));
        if (face == null || item == Items.AIR) {
            context.getSource().sendFailure(Component.literal("Unknown face or item"));
            return 0;
        }
        final FakePlayer player = FakePlayerFactory.getMinecraft(level);
        player.setPos(Vec3.atCenterOf(pos.relative(face, 4)));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        final Vec3 hit = Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(face.getNormal()).scale(0.5));
        final net.minecraft.world.InteractionResult result = player.gameMode.useItemOn(player, level, player.getMainHandItem(),
                InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, pos, false));
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        context.getSource().sendSuccess(() -> Component.literal("Used " + item + " on " + pos.toShortString() + " " + face + ": " + result), true);
        return 1;
    }

    /** {@code debug unpocket <pos>}: the fake player of {@code pocket} unpacks its case onto the top of the block at {@code pos}. */
    private static int unpocket(final CommandContext<CommandSourceStack> context) {
        final ServerLevel level = context.getSource().getLevel();
        final BlockPos pos = BlockPosArgument.getBlockPos(context, "pos");
        final FakePlayer player = FakePlayerFactory.getMinecraft(level);
        final ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) {
            context.getSource().sendFailure(Component.literal("Nothing packed: run debug pocket first"));
            return 0;
        }
        player.setPos(Vec3.atCenterOf(pos).add(0, 1, 0));
        player.setShiftKeyDown(true);
        final InteractionResult result = held.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false)));
        player.setShiftKeyDown(false);
        context.getSource().sendSuccess(() -> Component.literal("Unpacked at " + pos.toShortString() + ": " + result), true);
        return result.consumesAction() ? 1 : 0;
    }

    /**
     * Random-ticks every portal block in a box, and in the plots of the ships over it: vanilla random-ticks only chunks
     * near a player, so a headless server never does.
     */
    private static int randomTick(final CommandContext<CommandSourceStack> context) {
        final ServerLevel level = context.getSource().getLevel();
        final net.minecraft.world.level.levelgen.structure.BoundingBox box = net.minecraft.world.level.levelgen.structure.BoundingBox.fromCorners(
                BlockPosArgument.getBlockPos(context, "from"), BlockPosArgument.getBlockPos(context, "to"));
        final java.util.Set<BlockPos> ticked = new java.util.LinkedHashSet<>();
        for (final BlockPos world : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
            final java.util.List<BlockPos> at = new java.util.ArrayList<>();
            at.add(world.immutable());
            for (final SubLevel ship : Sable.HELPER.getAllIntersecting(level, new BoundingBox3d(world))) {
                final Vector3d local = ship.logicalPose().transformPositionInverse(
                        new Vector3d(world.getX() + 0.5, world.getY() + 0.5, world.getZ() + 0.5));
                at.add(BlockPos.containing(local.x, local.y, local.z));
            }
            for (final BlockPos pos : at) {
                final net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
                if (state.getBlock() == qouteall.imm_ptl.core.portal.PortalPlaceholderBlock.instance && ticked.add(pos)) {
                    state.randomTick(level, pos, level.getRandom());
                }
            }
        }
        context.getSource().sendSuccess(() -> Component.literal("Random-ticked " + ticked.size() + " portal blocks"), false);
        return ticked.size();
    }

    private static int light(final CommandContext<CommandSourceStack> context) {
        final ServerLevel level = context.getSource().getLevel();
        final BlockPos world = BlockPosArgument.getBlockPos(context, "pos");
        for (final SubLevel ship : Sable.HELPER.getAllIntersecting(level, new BoundingBox3d(world))) {
            final Vector3d local = ship.logicalPose().transformPositionInverse(
                    new Vector3d(world.getX() + 0.5, world.getY() + 0.5, world.getZ() + 0.5));
            final BlockPos plot = BlockPos.containing(local.x, local.y, local.z);
            if (Sable.HELPER.getContaining(level, plot) != ship) {
                continue;
            }
            if (!level.getBlockState(plot).isAir()) {
                context.getSource().sendFailure(Component.literal("Not air on the ship at " + plot.toShortString()));
                return 0;
            }
            level.setBlockAndUpdate(plot, BaseFireBlock.getState(level, plot));
            context.getSource().sendSuccess(() -> Component.literal(
                    "Fire placed on ship " + ship.getUniqueId() + " at plot " + plot.toShortString()), true);
            return 1;
        }
        context.getSource().sendFailure(Component.literal("No ship at " + world.toShortString()));
        return 0;
    }
}
