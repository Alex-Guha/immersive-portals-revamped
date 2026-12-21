/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Field;

/**
 * Aileron rolls the view while flying with an elytra, in {@code GameRenderer.renderLevel}: the roll is the player's yaw
 * minus an eased yaw it keeps on the main camera ({@code Camera.previousEMAValue} and {@code EMAValue}, copied each tick
 * from {@code Minecraft.previousEMA} and {@code EMA}), scaled by an eased speed it keeps on the game renderer
 * ({@code GameRenderer.smoothDeltaMovementSpeed}, eased once per {@code renderLevel}). It goes into the projection, so
 * every portal view, which runs {@code renderLevel} again, needs the same roll as the main view.
 * <p>
 * A portal view swaps a new {@code Camera} in as the main camera (the cross-portal view too), whose eased yaw is zero:
 * the roll was the player's whole yaw, scaled, so the view through a portal (or the whole screen with the camera
 * through one) rolled by an angle that depended on where the player faced. Each view's camera now takes the eased yaw
 * of the camera it replaces, and the eased speed is put back to where it was before the frame, so it eases once per
 * frame and each view gets the main view's.
 * <p>
 * IP turns the player at a turning portal and gives a yaw in -180 to 180, while Aileron's eased yaw stays: the roll
 * jumped by the whole change (several turns for a yaw far from 0) and eased back. The eased yaw now turns with the
 * player.
 */
public final class IPAileronCompat {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean looked = false;
    private static boolean present = false;
    @Nullable
    private static Field cameraPreviousEma;
    @Nullable
    private static Field cameraEma;
    @Nullable
    private static Field minecraftPreviousEma;
    @Nullable
    private static Field minecraftEma;
    @Nullable
    private static Field smoothSpeed;
    private static float speedBeforeFrame;

    private IPAileronCompat() {
    }

    private static boolean present() {
        if (!looked) {
            looked = true;
            if (ModList.get().isLoaded("aileron")) {
                try {
                    cameraPreviousEma = field(Camera.class, "previousEMAValue", double.class);
                    cameraEma = field(Camera.class, "EMAValue", double.class);
                    minecraftPreviousEma = field(Minecraft.class, "previousEMA", float.class);
                    minecraftEma = field(Minecraft.class, "EMA", float.class);
                    smoothSpeed = field(GameRenderer.class, "smoothDeltaMovementSpeed", float.class);
                    present = true;
                }
                catch (ReflectiveOperationException | RuntimeException e) {
                    LOGGER.warn("[IPR] Aileron's camera roll state not found ({}): portal views may roll differently "
                        + "from the main view while flying", e.toString());
                }
            }
        }
        return present;
    }

    /** The field a mixin added under this name, or under a name ending with it (a renamed unique field). */
    private static Field field(Class<?> owner, String name, Class<?> type) throws NoSuchFieldException {
        Field found = null;
        for (Field f : owner.getDeclaredFields()) {
            if (f.getType() != type) {
                continue;
            }
            if (f.getName().equals(name)) {
                found = f;
                break;
            }
            if (found == null && f.getName().endsWith(name)) {
                found = f;
            }
        }
        if (found == null) {
            throw new NoSuchFieldException(owner.getName() + "." + name);
        }
        found.setAccessible(true);
        return found;
    }

    /** Before the frame's first {@code renderLevel}, the main view's or the cross-portal view's. */
    public static void beforeFrame() {
        if (!present()) {
            return;
        }
        try {
            speedBeforeFrame = smoothSpeed.getFloat(Minecraft.getInstance().gameRenderer);
        }
        catch (ReflectiveOperationException e) {
            present = false;
        }
    }

    /** Before a view's {@code renderLevel}, with its camera swapped in for {@code replaced}. */
    public static void beforeView(Camera viewCamera, Camera replaced) {
        if (!present()) {
            return;
        }
        try {
            cameraPreviousEma.setDouble(viewCamera, cameraPreviousEma.getDouble(replaced));
            cameraEma.setDouble(viewCamera, cameraEma.getDouble(replaced));
            smoothSpeed.setFloat(Minecraft.getInstance().gameRenderer, speedBeforeFrame);
        }
        catch (ReflectiveOperationException e) {
            present = false;
        }
    }

    /** IP turned the client player at a portal: their yaw changed by {@code yawChange} degrees. */
    public static void onPlayerTurned(float yawChange) {
        if (!present()) {
            return;
        }
        try {
            Minecraft minecraft = Minecraft.getInstance();
            minecraftPreviousEma.setFloat(minecraft, minecraftPreviousEma.getFloat(minecraft) + yawChange);
            minecraftEma.setFloat(minecraft, minecraftEma.getFloat(minecraft) + yawChange);
            Camera camera = minecraft.gameRenderer.getMainCamera();
            cameraPreviousEma.setDouble(camera, cameraPreviousEma.getDouble(camera) + yawChange);
            cameraEma.setDouble(camera, cameraEma.getDouble(camera) + yawChange);
        }
        catch (ReflectiveOperationException e) {
            present = false;
        }
    }
}
