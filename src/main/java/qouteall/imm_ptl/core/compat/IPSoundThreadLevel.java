/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import org.slf4j.Logger;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The level for sound mods that read {@code Minecraft.level} on the sound thread.
 * <p>
 * Immersive Portals sets {@code Minecraft.level} to other dimensions for a moment while it handles their packets,
 * ticks them and renders portal views. Code on the sound thread that reads it then sees whichever dimension is in at
 * that moment, so a sound could be treated as if it were in another dimension. Every sound that plays is in the
 * player's world (sounds from other dimensions are played at the portal's exit point), and the player's level is never
 * switched, so these mods are given the player's level.
 */
public final class IPSoundThreadLevel {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();

    private IPSoundThreadLevel() {
    }

    /** The player's level, or {@code current} without a player. */
    public static ClientLevel forSounds(Minecraft minecraft, ClientLevel current, String mod) {
        LocalPlayer player = minecraft.player;
        if (player != null && player.level() instanceof ClientLevel playerLevel) {
            if (current != playerLevel && LOGGED.add(mod)) {
                LOGGER.info("[IPA] {} read another dimension on the sound thread; giving it the player's level",
                    mod);
            }
            return playerLevel;
        }
        return current;
    }
}
