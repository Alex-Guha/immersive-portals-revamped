/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.dh_integration;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.config.EDhApiDepthRange;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderProxy;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeApplyShaderRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import com.seibel.distanthorizons.api.objects.DhApiResult;
import com.seibel.distanthorizons.core.util.math.DhMat4f;
import org.joml.Matrix4f;

/**
 * Hands DH's depth texture and projection to {@link IPDhLodOcclusion} in every pass, right before DH applies its LODs
 * to Minecraft's buffer (its depth texture then holds this pass's LODs; a nested portal pass clears it).
 */
public final class IPDhLodOcclusionCapture extends DhApiBeforeApplyShaderRenderEvent {
    private IPDhLodOcclusionCapture() {
    }

    public static void init() {
        DhApi.events.bind(DhApiBeforeApplyShaderRenderEvent.class, new IPDhLodOcclusionCapture());
    }

    @Override
    public void beforeRender(DhApiCancelableEventParam<DhApiRenderParam> event) {
        DhApiRenderParam param = event.value;
        if (param == null || param.dhProjectionMatrix == null) {
            return;
        }
        capture(DhMat4f.createJomlMatrix(param.dhProjectionMatrix), false);
    }

    /** Whether DH draws its LODs (its "Enable Rendering" option); true when DH cannot be asked. */
    public static boolean isDhRendering() {
        try {
            Boolean enabled = DhApi.Delayed.configs == null ? null
                : DhApi.Delayed.configs.graphics().renderingEnabled().getValue();
            return enabled == null || enabled;
        } catch (Throwable e) {
            return true;
        }
    }

    /**
     * With a shader pack: DH fires no apply event, but its depth texture still holds the pass's LODs, drawn with the
     * pack's {@code dhProjection} ({@code IPIrisDhLodDepth}, before the pass's portals are drawn).
     */
    public static void captureForShaderPack(Matrix4f dhProjection) {
        capture(dhProjection, true);
    }

    private static void capture(Matrix4f dhProjection, boolean shaderPack) {
        if (!IPDhLodOcclusion.ENABLED) {
            return;
        }
        try {
            IDhApiRenderProxy proxy = DhApi.Delayed.renderProxy;
            if (proxy == null) {
                return;
            }
            DhApiResult<Integer> depthTexture = proxy.getDhDepthTextureGlId();
            if (!depthTexture.success || depthTexture.payload == null) {
                return;
            }
            boolean zeroToOne = proxy.getDepthRange() == EDhApiDepthRange.ZERO_TO_POS_ONE;
            IPDhLodOcclusion.capture(
                depthTexture.payload,
                dhProjection,
                zeroToOne ? 1f : 2f,
                zeroToOne ? 0f : -1f,
                proxy.getDepthDirection().farDepth,
                shaderPack
            );
        } catch (Throwable e) {
            IPDhLodOcclusion.disable(e);
        }
    }
}
