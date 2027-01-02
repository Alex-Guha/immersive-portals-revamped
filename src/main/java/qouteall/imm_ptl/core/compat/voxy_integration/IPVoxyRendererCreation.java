/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.voxy_integration;

import com.mojang.logging.LogUtils;
import me.cortex.voxy.client.core.IGetVoxyRenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.ducks.IEMinecraftClient;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;

/**
 * Voxy's render systems for the level renderers IP keeps for other dimensions.
 * <p>
 * Since 0.4.2 Roxy lets Voxy make a render system for {@code Minecraft.levelRenderer} only and skips any other level
 * renderer without a word. IP makes another dimension's level renderer while the player's is the current one, and makes
 * it the current one when the player goes through a portal: that dimension had no LODs through the portal nor after the
 * crossing, and Roxy, which pushes the terrain fog out only when there is a render system, left the fog at the vanilla
 * render distance. A render system for one of IP's level renderers is now made with that renderer as the current one for
 * the call. With an older Roxy, or Neo Voxy, Voxy has made it already and nothing happens here.
 */
public final class IPVoxyRendererCreation {
    private static final Logger LOGGER = LogUtils.getLogger();

    private IPVoxyRendererCreation() {
    }

    /** After {@code allChanged}, where Voxy makes a level renderer's render system. */
    public static void createIfRefused(LevelRenderer levelRenderer, @Nullable ClientLevel level) {
        if (level == null || PortalRendering.isRendering() || !isOfOtherDimension(levelRenderer, level)) {
            return;
        }
        if (levelRenderer instanceof IGetVoxyRenderSystem holder && holder.voxy$getRenderSystem() == null) {
            create(levelRenderer, level);
            if (holder.voxy$getRenderSystem() != null) {
                LOGGER.info("[IPVoxy] Made Voxy's renderer of {}", level.dimension().location());
            }
        }
    }

    /** Makes the render system of {@code levelRenderer}, which has none. */
    public static void create(LevelRenderer levelRenderer, ClientLevel level) {
        Minecraft client = Minecraft.getInstance();
        LevelRenderer current = client.levelRenderer;
        IPVoxyPortalView.beginRendererCreation(level);
        ((IEMinecraftClient) client).ip_setWorldRenderer(levelRenderer);
        try {
            ((IGetVoxyRenderSystem) levelRenderer).voxy$createRenderer();
        }
        finally {
            ((IEMinecraftClient) client).ip_setWorldRenderer(current);
            IPVoxyPortalView.endRendererCreation();
        }
    }

    /** Not the player's own level renderer, whose reloads Roxy defers, nor one another mod made. */
    private static boolean isOfOtherDimension(LevelRenderer levelRenderer, ClientLevel level) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.player.level() == level) {
            return false;
        }
        return ClientWorldLoader.getIsCreatingClientWorld()
            || ClientWorldLoader.WORLD_RENDERER_MAP.containsValue(levelRenderer);
    }
}
