/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;

import java.util.List;

/** Test hook: {@code /immersive_portals_revamped globalportals debug list}, the level's global portals and their poses. */
public final class IPGlobalPortalsCommand {
    private IPGlobalPortalsCommand() {
    }

    public static void register(final CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(IPRevampedIds.MOD_ID)
            .requires(source -> source.hasPermission(2))
            .then(Commands.literal("globalportals").then(Commands.literal("debug").then(Commands.literal("list").executes(context -> {
                final List<Portal> portals = GlobalPortalStorage.getGlobalPortals(context.getSource().getLevel());
                context.getSource().sendSuccess(() -> Component.literal("[IPGlobalPortals] " + portals.size() + " global portal(s) in "
                        + context.getSource().getLevel().dimension().location()), false);
                for (final Portal portal : portals) {
                    context.getSource().sendSuccess(() -> Component.literal(String.format(
                            "[IPGlobalPortals] %s to %s: origin %s, axis W %s, %.0f x %.0f, animated %s",
                            portal.getUUID(), portal.getDestDim().location(), portal.getOriginPos(), portal.getAxisW(),
                            portal.getWidth(), portal.getHeight(), portal.animation.hasAnimationDriver())), false);
                }
                return portals.size();
            })))));
    }
}
