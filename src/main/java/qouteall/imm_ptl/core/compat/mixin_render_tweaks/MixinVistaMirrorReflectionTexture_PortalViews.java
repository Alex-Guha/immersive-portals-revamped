/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.mehvahdjukaar.vista.client.AdaptiveUpdateScheduler;
import net.mehvahdjukaar.vista.client.textures.perspective.MirrorReflectionTexture;
import net.mehvahdjukaar.vista.common.mirror.MirrorBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;

/**
 * Vista 6.0.5 defers mirror reflection renders onto {@code MirrorTextureManager.SCHEDULER}, which runs at the end of
 * the render tick (outside portal passes, with {@link Minecraft#level} back on the player's own dimension). The
 * scheduled callback bails out if {@code mirror.getLevel() != Minecraft.getInstance().level} (dropping every mirror in
 * another dimension seen through a portal) or if {@code ScreenOcclusion} ({@code OcclusionChecker} from 6.1.0) says
 * the mirror is outside the main camera's frustum or line of sight (freezing mirrors seen through same-dimension
 * portals after their first render).
 * <p>
 * When {@code requestReflection} is called during a portal pass or for a mirror in another client dimension, replace
 * the deferred task with one that verifies the mirror and its client world are still loaded and delegates to
 * {@link #renderReflection}, where {@link MixinVistaLevelRenderer_FeedWorld} switches into the mirror's world.
 * <p>
 * {@code require = 0} so Vista 6.0.0–6.0.4 (which use {@code maybeRenderReflection} instead of
 * {@code requestReflection}) stay compatible.
 */
@Mixin(targets = "net.mehvahdjukaar.vista.client.textures.perspective.MirrorReflectionTexture", remap = false)
public abstract class MixinVistaMirrorReflectionTexture_PortalViews {

    @Shadow
    public abstract void renderReflection(MirrorBlockEntity mirror, Vec3 eye);

    @WrapOperation(
        method = "requestReflection",
        at = @At(
            value = "INVOKE",
            target = "Lnet/mehvahdjukaar/vista/client/AdaptiveUpdateScheduler;requestUpdate(Ljava/lang/Object;DLjava/lang/Runnable;)V"
        ),
        require = 0
    )
    private void ip_requestPortalMirrorIdle(
        AdaptiveUpdateScheduler<Object> scheduler, Object id, double maxFps, Runnable task,
        Operation<Void> original,
        @Local(argsOnly = true) MirrorBlockEntity mirror,
        @Local(argsOnly = true) Vec3 eye
    ) {
        original.call(scheduler, id, maxFps, ip_wrapIfPortalMirror(mirror, eye, task));
    }

    @WrapOperation(
        method = "requestReflection",
        at = @At(
            value = "INVOKE",
            target = "Lnet/mehvahdjukaar/vista/client/AdaptiveUpdateScheduler;requestUpdate(Ljava/lang/Object;Ljava/lang/Runnable;)V"
        ),
        require = 0
    )
    private void ip_requestPortalMirrorActive(
        AdaptiveUpdateScheduler<Object> scheduler, Object id, Runnable task,
        Operation<Void> original,
        @Local(argsOnly = true) MirrorBlockEntity mirror,
        @Local(argsOnly = true) Vec3 eye
    ) {
        original.call(scheduler, id, ip_wrapIfPortalMirror(mirror, eye, task));
    }

    @Unique
    private Runnable ip_wrapIfPortalMirror(MirrorBlockEntity mirror, Vec3 eye, Runnable originalTask) {
        if (!PortalRendering.isRendering()
            && !ClientWorldLoader.getIsWorldSwitched()
            && mirror.getLevel() == Minecraft.getInstance().level
        ) {
            return originalTask;
        }
        MirrorReflectionTexture self = (MirrorReflectionTexture) (Object) this;
        return () -> {
            if (self.isClosed() || mirror.isRemoved()) {
                return;
            }
            if (mirror.getLevel() instanceof ClientLevel mirrorWorld
                && (mirrorWorld == Minecraft.getInstance().level
                    || ClientWorldLoader.getOptionalWorld(mirrorWorld.dimension()) == mirrorWorld)
            ) {
                this.renderReflection(mirror, eye);
            }
        };
    }
}
