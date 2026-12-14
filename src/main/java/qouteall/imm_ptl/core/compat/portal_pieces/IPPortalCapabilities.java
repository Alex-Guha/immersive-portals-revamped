/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.portal_pieces;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.util.TriState;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.compat.IPRevampedIds;
import qouteall.imm_ptl.core.mixin.common.portal_pieces.IEBlockCapability_Proxyable;
import qouteall.imm_ptl.core.portal.PortalPlaceholderBlock;

import java.util.HashSet;
import java.util.Set;

/**
 * Tier 0 of the bridge API, the connection (`docs/lessons/api/parts-and-links.md`): each face of a portal block that its
 * plane faces has every sided block capability of the block across the portal, on that block's face towards the
 * portal ({@link IPPortalAcross}). Items, fluids and energy, and any mod's own (chemicals, grid nodes), with no code for
 * any of them: a pipe, cable or hopper facing a portal block reaches the block past the far side. A plain pass-through,
 * nothing held in the portal. Server side only (clients get nothing here; the look is {@code IPPortalBridges}).
 * <p>
 * Nothing passes where another kind owns the space ({@link IPPortalPieceKind}: Create's parts keep their own ways),
 * through two portals, while a lookup through a portal is already under way on this thread (a far block that asks its own neighbours), or for
 * hoppers and droppers when {@link IPGlobal#hoppersThroughPortals} is off. Blocks in {@link #NO_BRIDGE} never pass, nor
 * do capabilities their mod marks non-proxyable ({@code RegisterCapabilitiesEvent.setNonProxyable}).
 */
