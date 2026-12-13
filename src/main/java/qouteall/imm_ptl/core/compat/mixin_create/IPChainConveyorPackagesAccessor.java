/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorPackage;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import java.util.Map;

/** A chain conveyor's packages on their way along each of its chains (package-private in Create). */
@Mixin(value = ChainConveyorBlockEntity.class, remap = false)
public interface IPChainConveyorPackagesAccessor {
    @Accessor("travellingPackages")
    Map<BlockPos, List<ChainConveyorPackage>> ip_travellingPackages();
}
