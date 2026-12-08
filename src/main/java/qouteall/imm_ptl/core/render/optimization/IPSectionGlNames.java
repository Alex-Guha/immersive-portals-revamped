/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.render.optimization;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.ARBDirectStateAccess;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;

/**
 * GL names for the vertex buffers of the section columns {@link qouteall.imm_ptl.core.render.ImmPtlViewArea}
 * makes (only without Sodium). Unlike vanilla's view area, it makes columns as the camera moves: one row of
 * columns is thousands of buffers and vertex arrays, and asking the driver for each name alone costs a frame
 * (about 15 ms a row at render distance 12 on NVIDIA). Names come from here instead, reserved in batches and
 * topped up a batch a frame. With direct state access they are created objects ({@code glCreate*}), as Veil
 * makes every {@code GlStateManager} name, so code that uses them without binding them first still works.
 * Only {@code VertexBuffer}s made inside {@link #beginColumns()}/{@link #endColumns()} take them
 * ({@code MixinVertexBuffer_SectionNames}); every other name is made as before.
 */
public final class IPSectionGlNames {
    private static final int BATCH = 1000;

    private static final IntArrayList buffers = new IntArrayList();
    private static final IntArrayList arrays = new IntArrayList();
    private static boolean active = false;
    private static boolean used = false;
    private static Boolean dsa = null;

    private IPSectionGlNames() {
    }

    public static void beginColumns() {
        active = true;
        used = true;
    }

    public static void endColumns() {
        active = false;
    }

    public static boolean isActive() {
        return active;
    }

    public static int takeBuffer() {
        if (buffers.isEmpty()) {
            reserve(true);
        }
        return buffers.popInt();
    }

    public static int takeArray() {
        if (arrays.isEmpty()) {
            reserve(false);
        }
        return arrays.popInt();
    }

    /**
     * Once a frame, on the render thread: one batch towards two rows of columns at the current render distance.
     * Nothing until a column has been made, so with Sodium the pool stays empty.
     */
    public static void topUp() {
        if (!used) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int sectionsY = mc.level != null ? mc.level.getSectionsCount() : 24;
        int width = 2 * mc.options.getEffectiveRenderDistance() + 1;
        int vertexBuffers = 2 * width * sectionsY * 5;
        if (buffers.size() < vertexBuffers * 2) {
            reserve(true);
        }
        else if (arrays.size() < vertexBuffers) {
            reserve(false);
        }
    }

    private static void reserve(boolean buffer) {
        if (dsa == null) {
            GLCapabilities caps = GL.getCapabilities();
            dsa = caps.OpenGL45 || caps.GL_ARB_direct_state_access;
        }
        int[] ids = new int[BATCH];
        if (buffer) {
            if (dsa) {
                ARBDirectStateAccess.glCreateBuffers(ids);
            }
            else {
                GL15.glGenBuffers(ids);
            }
            buffers.addElements(buffers.size(), ids);
        }
        else {
            if (dsa) {
                ARBDirectStateAccess.glCreateVertexArrays(ids);
            }
            else {
                GL30.glGenVertexArrays(ids);
            }
            arrays.addElements(arrays.size(), ids);
        }
    }
}
