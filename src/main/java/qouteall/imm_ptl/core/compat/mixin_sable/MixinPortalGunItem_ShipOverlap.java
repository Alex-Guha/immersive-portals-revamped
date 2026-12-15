/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_sable;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import qouteall.imm_ptl.core.compat.mounted_portals.IPGunPortalsOnShips;
import qouteall.q_misc_util.my_util.IntBox;

/**
 * Immersive Portal Gun refuses a spot whose wall already holds one of its portals ({@code portalExistsInArea}). It looks
 * for that portal by the wall's box, which for a hull is in the ship's plot, while a portal mounted on the ship is where
 * the ship is ({@link IPGunPortalsOnShips#existsOnShip}).
 */
@Mixin(targets = "tk.meowmc.portalgun.items.PortalGunItem", remap = false)
public class MixinPortalGunItem_ShipOverlap {
    @WrapMethod(method = "portalExistsInArea", require = 0)
    private static boolean ip$alsoOnShip(final Level world, final IntBox wallArea, final Direction wallFacing,
                                         final Operation<Boolean> original) {
        return original.call(world, wallArea, wallFacing) || IPGunPortalsOnShips.existsOnShip(world, wallArea, wallFacing);
    }
}
