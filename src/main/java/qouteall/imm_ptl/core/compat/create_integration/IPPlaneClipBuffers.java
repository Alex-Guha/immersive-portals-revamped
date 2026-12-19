/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A buffer source whose quads are cut at a plane ({@link IPPlaneClipConsumer}), for drawing code that takes a buffer
 * source and may draw in several render types (other mods' additions included): what it draws reaches {@code out} at
 * {@link #finish}, each render type's consumer asked for only then. Render types that are not quads pass through uncut.
 */
public final class IPPlaneClipBuffers implements MultiBufferSource {
    private final MultiBufferSource out;
    private final Vector3f point;
    private final Vector3f normal;
    private final Map<RenderType, IPPlaneClipConsumer> cuts = new LinkedHashMap<>();

    /** Keeps where {@code (p - point) . normal >= 0}, the plane in the space the vertices arrive in (after the pose). */
    public IPPlaneClipBuffers(final MultiBufferSource out, final Vector3f point, final Vector3f normal) {
        this.out = out;
        this.point = point;
        this.normal = normal;
    }

    @Override
    public VertexConsumer getBuffer(final RenderType type) {
        if (type.mode() != VertexFormat.Mode.QUADS) {
            return this.out.getBuffer(type);
        }
        return this.cuts.computeIfAbsent(type, t -> new IPPlaneClipConsumer(() -> this.out.getBuffer(t), this.point, this.normal));
    }

    /** Cuts what was drawn and hands on what is kept. */
    public void finish() {
        for (final IPPlaneClipConsumer cut : this.cuts.values()) {
            cut.finish();
        }
        this.cuts.clear();
    }
}
