/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_sable;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.sublevel.SubLevel;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleRender;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Pym (bundled by Create: Pocket Sized) leaves out of Sable's terrain and block entity draws every ship whose own bounding
 * box is outside the view ({@code RenderFrame.mayBeVisible}, from its {@code renderSectionLayer} and
 * {@code renderBlockEntities} hooks). A far half (and, under a shader pack, a ship drawn in front of a portal inside its
 * view) goes through those same draws at the pose mapped through the portal, while its own box stays on the other side
 * of the portal, usually outside the view: Pym dropped it, and the ship's part past a portal was invisible until the
 * whole ship had crossed. A ship drawn by {@link IPStraddleRender}'s projections is never left out here.
 */
@Mixin(targets = "com.misterblusky9.pym.api.client.RenderFrame", remap = false)
public class MixinPymRenderFrame_Projections {
    @Unique
    private static final Logger ip_LOGGER = LogUtils.getLogger();
    @Unique
    private static final Set<UUID> ip_logged = new HashSet<>();

    @WrapMethod(method = "mayBeVisible", require = 0)
    private static boolean ip_keepProjections(final SubLevel subLevel, final Operation<Boolean> original) {
        final boolean visible = original.call(subLevel);
        if (visible || subLevel == null || !IPStraddleRender.isProjecting(subLevel)) {
            return visible;
        }
        if (ip_logged.add(subLevel.getUniqueId())) {
            ip_LOGGER.info("[IPStraddle] Pym's ship culling would have hidden ship {} drawn through a portal (it tests the ship "
                    + "where it is, not where it is drawn); drawn anyway", subLevel.getUniqueId());
        }
        return true;
    }
}
