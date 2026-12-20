/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import iprevamped.api.IPGlobalPortalsAPI;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;

import java.util.List;

/**
 * Test hooks: {@code /immersive_portals_revamped globalportals debug list}, the level's global portals and their poses;
 * {@code debug add} (run as an entity portal: made global through {@code IPGlobalPortalsAPI}, the entity removed),
 * {@code debug remove <tag>} (the level's global portals with that entity tag, through the API),
 * {@code debug move <tag> <dx> <dy> <dz>} (plain numbers; those shifted and sent with {@code IPGlobalPortalsAPI.update}).
 * Only portals with the tag (kept from the entity, saved with the global portal), so a dimension stack's own global
 * portals are never touched.
 */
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
            }))
            .then(Commands.literal("add").executes(context -> {
                if (!(context.getSource().getEntity() instanceof final Portal entity) || entity.getIsGlobal()) {
                    context.getSource().sendFailure(Component.literal("[IPGlobalPortals] run as an entity portal"));
                    return 0;
                }
                final Portal portal = McHelper.copyEntity(entity);
                entity.remove(Entity.RemovalReason.KILLED);
                IPGlobalPortalsAPI.add(portal);
                context.getSource().sendSuccess(() -> Component.literal("[IPGlobalPortals] added " + portal.getUUID()
                        + ", global " + IPGlobalPortalsAPI.isGlobal(portal)), false);
                return 1;
            }))
            .then(Commands.literal("remove").then(Commands.argument("tag", StringArgumentType.word()).executes(context -> {
                int removed = 0;
                for (final Portal portal : tagged(context.getSource(), StringArgumentType.getString(context, "tag"))) {
                    removed += IPGlobalPortalsAPI.remove(portal) ? 1 : 0;
                }
                final int count = removed;
                context.getSource().sendSuccess(() -> Component.literal("[IPGlobalPortals] removed " + count), false);
                return count;
            })))
            .then(Commands.literal("move").then(Commands.argument("tag", StringArgumentType.word())
                .then(Commands.argument("offset", Vec3Argument.vec3(false)).executes(context -> {
                final Vec3 offset = Vec3Argument.getVec3(context, "offset");
                final List<Portal> portals = tagged(context.getSource(), StringArgumentType.getString(context, "tag"));
                for (final Portal portal : portals) {
                    portal.setOriginPos(portal.getOriginPos().add(offset));
                    IPGlobalPortalsAPI.update(portal);
                }
                context.getSource().sendSuccess(() -> Component.literal("[IPGlobalPortals] moved " + portals.size() + " by " + offset), false);
                return portals.size();
            })))))));
    }

    private static List<Portal> tagged(final CommandSourceStack source, final String tag) {
        return IPGlobalPortalsAPI.portals(source.getLevel()).stream().filter(p -> p.getTags().contains(tag)).toList();
    }
}
