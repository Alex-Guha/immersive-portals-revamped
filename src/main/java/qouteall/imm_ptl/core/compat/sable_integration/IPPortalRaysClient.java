/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.ClientWorldLoader;

/** Client side of {@link IPPortalRays}: kept apart so the server never loads client classes. */
final class IPPortalRaysClient {
    private IPPortalRaysClient() {
    }

    /** @return the client world of {@code dimension} if IP has it loaded; never creates one */
    @Nullable
    static Level optionalWorld(final ResourceKey<Level> dimension) {
        return ClientWorldLoader.getOptionalWorld(dimension);
    }
}
