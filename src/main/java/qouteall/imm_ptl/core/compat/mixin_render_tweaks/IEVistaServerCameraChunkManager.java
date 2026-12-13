/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import net.mehvahdjukaar.vista.common.chunk_tracking.ServerCameraChunkManager;
import net.mehvahdjukaar.vista.common.tv.TVBlockEntity;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;
import java.util.Set;

/** Vista's televisions loaded on the server (IPVistaCameras). */
@Mixin(value = ServerCameraChunkManager.class, remap = false)
public interface IEVistaServerCameraChunkManager {
    @Accessor("loadedTvsByDimension")
    static Map<ResourceKey<Level>, Set<TVBlockEntity>> ip_getLoadedTvs() {
        throw new AssertionError();
    }
}
