/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import net.createmod.catnip.data.Couple;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import qouteall.imm_ptl.core.compat.access.IPPortalAccess;
import qouteall.imm_ptl.core.compat.access.IPPortalAccessRules;
import qouteall.imm_ptl.core.compat.mixin_create.IPCarriageAccessor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * A train with a player aboard who may not go into the dimension past a portal (NeoForge's travel event, as
 * {@link IPPortalAccess}) stops in front of the portal, everyone still seated, instead of going on without them: the
 * driver can back away, and a train on a schedule waits there until everyone aboard may go. Create stops a carriage the
 * same way when it would enter a second portal at once ({@code Carriage.travel}'s portal listener). A train that has
 * started through a portal is never stopped. Server only; the client's train follows the server's.
 */
public final class IPCreateTrainAccess {
    /** How often a held train asks again, in ticks. */
    private static final int ASK_INTERVAL_TICKS = 20;

    private record Answer(ResourceKey<Level> target, long tick, boolean held) {
    }

    /** Server thread only. */
    private static final Map<UUID, Answer> LAST = new WeakHashMap<>();

    private IPCreateTrainAccess() {
    }

    /** {@code Carriage.travel}'s portal listener: whether {@code carriage} must stop at {@code portal} (its two ends, in either order). */
    public static boolean holdsAtPortal(final Carriage carriage, final Couple<TrackNodeLocation> portal) {
        final Train train = carriage.train;
        if (train == null || portal == null || portal.getSecond() == null) {
            return false;
        }
        final List<ServerPlayer> aboard = new ArrayList<>(2);
        for (final Carriage each : train.carriages) {
            final Map<ResourceKey<Level>, Carriage.DimensionalCarriageEntity> copies = ((IPCarriageAccessor) each).ip_getEntities();
            if (copies.size() > 1) {
                return false; // part of it is through a portal already
            }
            for (final Carriage.DimensionalCarriageEntity copy : copies.values()) {
                final CarriageContraptionEntity entity = copy.entity.get();
                if (entity == null) {
                    continue;
                }
                for (final Entity passenger : entity.getPassengers()) {
                    if (passenger instanceof ServerPlayer player) {
                        aboard.add(player);
                    }
                }
            }
        }
        if (aboard.isEmpty()) {
            return false;
        }
        // the far side is the end not in the carriage's dimension: Create names the ends in either order
        final Map<ResourceKey<Level>, Carriage.DimensionalCarriageEntity> own = ((IPCarriageAccessor) carriage).ip_getEntities();
        if (own.size() != 1 || portal.getFirst() == null) {
            return false;
        }
        final ResourceKey<Level> here = IPCreateTrainSides.realDimension(own.keySet().iterator().next());
        final ResourceKey<Level> first = IPCreateTrainSides.realDimension(portal.getFirst().dimension);
        final ResourceKey<Level> second = IPCreateTrainSides.realDimension(portal.getSecond().dimension);
        if (first.equals(second) || !(here.equals(first) || here.equals(second))) {
            return false;
        }
        final ResourceKey<Level> target = here.equals(first) ? second : first;
        if (aboard.get(0).server.getLevel(target) == null) {
            return false;
        }
        final long now = aboard.get(0).server.overworld().getGameTime();
        final Answer last = LAST.get(train.id);
        if (last != null && last.target.equals(target) && now - last.tick >= 0 && now - last.tick < ASK_INTERVAL_TICKS) {
            return last.held;
        }
        boolean held = false;
        for (final ServerPlayer player : aboard) {
            // our query first: it has no side effects, unlike NeoForge's travel event asked ahead
            final net.minecraft.network.chat.Component closed = IPPortalAccessRules.query(player, iprevamped.api.PortalAccessTarget.dimension(target));
            if (closed != null) {
                IPPortalAccess.refused(player, target, null, closed);
                held = true;
            } else if (!IPPortalAccess.mayTravel(player, target)) {
                IPPortalAccess.refused(player, target, null);
                held = true;
            }
        }
        LAST.put(train.id, new Answer(target, now, held));
        return held;
    }
}
