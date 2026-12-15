/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_sable;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortalPlacement;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * A portal a mod adds at a position in a ship's plot (a portal gun fired at a hull) is moved onto the ship and mounted
 * there ({@link IPShipPortalPlacement}). Wrapped outside every injection, so before Sable's spawn kick at the head of
 * {@code addFreshEntity}, which would move it out of the plot by position only and leave it behind the ship.
 */
@Mixin(value = ServerLevel.class, priority = 1500)
public class MixinServerLevel_PlotPortals {
    @WrapMethod(method = "addFreshEntity")
    private boolean ip$placePlotPortal(final Entity entity, final Operation<Boolean> original) {
        if (!(entity instanceof final Portal portal)) {
            return original.call(entity);
        }
        final IPShipPortalPlacement.Pending pending = IPShipPortalPlacement.beforeAdded(portal);
        final boolean added = original.call(entity);
        IPShipPortalPlacement.afterAdded(portal, pending, added);
        return added;
    }
}
