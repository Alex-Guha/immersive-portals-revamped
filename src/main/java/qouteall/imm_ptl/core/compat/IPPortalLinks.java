/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import iprevamped.api.IPPortalLinkAPI;
import iprevamped.api.PortalMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.portal.Mirror;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.q_misc_util.my_util.DQuaternion;

import java.util.UUID;

/** The implementation of {@code iprevamped.api.IPPortalLinkAPI} (no promise: only the API class is one). */
public final class IPPortalLinks {
    private static final double ON_GRID = 1.0e-4;

    private IPPortalLinks() {
    }

    /** The portal {@code id} in {@code level}: a portal entity or a global portal; null when not loaded there. */
    @Nullable
    public static Portal find(final Level level, final UUID id) {
        final Entity entity = level instanceof final ServerLevel server ? server.getEntity(id) : McHelper.getEntityByUUID(level, id);
        if (entity instanceof final Portal portal) {
            return portal;
        }
        for (final Portal portal : GlobalPortalStorage.getGlobalPortals(level)) {
            if (portal.getUUID().equals(id)) {
                return portal;
            }
        }
        return null;
    }

    @Nullable
    public static Level levelOf(final Level near, final ResourceKey<Level> dimension) {
        if (near.dimension() == dimension) {
            return near;
        }
        if (near instanceof final ServerLevel server) {
            return server.getServer().getLevel(dimension);
        }
        return near.isClientSide() ? ClientLevels.optional(dimension) : null;
    }

    /** Where {@code target} is through its portal, seen from {@code level} (the portal's own level); null when it is not now. */
    @Nullable
    public static IPPortalLinkAPI.Resolved resolve(final Level level, final IPPortalLinkAPI.PortalTarget target) {
        final Portal portal = find(level, target.portal());
        if (portal == null || portal.isRemoved() || portal instanceof Mirror || portal.getDestDim() != target.dimension()) {
            return null;
        }
        final Level far = levelOf(level, target.dimension());
        if (far == null || !far.isLoaded(target.pos())) {
            return null;
        }
        return new IPPortalLinkAPI.Resolved(far, target.pos(), portal, PortalMap.of(portal));
    }

    /** Whether {@code portal} maps blocks onto blocks keeping their orientation: unscaled, unturned, on the block grid. */
    public static boolean mapsBlocks(final Portal portal) {
        if (portal instanceof Mirror || Math.abs(portal.getScale() - 1.0) > 1.0e-9) {
            return false;
        }
        final DQuaternion rotation = portal.getRotationD();
        if (!DQuaternion.isClose(rotation, DQuaternion.identity, 1.0e-10)) {
            return false;
        }
        final Vec3 offset = portal.transformPoint(Vec3.ZERO);
        return Math.abs(offset.x - Math.rint(offset.x)) < ON_GRID && Math.abs(offset.y - Math.rint(offset.y)) < ON_GRID
                && Math.abs(offset.z - Math.rint(offset.z)) < ON_GRID;
    }

    /** {@code far} (a block past {@code portal}) seen back through it, in the portal's own level. */
    public static BlockPos unfold(final Portal portal, final BlockPos far) {
        return BlockPos.containing(portal.inverseTransformPoint(Vec3.atCenterOf(far)));
    }

    /** Client-only lookups, loaded only on the client. */
    private static final class ClientLevels {
        @Nullable
        static Level optional(final ResourceKey<Level> dimension) {
            return qouteall.imm_ptl.core.ClientWorldLoader.getOptionalWorld(dimension);
        }
    }
}
