/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.slf4j.Logger;

import java.lang.reflect.Field;

/**
 * Aeronautics Camera Sync keeps the tilt it gives the camera (the deck's tilt, eased) in world coordinates
 * ({@code CameraController.smoothedTilt}). A portal turns the player but not that tilt, so after crossing a turning
 * portal (one on a tilted ship) the tilt pointed the wrong way in the new world: the camera, which Camera Sync swings
 * about the feet with it, went back behind the portal for a few frames, and the view rolled.
 * <p>
 * When IP turns the player ({@code TransformationManager.managePlayerRotationAndChangeGravity}), the tilt is turned with
 * them: {@code T' = P T P⁻¹}, {@code P} the change of the player's vanilla camera rotation ({@code Camera.setRotation}).
 * IP keeps the view where it was by starting its turn animation {@code A} with {@code A⁻¹ V' = R V} ({@code R} the
 * portal's rotation, {@code V} and {@code V'} the camera rotations from the angles before and after); with Camera Sync's
 * tilt the view is {@code A⁻¹ T V}, and {@code A⁻¹ T' V' = R T V} holds for that {@code T'}. Camera Sync then eases it
 * to the new world's target as usual.
 */
public final class IPCameraSyncCompat {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean looked = false;
    @Nullable
    private static Quaternionf smoothedTilt;

    private IPCameraSyncCompat() {
    }

    @Nullable
    private static Quaternionf tilt() {
        if (!looked) {
            looked = true;
            if (ModList.get().isLoaded("aero_cam_sync")) {
                try {
                    Field field = Class.forName("com.playsi.aero_cam_sync.client.tilt.CameraController")
                        .getDeclaredField("smoothedTilt");
                    field.setAccessible(true);
                    smoothedTilt = (Quaternionf) field.get(null);
                }
                catch (ReflectiveOperationException | RuntimeException e) {
                    LOGGER.warn("[IPR] Aeronautics Camera Sync's camera tilt not found ({}): it is not turned with the "
                        + "player through portals", e.toString());
                }
            }
        }
        return smoothedTilt;
    }

    private static Quaternionf cameraRotation(float yaw, float pitch) {
        float deg = (float) (Math.PI / 180.0);
        return new Quaternionf().rotationYXZ((float) Math.PI - yaw * deg, -pitch * deg, 0);
    }

    /** IP turned the client player through a portal, from these view angles to those. */
    public static void onPlayerTurned(float oldYaw, float oldPitch, float newYaw, float newPitch) {
        Quaternionf tilt = tilt();
        if (tilt == null) {
            return;
        }
        Quaternionf p = cameraRotation(newYaw, newPitch).mul(cameraRotation(oldYaw, oldPitch).conjugate());
        Quaternionf turned = new Quaternionf(p).mul(tilt).mul(new Quaternionf(p).conjugate());
        tilt.set(turned);
    }
}
