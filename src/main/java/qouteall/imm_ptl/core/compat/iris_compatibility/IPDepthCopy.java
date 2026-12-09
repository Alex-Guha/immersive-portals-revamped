/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.iris_compatibility;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.logging.LogUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.slf4j.Logger;

import java.nio.ByteBuffer;

/**
 * A copy of the main framebuffer's depth, in a depth texture of exactly the main one's internal format.
 * <p>
 * A depth blit needs both depth formats to be the same. The main framebuffer's depth has no stencil while
 * {@link IrisPortalRenderer} is in use, and its format is whatever the driver chose for vanilla's request, so a
 * framebuffer made the usual way may not match it: the blit then fails ({@code GL_INVALID_OPERATION}) and leaves the copy
 * empty. This one follows the main depth's format at every copy.
 */
final class IPDepthCopy {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean loggedIncomplete;

    private int framebuffer;
    private int texture;
    private int format;
    private int width;
    private int height;
    private boolean complete;

    /** The copy's depth texture, or 0 when no copy could be made. */
    int texture() {
        return complete ? texture : 0;
    }

    /** Copies {@code main}'s depth; the framebuffer and texture bindings are kept. */
    void copyFrom(RenderTarget main) {
        int mainTexture = main.getDepthTextureId();
        if (mainTexture <= 0) {
            complete = false;
            return;
        }
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);

        GL11.glBindTexture(GL11.GL_TEXTURE_2D, mainTexture);
        int mainFormat = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT);
        if (texture == 0 || mainFormat != format || main.width != width || main.height != height) {
            allocate(mainFormat, main.width, main.height);
        }

        if (complete) {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
            GL30.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height,
                GL11.GL_DEPTH_BUFFER_BIT, GL11.GL_NEAREST);
        }
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
    }

    /** (Re)allocates the texture in {@code internalFormat} and attaches it; leaves this framebuffer bound. */
    private void allocate(int internalFormat, int w, int h) {
        if (texture == 0) {
            texture = GL11.glGenTextures();
        }
        if (framebuffer == 0) {
            framebuffer = GL30.glGenFramebuffers();
        }
        boolean packed = internalFormat == GL30.GL_DEPTH24_STENCIL8 || internalFormat == GL30.GL_DEPTH32F_STENCIL8;
        int pixelFormat = packed ? GL30.GL_DEPTH_STENCIL : GL11.GL_DEPTH_COMPONENT;
        int type;
        if (internalFormat == GL30.GL_DEPTH24_STENCIL8) {
            type = GL30.GL_UNSIGNED_INT_24_8;
        }
        else if (internalFormat == GL30.GL_DEPTH32F_STENCIL8) {
            type = GL30.GL_FLOAT_32_UNSIGNED_INT_24_8_REV;
        }
        else {
            // vanilla asks for GL_DEPTH_COMPONENT with float data; the driver picks the same size for the same request
            type = GL11.GL_FLOAT;
        }

        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL30.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL30.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFormat, w, h, 0, pixelFormat, type, (ByteBuffer) null);

        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL11.GL_TEXTURE_2D, 0, 0);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, 0, 0);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER,
            packed ? GL30.GL_DEPTH_STENCIL_ATTACHMENT : GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, texture, 0);
        GL11.glDrawBuffer(GL11.GL_NONE);
        GL11.glReadBuffer(GL11.GL_NONE);
        complete = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE;
        format = internalFormat;
        width = w;
        height = h;
        if (!complete && !loggedIncomplete) {
            loggedIncomplete = true;
            LOGGER.warn("[IPR] Could not make a depth copy in format 0x{}: portals seen through translucents and "
                + "held items in front of portals may show wrongly with this shader pack", Integer.toHexString(internalFormat));
        }
    }
}
