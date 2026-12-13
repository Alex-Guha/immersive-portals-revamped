/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.access;

import com.mojang.logging.LogUtils;
import iprevamped.api.PortalCreationEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.IPModEvents;

/**
 * Whether a portal frame may light ({@code PortalCreationEvent}, which our access rules' {@code create} gate answers),
 * judged for a player: the one who lit it, the owner of what lit it, or with neither the nearest player within
 * {@value #CREATION_JUDGE_RANGE} blocks who is not in creative or spectator.
 */
public final class IPPortalCreationAccess {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** How far [blocks] from a frame lit by no player the nearest player is looked for, to judge the lighting by. */
    private static final double CREATION_JUDGE_RANGE = 16.0;

    private IPPortalCreationAccess() {
    }

    /**
     * Whether a frame matched by {@code generation} may light into a portal from {@code from} to {@code to}
     * ({@code PortalCreationEvent}); when not, tells the player it is judged by. Called once the frame matched and before
     * anything in the world changes.
     */
    public static boolean mayCreate(final ServerLevel from, final BlockPos pos, final ServerLevel to, @Nullable final Entity igniter,
                                    @Nullable final ResourceLocation generation) {
        ServerPlayer judged = igniter instanceof final ServerPlayer player ? player
            : igniter instanceof final TraceableEntity traced && traced.getOwner() instanceof final ServerPlayer owner ? owner
            : null;
        if (judged == null) {
            final Player nearest = from.getNearestPlayer(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, CREATION_JUDGE_RANGE,
                entity -> entity instanceof final Player p && !p.isCreative() && !p.isSpectator());
            judged = nearest instanceof final ServerPlayer player ? player : null;
        }
        final PortalCreationEvent event = IPModEvents.post(new PortalCreationEvent(from, pos, igniter, judged, generation, to.dimension()));
        if (event == null || !event.isCanceled()) {
            return true;
        }
        final Component message = event.message() != null ? event.message() : IPPortalAccessMessages.closedMessage(to.dimension());
        LOGGER.info("[IPAccess] a {} frame at {} in {} stays unlit{}: {}", generation == null ? "portal" : generation, pos.toShortString(),
            from.dimension().location(), judged == null ? "" : " (judged for " + judged.getName().getString() + ")", message.getString());
        if (judged != null) {
            judged.displayClientMessage(message, true);
        }
        return false;
    }
}
