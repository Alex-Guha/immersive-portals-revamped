/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.portal_pieces;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import qouteall.imm_ptl.core.compat.IPRevampedIds;

/**
 * Test hooks for {@link IPPortalAcross} (operators only): {@code /immersive_portals_revamped pieces debug across <pos>
 * <side>} asks for a face (and watches it from then on), {@code pieces debug watched} lists the watched faces and their
 * answers. Notices are logged ({@code [IPPieces]}).
 */
public final class IPPortalAcrossCommand {
    private IPPortalAcrossCommand() {
    }

    public static void register(final CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(IPRevampedIds.MOD_ID)
            .requires(source -> source.hasPermission(2))
            .then(Commands.literal("pieces").then(Commands.literal("debug")
                .then(Commands.literal("across").then(Commands.argument("pos", BlockPosArgument.blockPos())
                    .then(Commands.argument("side", StringArgumentType.word()).executes(context -> {
                        final BlockPos pos = BlockPosArgument.getLoadedBlockPos(context, "pos");
                        final Direction side = Direction.byName(StringArgumentType.getString(context, "side"));
                        if (side == null) {
                            context.getSource().sendFailure(Component.literal("[IPPieces] side is down, up, north, south, west or east"));
                            return 0;
                        }
                        final IPPortalAcross.Across across = IPPortalAcross.across(context.getSource().getLevel(), pos, side);
                        context.getSource().sendSuccess(() -> Component.literal("[IPPieces] across " + pos.toShortString() + " " + side + ": "
                            + (across == null ? "nothing" : across.level().dimension().location() + " " + across.pos().toShortString()
                            + " " + across.side() + (across.shipInvolved() ? " (ship)" : ""))), false);
                        return across == null ? 0 : 1;
                    }))))
                .then(Commands.literal("watched").executes(context -> {
                    for (final String line : IPPortalAcross.watched()) {
                        context.getSource().sendSuccess(() -> Component.literal("[IPPieces] watched " + line), false);
                    }
                    return 1;
                })))));
    }
}
