/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity;
import iprevamped.api.IPPortalLinkAPI;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import com.simibubi.create.infrastructure.config.AllConfigs;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.IPPortalLinks;
import qouteall.imm_ptl.core.compat.IPRevampedIds;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Create's chain conveyors through portals (`MixinChainConveyorBlockEntity_Portals` keeps the links): a link broken
 * cleanly from both ends when its portal is removed or stops leading to the far wheel, and the test hook that makes one.
 */
public final class IPCreateChainPortals {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    /** Server wheels holding a link through a portal, so a portal's removal finds them. */
    private static final Set<ChainConveyorBlockEntity> LINKED = Collections.newSetFromMap(new WeakHashMap<>());

    private IPCreateChainPortals() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(EntityLeaveLevelEvent.class, event -> {
            // removed for good, not unloaded: entities load after block entities, so a portal not loaded yet says nothing
            if (event.getLevel().isClientSide() || !(event.getEntity() instanceof final Portal portal)
                    || portal.getRemovalReason() == null || !portal.getRemovalReason().shouldDestroy()) {
                return;
            }
            portalGone(portal.getUUID());
        });
    }

    /** A server wheel with links through portals, watched for their portals' removal. */
    public static void watch(final ChainConveyorBlockEntity wheel) {
        LINKED.add(wheel);
    }

    /** Breaks every link through the portal {@code portal} (removed). */
    public static void portalGone(final UUID portal) {
        for (final ChainConveyorBlockEntity wheel : List.copyOf(LINKED)) {
            if (wheel.isRemoved() || wheel.getLevel() == null) {
                LINKED.remove(wheel);
                continue;
            }
            for (final Map.Entry<BlockPos, IPPortalLinkAPI.PortalTarget> link : List.copyOf(links(wheel).entrySet())) {
                if (link.getValue().portal().equals(portal)) {
                    breakLink(wheel, link.getKey());
                }
            }
        }
    }

    /** The server wheels with links through portals (a copy). */
    static List<ChainConveyorBlockEntity> linkedWheels() {
        return List.copyOf(LINKED);
    }

    static Map<BlockPos, IPPortalLinkAPI.PortalTarget> links(final ChainConveyorBlockEntity wheel) {
        return ((IPChainPortalLinks) wheel).ip_portalLinks();
    }

    /**
     * Where {@code near} is as {@code far} sees it (its own offset to it, from far's position), when far reaches near
     * through a portal; null when far's link to near is not a portal link.
     */
    @Nullable
    public static BlockPos seenFrom(final ChainConveyorBlockEntity far, final ChainConveyorBlockEntity near) {
        final Level nearLevel = near.getLevel();
        if (nearLevel == null) {
            return null;
        }
        for (final Map.Entry<BlockPos, IPPortalLinkAPI.PortalTarget> link : links(far).entrySet()) {
            if (link.getValue().dimension() == nearLevel.dimension() && link.getValue().pos().equals(near.getBlockPos())) {
                return far.getBlockPos().offset(link.getKey());
            }
        }
        return null;
    }

    /**
     * Breaks the chain at {@code offset} of {@code wheel}, a link through a portal: its chains dropped at the wheel
     * (not along the strand, past the portal plane), and taken off the far wheel too when that is loaded.
     */
    public static void breakLink(final ChainConveyorBlockEntity wheel, final BlockPos offset) {
        final IPPortalLinkAPI.PortalTarget target = links(wheel).get(offset);
        final Level level = wheel.getLevel();
        if (target == null || level == null) {
            return;
        }
        final Level farLevel = IPPortalLinks.levelOf(level, target.dimension());
        final BlockEntity far = farLevel != null && farLevel.isLoaded(target.pos()) ? farLevel.getBlockEntity(target.pos()) : null;
        wheel.chainDestroyed(offset, false, true);
        for (int cost = ChainConveyorBlockEntity.getChainCost(offset); cost > 0; cost -= 64) {
            Block.popResource(level, wheel.getBlockPos(), new ItemStack(Blocks.CHAIN.asItem(), Math.min(cost, 64)));
        }
        wheel.removeConnectionTo(wheel.getBlockPos().offset(offset));
        if (far instanceof final ChainConveyorBlockEntity farWheel) {
            final BlockPos back = seenFrom(farWheel, wheel);
            if (back != null) {
                farWheel.removeConnectionTo(back);
            }
        }
        log("broke the chain from %s %s at %s through %s", level.dimension().location(),
                wheel.getBlockPos(), offset, target.portal());
    }

    private static final String CREATE = "create.chain_conveyor.";
    private static final String OURS = "immersive_portals_revamped.chains.";
    /** The two strands either side of a chain's centre line (Create: 1.25 sin 35 degrees), above the wheel's base. */
    private static final double STRAND_SIDE = 0.72;
    private static final double STRAND_HEIGHT = 0.375;

    /**
     * Whether {@code a} can be joined to {@code b} through {@code portal} (server and client): Create's own checks in
     * a's frame, on b seen through the portal, plus ours (a portal that maps blocks, both strands through its opening, a
     * portal back at b). A translation key saying why not, or null.
     */
    @Nullable
    public static String check(final Level levelA, final BlockPos a, final Portal portal, final Level levelB, final BlockPos b) {
        if (!(levelA.getBlockEntity(a) instanceof final ChainConveyorBlockEntity wheelA)
                || !(levelB.getBlockEntity(b) instanceof final ChainConveyorBlockEntity wheelB)) {
            return CREATE + "blocks_invalid";
        }
        if (portal.getDestDim() != levelB.dimension() || !IPPortalLinks.mapsBlocks(portal)) {
            return OURS + "turned_portal";
        }
        final BlockPos seen = IPPortalLinks.unfold(portal, b);
        if (!seen.closerThan(a, AllConfigs.server().kinetics.maxChainConveyorLength.get())) {
            return CREATE + "too_far";
        }
        if (seen.closerThan(a, 2.5)) {
            return CREATE + "too_close";
        }
        final Vec3 diff = Vec3.atLowerCornerOf(seen.subtract(a));
        final double horizontal = diff.multiply(1, 0, 1).length() - 1.5;
        if (horizontal <= 0) {
            return CREATE + "cannot_connect_vertically";
        }
        if (Math.abs(diff.y) / horizontal > 1) {
            return CREATE + "too_steep";
        }
        final int most = AllConfigs.server().kinetics.maxChainConveyorConnections.get();
        if (wheelA.connections.size() >= most || wheelB.connections.size() >= most) {
            return CREATE + "cannot_add_more_connections";
        }
        for (final IPPortalLinkAPI.PortalTarget link : links(wheelA).values()) {
            if (link.dimension() == levelB.dimension() && link.pos().equals(b)) {
                return CREATE + "already_connected";
            }
        }
        if (!throughOpening(portal, a, seen)) {
            return OURS + "outside_opening";
        }
        if (portalBack(levelB, b, levelA.dimension(), a, seen.subtract(a)) == null) {
            return OURS + "no_way_back";
        }
        return null;
    }

    /**
     * How far along {@code from} to {@code to} the plane of {@code portal} is, as a fraction in (0, 1); NaN when the
     * line does not cross it.
     */
    public static double crossing(final Portal portal, final Vec3 from, final Vec3 to) {
        final Vec3 normal = portal.getNormal();
        final double along = to.subtract(from).dot(normal);
        if (Math.abs(along) < 1.0e-9) {
            return Double.NaN;
        }
        final double t = portal.getOriginPos().subtract(from).dot(normal) / along;
        return t > 0 && t < 1 ? t : Double.NaN;
    }

    /** Whether both strands of a chain from {@code a} to {@code seen} (b seen through the portal) pass through its opening. */
    public static boolean throughOpening(final Portal portal, final BlockPos a, final BlockPos seen) {
        final Vec3 from = Vec3.atBottomCenterOf(a).add(0, STRAND_HEIGHT, 0);
        final Vec3 to = Vec3.atBottomCenterOf(seen).add(0, STRAND_HEIGHT, 0);
        final Vec3 side = to.subtract(from).cross(new Vec3(0, 1, 0)).normalize().scale(STRAND_SIDE);
        return portal.rayTrace(from.add(side), to.add(side)) != null && portal.rayTrace(from.subtract(side), to.subtract(side)) != null;
    }

    /**
     * Links {@code a} to {@code b} through {@code portal} and back through a portal at {@code b} leading to {@code a}:
     * both ends kept, as Create keeps any connection, by the other wheel unfolded into their own frame. A translation
     * key when it cannot ({@link #check}).
     */
    @Nullable
    public static String connect(final ServerLevel levelA, final BlockPos a, final Portal portal, final ServerLevel levelB, final BlockPos b) {
        final String refused = check(levelA, a, portal, levelB, b);
        if (refused != null) {
            return refused;
        }
        final ChainConveyorBlockEntity wheelA = (ChainConveyorBlockEntity) levelA.getBlockEntity(a);
        final ChainConveyorBlockEntity wheelB = (ChainConveyorBlockEntity) levelB.getBlockEntity(b);
        final BlockPos offset = IPPortalLinks.unfold(portal, b).subtract(a);
        final Portal back = portalBack(levelB, b, levelA.dimension(), a, offset);
        links(wheelA).put(offset, new IPPortalLinkAPI.PortalTarget(portal.getUUID(), levelB.dimension(), b));
        links(wheelB).put(offset.multiply(-1), new IPPortalLinkAPI.PortalTarget(back.getUUID(), levelA.dimension(), a));
        watch(wheelA);
        watch(wheelB);
        wheelA.addConnectionTo(a.offset(offset));
        wheelB.addConnectionTo(b.offset(offset.multiply(-1)));
        log("linked %s %s and %s %s through %s and %s, offset %s", levelA.dimension().location(), a,
                levelB.dimension().location(), b, portal.getUUID(), back.getUUID(), offset);
        return null;
    }

    /** A portal near {@code b} that sees {@code a} where a's link puts it: at {@code b - offset}. */
    @Nullable
    private static Portal portalBack(final Level levelB, final BlockPos b, final net.minecraft.resources.ResourceKey<Level> dimA,
                                     final BlockPos a, final BlockPos offset) {
        final List<Portal> candidates = new ArrayList<>(levelB.getEntitiesOfClass(Portal.class, new AABB(b).inflate(64)));
        candidates.addAll(GlobalPortalStorage.getGlobalPortals(levelB));
        final BlockPos want = b.subtract(offset);
        for (final Portal candidate : candidates) {
            if (candidate.getDestDim() == dimA && IPPortalLinks.mapsBlocks(candidate) && IPPortalLinks.unfold(candidate, a).equals(want)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * The wrench taking off a chain through a portal (Create's {@code ChainConveyorConnectionPacket} looks the other
     * wheel up at its unfolded spot, where there is none): the chains back to the player, both ends let go.
     */
    public static void wrenchOff(final ServerPlayer player, final ChainConveyorBlockEntity wheel, final BlockPos offset) {
        if (!player.isCreative()) {
            for (int cost = ChainConveyorBlockEntity.getChainCost(offset); cost > 0; cost -= 64) {
                player.getInventory().placeItemBackInInventory(new ItemStack(Items.CHAIN, Math.min(cost, 64)));
            }
        }
        final IPPortalLinkAPI.PortalTarget target = links(wheel).get(offset);
        final Level farLevel = IPPortalLinks.levelOf(wheel.getLevel(), target.dimension());
        final BlockEntity far = farLevel != null && farLevel.isLoaded(target.pos()) ? farLevel.getBlockEntity(target.pos()) : null;
        wheel.chainDestroyed(offset, false, true);
        wheel.getLevel().playSound(null, player.blockPosition(), SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS);
        wheel.removeConnectionTo(wheel.getBlockPos().offset(offset));
        if (far instanceof final ChainConveyorBlockEntity farWheel) {
            final BlockPos back = seenFrom(farWheel, wheel);
            if (back != null) {
                farWheel.removeConnectionTo(back);
            }
        }
        log("%s took off the chain from %s %s at %s", player.getGameProfile().getName(), wheel.getLevel().dimension().location(),
                wheel.getBlockPos(), offset);
    }

    /** Called by clients ({@code IPCreateChainPortalsClient}). */
    public static final class RemoteCallables {
        private RemoteCallables() {
        }

        /** A player clicked wheel {@code b} through {@code portal}, a chain in hand, after selecting wheel {@code a}. */
        public static void connect(final ServerPlayer player, final net.minecraft.resources.ResourceKey<Level> dimA, final BlockPos a,
                                   final UUID portalId, final net.minecraft.resources.ResourceKey<Level> dimB, final BlockPos b,
                                   final ItemStack chain) {
            final ServerLevel levelA = player.serverLevel();
            final ServerLevel levelB = player.getServer().getLevel(dimB);
            final double reach = AllConfigs.server().kinetics.maxChainConveyorLength.get() + 16;
            if (levelA.dimension() != dimA || levelB == null || !player.mayBuild() || !chain.is(Items.CHAIN)
                    || player.distanceToSqr(Vec3.atCenterOf(a)) > reach * reach || !levelA.isLoaded(a) || !levelB.isLoaded(b)) {
                return;
            }
            final Portal portal = IPPortalLinks.find(levelA, portalId);
            if (portal == null || !portal.isInteractableBy(player)) {
                return;
            }
            final String refused = check(levelA, a, portal, levelB, b);
            final int cost = ChainConveyorBlockEntity.getChainCost(IPPortalLinks.unfold(portal, b).subtract(a));
            if (refused != null || (!player.isCreative() && !ChainConveyorBlockEntity.getChainsFromInventory(player, chain, cost, true))) {
                log("refused %s's chain from %s to %s: %s", player.getGameProfile().getName(), a, b, refused == null ? "not enough chains" : refused);
                return;
            }
            IPCreateChainPortals.connect(levelA, a, portal, levelB, b);
            if (!player.isCreative()) {
                ChainConveyorBlockEntity.getChainsFromInventory(player, chain, cost, false);
            }
        }
    }

    static void log(final String format, final Object... args) {
        LOGGER.info("[IPChains] " + String.format(format, args));
    }

    /** Test hook: {@code /immersive_portals_revamped chains debug connect <a> <portal> <b dimension> <b>}. */
    public static void registerCommand(final CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(IPRevampedIds.MOD_ID)
            .requires(source -> source.hasPermission(2))
            .then(Commands.literal("chains").then(Commands.literal("debug")
                .then(Commands.literal("connect").then(Commands.argument("a", BlockPosArgument.blockPos())
                    .then(Commands.argument("portal", UuidArgument.uuid())
                        .then(Commands.argument("dimension", DimensionArgument.dimension())
                            .then(Commands.argument("b", BlockPosArgument.blockPos()).executes(IPCreateChainPortals::connectCommand))))))
                .then(Commands.literal("list").then(Commands.argument("a", BlockPosArgument.blockPos()).executes(context -> {
                    final BlockPos a = BlockPosArgument.getLoadedBlockPos(context, "a");
                    if (!(context.getSource().getLevel().getBlockEntity(a) instanceof final ChainConveyorBlockEntity wheel)) {
                        context.getSource().sendFailure(Component.literal("[IPChains] no chain conveyor at " + a));
                        return 0;
                    }
                    context.getSource().sendSuccess(() -> Component.literal("[IPChains] " + a + ": connections "
                            + wheel.connections + ", through portals " + links(wheel)), false);
                    return wheel.connections.size();
                }))))));
    }

    private static int connectCommand(final CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        final ServerLevel levelA = context.getSource().getLevel();
        final BlockPos a = BlockPosArgument.getLoadedBlockPos(context, "a");
        final UUID id = UuidArgument.getUuid(context, "portal");
        final ServerLevel levelB = DimensionArgument.getDimension(context, "dimension");
        final BlockPos b = BlockPosArgument.getBlockPos(context, "b");
        final Portal portal = IPPortalLinks.find(levelA, id);
        if (portal == null) {
            context.getSource().sendFailure(Component.literal("[IPChains] no portal " + id + " here"));
            return 0;
        }
        final String refused = connect(levelA, a, portal, levelB, b);
        if (refused != null) {
            context.getSource().sendFailure(Component.literal("[IPChains] ").append(Component.translatable(refused)));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal("[IPChains] linked " + a + " to " + b), false);
        return 1;
    }
}
