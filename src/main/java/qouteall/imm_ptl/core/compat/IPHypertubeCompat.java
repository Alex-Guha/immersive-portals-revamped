/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Camera;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Field;

/**
 * Create: Hypertubes turns the camera to follow the tube, at the end of every {@code Camera.setup}: one eased direction
 * for the whole game, eased by the time since that camera's last setup, a time it keeps on the {@code Camera}
 * ({@code createHypertube$lastTickTime}). A new camera's is 0, which counts as the longest step it allows, 0.1 seconds.
 * The cross-portal view's probe camera is new every frame, with or without a portal in view, and so is each portal
 * view's camera: the direction eased many times too fast, so the camera snapped to the tube's direction.
 * <p>
 * Our cameras take the time of the camera they stand in for before their setup and hand it back afterwards, so all the
 * setups of a frame together ease by the frame's own time.
 */
public final class IPHypertubeCompat {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean looked = false;
    @Nullable
    private static Field lastTickTime;

    private IPHypertubeCompat() {
    }

    /** Before {@code to} is set up in place of {@code from}, and after it, the other way round. */
    public static void carryCameraTime(Camera from, Camera to) {
        if (!looked) {
            looked = true;
            if (ModList.get().isLoaded("create_hypertube")) {
                try {
                    lastTickTime = IPAileronCompat.field(Camera.class, "createHypertube$lastTickTime", long.class);
                }
                catch (ReflectiveOperationException | RuntimeException e) {
                    LOGGER.warn("[IPR] Create: Hypertubes' camera time not found ({}): the camera may turn too fast "
                        + "inside tubes", e.toString());
                }
            }
        }
        if (lastTickTime == null) {
            return;
        }
        try {
            lastTickTime.setLong(to, lastTickTime.getLong(from));
        }
        catch (ReflectiveOperationException e) {
            lastTickTime = null;
        }
    }
}
