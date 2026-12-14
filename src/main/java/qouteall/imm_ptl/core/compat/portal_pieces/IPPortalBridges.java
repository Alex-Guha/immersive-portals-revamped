/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.portal_pieces;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.IPRevampedIds;
import qouteall.imm_ptl.core.portal.PortalPlaceholderBlock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tier 0 of the bridge API, the look (`docs/lessons/api/parts-and-links.md`): where a part reaches a portal block with an
 * arm of its own model (a pipe's arm, a hopper's spout) and the far side takes it up, the arm goes on through the portal
 * block, repeated from the part's face to the plane and, mapped through the portal, from the far plane to the far
 * block. Drawn wherever {@link IPPortalCapabilities} connects, and only there: in the world and on ships (a ship's
 * pieces are cells of its plot, meshed with its sections), for a block with a block entity or in {@link #BRIDGES}, not in
 * {@link IPPortalCapabilities#NO_BRIDGE}, where no registered kind owns the space.
 */
public final class IPPortalBridges {
    /** Blocks without a block entity that may still bridge (redstone dust, say). */
    public static final TagKey<Block> BRIDGES = TagKey.create(Registries.BLOCK, IPRevampedIds.id("bridges"));
    private static final List<BlockCapability<?, Direction>> LOOKED_AT = List.of(
        Capabilities.ItemHandler.BLOCK, Capabilities.FluidHandler.BLOCK, Capabilities.EnergyStorage.BLOCK);

    /** Why a bridge is drawn, which decides its halves. */
    enum Rule {
        /** Both ends have arms: each draws its own half. */
        BOTH,
        /** An arm here, a capability the client sees on the far block: the arm draws both halves. */
        CAPABILITY,
        /** An arm here, a block entity there with no capability the client can see: the arm is trusted. */
        TRUSTED,
        /** A hopper or dropper into a far block with a capability: a second, phantom one stands in the portal. */
        HOPPER
    }

    /** A quad to draw, with its block tint. */
    private record Coloured(IPPortalArms.Drawn drawn, float r, float g, float b) {
    }

    /** One bridge piece in a portal block. Equal when it draws the same: sections re-mesh only when that changes. */
    private static final class Piece {
        final BlockPos cell;
        final List<Coloured> quads;
        final long signature;

        Piece(final BlockPos cell, final List<Coloured> quads) {
            this.cell = cell;
            this.quads = quads;
            long hash = cell.asLong();
            for (final Coloured quad : quads) {
                hash = hash * 31 + Arrays.hashCode(quad.drawn().quad().getVertices());
                hash = hash * 31 + quad.drawn().quad().getSprite().contents().name().hashCode();
                hash = hash * 31 + quad.drawn().type().hashCode();
                hash = hash * 31 + Float.floatToIntBits(quad.r()) + 7L * Float.floatToIntBits(quad.g()) + 13L * Float.floatToIntBits(quad.b());
            }
            this.signature = hash;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof final Piece piece && piece.signature == signature && piece.cell.equals(cell);
        }

        @Override
        public int hashCode() {
            return Long.hashCode(signature);
        }
    }

    private static final IPPortalSectionPieces<Piece> PIECES = IPPortalSectionPieces.create(IPPortalBridges::draw);

    public static final IPPortalPieceWalk.Scanner SCANNER = new IPPortalPieceWalk.Scanner() {
        @Override
        public IPPortalPieceWalk.Scan newScan() {
            return new BridgeScan();
        }

        @Override
        public boolean matters(final BlockState state) {
            return state.is(BRIDGES);
        }
    };

    private IPPortalBridges() {
    }

    private static final class BridgeScan implements IPPortalPieceWalk.Scan {
        private final Map<ResourceKey<Level>, Map<Long, List<Piece>>> found = new HashMap<>();

        @Override
        public boolean wants(final IPPortalPieceWalk.Side side) {
            // on ships too: cells are in the ship's plot, meshed with its sections (Sable compiles them as a world's)
            return side.farWorld() != null;
        }

        @Override
        public void cell(final IPPortalPieceWalk.Side side, final BlockPos cell, final Vec3 worldCentre) {
            final ClientLevel world = side.world();
            final Direction toward = side.front().getOpposite(); // from the part to the portal block
            final BlockPos near = cell.relative(side.front());
            final BlockState state = world.getBlockState(near);
            if (!mayBridge(world, near, state, toward)) {
                return;
            }
            // a hopper or dropper got past mayBridge only with hoppersThroughPortals on
            final boolean hopper = IPPortalCapabilities.isHopperLike(state.getBlock());
            final List<IPPortalArms.Drawn> model = IPPortalArms.quadsOf(world, near, state);
            final List<IPPortalArms.Arm> arms = IPPortalArms.armsOf(model, toward);
            if (arms.isEmpty()) {
                return;
            }
            final IPPortalPieceWalk.FarCell far = side.far(worldCentre);
            if (far == null) {
                return;
            }
            final ClientLevel farWorld = far.world();
            final BlockPos farEnd = far.end();
            final Direction farToward = far.out().getOpposite();
            final BlockState farState = farWorld.getBlockState(farEnd);
            final Rule rule;
            if (mayBridge(farWorld, farEnd, farState, farToward)
                && !IPPortalArms.armsOf(IPPortalArms.quadsOf(farWorld, farEnd, farState), farToward).isEmpty()) {
                rule = Rule.BOTH;
            } else if (!IPPortalCapabilities.passesHere(farWorld, farEnd, farState, farToward)) {
                return;
            } else if (hasCapability(farWorld, farEnd, farToward)) {
                rule = hopper ? Rule.HOPPER : Rule.CAPABILITY;
            } else if (!hopper && farState.hasBlockEntity()) {
                rule = Rule.TRUSTED;
            } else {
                return;
            }
            final List<IPPortalArms.Drawn> nearHalf = new ArrayList<>();
            final List<IPPortalArms.Drawn> farHalf = new ArrayList<>();
            if (hopper) {
                // a hopper's spout is drawn as a second hopper in the portal (players know it from hopper chains; its
                // spout run on through looked wrong): the whole of it, or, where the far block draws its own arm (a pipe
                // facing in), its near half meeting that arm
                nearHalf.addAll(IPPortalArms.wholeBlock(model, toward, 0, 0.5f));
                if (rule == Rule.HOPPER) {
                    farHalf.addAll(IPPortalArms.wholeBlock(model, toward, 0.5f, 1));
                }
            } else {
                for (final IPPortalArms.Arm arm : arms) {
                    nearHalf.addAll(IPPortalArms.repeated(arm, toward, 0, 0.5f));
                    if (rule != Rule.BOTH) {
                        farHalf.addAll(IPPortalArms.repeated(arm, toward, 0.5f, 1));
                    }
                }
            }
            final BlockColors colours = Minecraft.getInstance().getBlockColors();
            add(world.dimension(), cell, colour(nearHalf, colours, state, world, near));
            if (!farHalf.isEmpty()) {
                add(farWorld.dimension(), far.cell(), colour(IPPortalArms.turned(farHalf, far.turn()), colours, state, world, near));
            }
        }

        private void add(final ResourceKey<Level> dimension, final BlockPos cell, final List<Coloured> quads) {
            if (!quads.isEmpty()) {
                IPPortalSectionPieces.add(found, dimension, cell.immutable(), new Piece(cell.immutable(), List.copyOf(quads)));
            }
        }

        @Override
        public void finish(final Collection<ClientLevel> worlds, final boolean important) {
            PIECES.publish(found, important);
        }
    }

    /** A block that may bridge at all: one with a block entity or in {@link #BRIDGES}, outside every exclusion. */
    private static boolean mayBridge(final Level level, final BlockPos pos, final BlockState state, final Direction toward) {
        return (state.hasBlockEntity() || state.is(BRIDGES)) && state.getBlock() != PortalPlaceholderBlock.instance
            && IPPortalCapabilities.passesHere(level, pos, state, toward);
    }

    /** Whether the client sees an item, fluid or energy capability on the far block's face. */
    private static boolean hasCapability(final Level level, final BlockPos pos, final Direction side) {
        for (final BlockCapability<?, Direction> capability : LOOKED_AT) {
            try {
                if (level.getCapability(capability, pos, side) != null) {
                    return true;
                }
            } catch (final RuntimeException e) {
                // a mod's provider that does not expect a client level
            }
        }
        return false;
    }

    /** The quads with their block tint (from the near block, where it stands). */
    private static List<Coloured> colour(final List<IPPortalArms.Drawn> quads, final BlockColors colours, final BlockState state,
                                         final ClientLevel world, final BlockPos pos) {
        final List<Coloured> out = new ArrayList<>(quads.size());
        for (final IPPortalArms.Drawn drawn : quads) {
            if (drawn.quad().isTinted()) {
                final int tint = colours.getColor(state, world, pos, drawn.quad().getTintIndex());
                out.add(new Coloured(drawn, (tint >> 16 & 0xFF) / 255f, (tint >> 8 & 0xFF) / 255f, (tint & 0xFF) / 255f));
            } else {
                out.add(new Coloured(drawn, 1, 1, 1));
            }
        }
        return out;
    }

    private static void draw(final AddSectionGeometryEvent.SectionRenderingContext context, final BlockPos origin, final Piece piece) {
        final BlockAndTintGetter region = context.getRegion();
        final int light = LevelRenderer.getLightColor(region, piece.cell);
        final PoseStack poses = context.getPoseStack();
        poses.pushPose();
        poses.translate(piece.cell.getX() - origin.getX(), piece.cell.getY() - origin.getY(), piece.cell.getZ() - origin.getZ());
        for (final Coloured quad : piece.quads) {
            final VertexConsumer consumer = context.getOrCreateChunkBuffer(quad.drawn().type());
            final float shade = region.getShade(quad.drawn().quad().getDirection(), quad.drawn().quad().isShade());
            consumer.putBulkData(poses.last(), quad.drawn().quad(), shade * quad.r(), shade * quad.g(), shade * quad.b(), 1, light,
                OverlayTexture.NO_OVERLAY);
        }
        poses.popPose();
    }
}