public final class IPPortalCapabilities {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Blocks that never connect through a portal block (a part that misbehaves with the far side's capability). */
    static final TagKey<Block> NO_BRIDGE = TagKey.create(Registries.BLOCK, IPRevampedIds.id("no_bridge"));

    /** Whether this thread is inside a lookup through a portal. */
    private static final ThreadLocal<boolean[]> LOOKING = ThreadLocal.withInitial(() -> new boolean[1]);
    /**
     * Capabilities left out (`immersive_portals_revamped.portalCapabilitiesLeftOut`, comma-separated ids), read once.
     */
    private static final Set<ResourceLocation> LEFT_OUT = leftOut();

    private IPPortalCapabilities() {
    }

    public static void init(final IEventBus modEventBus) {
        // after every mod registered its own: a capability made at registration time is in getAll by then
        modEventBus.addListener(EventPriority.LOWEST, RegisterCapabilitiesEvent.class, IPPortalCapabilities::register);
    }

    @SuppressWarnings("unchecked")
    private static void register(final RegisterCapabilitiesEvent event) {
        int count = 0;
        for (final BlockCapability<?, ?> capability : BlockCapability.getAll()) {
            if (!passesThroughPortals(capability)) {
                continue;
            }
            final BlockCapability<Object, Direction> sided = (BlockCapability<Object, Direction>) capability;
            event.registerBlock(sided, (level, pos, state, blockEntity, side) -> fromPortalBlock(sided, level, pos, state, side),
                PortalPlaceholderBlock.instance);
            count++;
        }
        LOGGER.info("[IPPieces] {} sided capabilities pass through portal blocks", count);
    }

    /** The capability {@code capability} of the block across the portal from the portal block at {@code pos}, on {@code side}. */
    private static @Nullable Object fromPortalBlock(final BlockCapability<Object, Direction> capability, final Level level,
                                                    final BlockPos pos, final BlockState state,
                                                    final @Nullable Direction side) {
        if (side == null || !(level instanceof final ServerLevel serverLevel)) {
            return null;
        }
        final Direction toward = side.getOpposite(); // from the part to the portal block
        if (!IPPortalFaces.facesPortalBlock(state, toward)) {
            return null;
        }
        final Object found = throughOpening(capability, serverLevel, pos.relative(side), toward);
        return isPass(found) ? null : found;
    }

    /** {@link #throughOpening}'s answer when the lookup is not ours to answer. */
    static final Object PASS = new Object();

    /**
     * Whether {@code answer} (from {@link #throughOpening} or a flush opening's {@code lookUp}) is {@link #PASS}: the
     * lookup is not ours to answer, and is left to NeoForge.
     */
    public static boolean isPass(final @Nullable Object answer) {
        return answer == PASS;
    }

    /**
     * The capability {@code capability} of the block across the portal from the part at {@code part}, which faces the
     * portal on {@code toward}, or null when nothing is there; {@link #PASS} when the part may not connect through it
     * (another kind owns the space, {@link #NO_BRIDGE}, hoppers switched off) or a lookup through a portal is already
     * under way on this thread, or the lookup comes from another thread than the server's.
     */
    static @Nullable Object throughOpening(final BlockCapability<?, ?> capability, final ServerLevel level, final BlockPos part,
                                           final Direction toward) {
        final boolean[] looking = LOOKING.get();
        if (looking[0] || !level.getServer().isSameThread()) {
            // a far block asking through a portal in turn (never through two), or a lookup from another thread (the
            // watch behind the lookup through portals is the server thread's)
            return PASS;
        }
        looking[0] = true;
        try {
            if (!passes(level, part, toward)) {
                return PASS;
            }
            final IPPortalAcross.Across across = IPPortalAcross.across(level, part, toward);
            // with a ship involved too (the watch looks such faces up again every tick, so a ship flying away lets go)
            if (across == null || !across.level().isLoaded(across.pos())
                || !passes(across.level(), across.pos(), across.side())) {
                return null;
            }
            @SuppressWarnings("unchecked")
            final BlockCapability<Object, Direction> sided = (BlockCapability<Object, Direction>) capability;
            return across.level().getCapability(sided, across.pos(), across.side());
        } finally {
            looking[0] = false;
        }
    }

    /**
     * Whether {@code capability} passes through portals: sided, not left out, not ours. A portal block lends every such
     * capability, and so does the space just behind a dimension stack's floor or ceiling ({@link IPStackPlaneCapabilities}).
     */
    static boolean passesThroughPortals(final BlockCapability<?, ?> capability) {
        return capability.contextClass() == Direction.class && !LEFT_OUT.contains(capability.name())
            && !capability.name().getNamespace().equals(IPRevampedIds.MOD_ID)
            // its mod says forwarding it to another block is unsafe (one not marked either way is forwarded)
            && ((IEBlockCapability_Proxyable) (Object) capability).ip_getProxyable() != TriState.FALSE;
    }

    /** Whether the block at {@code pos}, facing the portal on {@code toward}, may connect through it. */
    static boolean passes(final Level level, final BlockPos pos, final Direction toward) {
        return passesHere(level, pos, level.getBlockState(pos), toward);
    }

    /** The same with its state at hand. Server and client. */
    static boolean passesHere(final Level level, final BlockPos pos, final BlockState state, final Direction toward) {
        if (state.is(NO_BRIDGE) || IPPortalPieceKind.at(level, pos, state, toward) != IPPortalPieceKind.NONE) {
            return false;
        }
        return IPGlobal.hoppersThroughPortals(level.isClientSide()) || !isHopperLike(state.getBlock());
    }

    /** Vanilla's hoppers and droppers, which the config switch covers. */
    static boolean isHopperLike(final Block block) {
        return block instanceof HopperBlock || block instanceof DropperBlock;
    }

    private static Set<ResourceLocation> leftOut() {
        final Set<ResourceLocation> ids = new HashSet<>();
        for (final String id : IPRevampedIds.property("portalCapabilitiesLeftOut", "").split(",")) {
            final ResourceLocation parsed = ResourceLocation.tryParse(id.trim());
            if (!id.isBlank() && parsed != null) {
                ids.add(parsed);
            }
        }
        return ids;
    }
}
