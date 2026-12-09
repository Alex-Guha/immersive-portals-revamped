/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import dev.engine_room.flywheel.backend.gl.shader.GlProgram;
import org.lwjgl.opengl.GL20;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * IP's clip planes in the Flywheel programs of Iris &amp; Oculus Flywheel Compat (backend {@code irisflw:iris_instancing}).
 * <p>
 * That mod compiles Flywheel's sources itself (its own {@code Compilation}, so {@link IPFlywheelPortalClip#patchVertexSource}
 * never sees them), with its own {@code main.vert}: {@code main} runs {@code _flw_main} and ends with
 * {@code gl_Position = flw_vertexPos;}. Its linker then merges that program into the pack's vertex shader: every
 * declaration but {@code main} goes before the pack's, and {@code main}'s body is put at the start of the pack's
 * {@code main}, so {@code flw_vertexPos} holds the vertex (relative to Flywheel's render origin) by the line after it.
 * The clip distances are written there: {@code gl_ClipDistance[0]} is IP's front clipping plane (portal passes, and
 * a far half's plane), {@code gl_ClipDistance[1]} the straddle cut ({@link IPFlywheelStraddleClip}: per embedding,
 * through the uniform its instancing path sets in {@code setupDraw}). Shadow programs keep the cut and not IP's plane,
 * as Colorwheel's do.
 * <p>
 * Its programs override {@link GlProgram#bind} without calling it, so the defaults our {@code GlProgram.bind} hook sets
 * are set here ({@link #setBindUniforms}).
 */
public final class IPIrisFlwClip {
    private static final Logger LOGGER = LoggerFactory.getLogger(IPIrisFlwClip.class);

    private static final String MAIN_START = "void main() {";
    private static final String POSITION_LINE = "gl_Position = flw_vertexPos;";

    private static boolean logged;
    private static boolean failureLogged;
    private static boolean perVertexLogged;

    private IPIrisFlwClip() {
    }

    /** The Flywheel half of an irisflw program, before it is merged into the pack's vertex shader {@code packSource}. */
    public static String patchFlywheelSource(String packSource, String flwSource, boolean shadow) {
        if (flwSource == null) {
            return null;
        }
        int main = flwSource.indexOf(MAIN_START);
        int position = flwSource.indexOf(POSITION_LINE);
        if (main < 0 || position < main) {
            if (!failureLogged) {
                failureLogged = true;
                LOGGER.warn("[IPIrisFlwClip] an Iris Flywheel Compat vertex shader has no \"{}\" in main: that mod changed, its parts are not clipped at portals", POSITION_LINE);
            }
            return flwSource;
        }
        if ((packSource != null && packSource.contains("gl_PerVertex")) || flwSource.contains("gl_PerVertex")) {
            // a redeclared gl_PerVertex block without gl_ClipDistance would not compile with the lines below
            if (!perVertexLogged) {
                perVertexLogged = true;
                LOGGER.info("[IPIrisFlwClip] a shader pack program redeclares gl_PerVertex: Iris Flywheel Compat's parts are left unclipped at portals");
            }
            return flwSource;
        }
        String portal = IPFlywheelPortalClip.UNIFORM;
        String ship = IPFlywheelStraddleClip.UNIFORM;
        String declarations = "uniform vec4 " + portal + ";\nuniform vec4 " + ship + ";\n";
        String clip0 = shadow
            ? "1.0"
            : "dot(flw_vertexPos.xyz - flw_cameraPos, " + portal + ".xyz) + " + portal + ".w";
        String clipLines = POSITION_LINE
            + "\n    gl_ClipDistance[0] = " + clip0 + ";"
            + "\n    gl_ClipDistance[1] = dot(flw_vertexPos.xyz, " + ship + ".xyz) + " + ship + ".w;";
        String patched = flwSource.substring(0, main)
            + declarations
            + flwSource.substring(main, position)
            + clipLines
            + flwSource.substring(position + POSITION_LINE.length());
        if (!logged) {
            logged = true;
            LOGGER.info("[IPIrisFlwClip] patching Iris Flywheel Compat's vertex programs with IP's clipping planes");
        }
        return patched;
    }

    /**
     * After an irisflw program's {@code bind}: IP's front plane (or none), and the straddle cut's default, which rejects
     * every world-level draw of a far half; embedded draws then set their own in {@code setupDraw}.
     */
    public static void setBindUniforms(GlProgram program) {
        float[] plane = IPFlywheelPortalClip.activePlane();
        if (plane == null) {
            plane = IPFlywheelPortalClip.noClipping();
        }
        int portal = program.getUniformLocation(IPFlywheelPortalClip.UNIFORM);
        if (portal >= 0) {
            GL20.glUniform4f(portal, plane[0], plane[1], plane[2], plane[3]);
        }
        int ship = program.getUniformLocation(IPFlywheelStraddleClip.UNIFORM);
        if (ship >= 0) {
            if (IPFlywheelStraddleClip.isFarHalfPass()) {
                GL20.glUniform4f(ship, 0f, 0f, 0f, -1f);
            }
            else {
                GL20.glUniform4f(ship, 0f, 0f, 0f, 1f);
            }
        }
    }
}
