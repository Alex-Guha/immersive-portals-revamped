/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import net.createmod.catnip.data.Couple;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.create_integration.IPCreateTrainAccess;

/**
 * {@code Carriage.travel}'s portal listener (true: the carriage stops at the portal) also stops a train with a player
 * aboard who may not go where the portal leads ({@link IPCreateTrainAccess}). Create Teleporters injects at its head
 * for its own portals, and returns before this runs when it does.
 */
@Mixin(value = Carriage.class, remap = false)
public class MixinCarriage_PortalAccess {
    @ModifyReturnValue(method = "lambda$travel$8", at = @At("RETURN"), require = 0, expect = 0)
    private boolean ip_holdForRefusedRider(final boolean blocked, final Couple<TrackNodeLocation> portal) {
        return blocked || IPCreateTrainAccess.holdsAtPortal((Carriage) (Object) this, portal);
    }
}
