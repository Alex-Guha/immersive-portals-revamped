/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import qouteall.imm_ptl.core.ducks.IEFrameBuffer;
import qouteall.q_misc_util.Helper;

import java.lang.reflect.Field;

public class IPPortingLibCompat {
    
    public static boolean isPortingLibPresent = false;
    
    private static Field f_port_lib$stencilEnabled;
    
    public static void init() {
        if (ModList.get().isLoaded("porting_lib")) {
            Helper.log("Porting Lib is present");
            isPortingLibPresent = true;
            
            if (FMLEnvironment.dist == Dist.CLIENT) {
                f_port_lib$stencilEnabled = Helper.noError(
                    () -> RenderTarget.class.getDeclaredField("port_lib$stencilEnabled")
                );
                f_port_lib$stencilEnabled.setAccessible(true);
            }
        }
    }
    
    //@OnlyIn(Dist.CLIENT)
    public static boolean getIsStencilEnabled(RenderTarget renderTarget) {
        if (isPortingLibPresent) {
            return Helper.noError(
                () -> (Boolean) f_port_lib$stencilEnabled.get(renderTarget)
            );
        }
        else {
            return ((IEFrameBuffer) renderTarget).ip_getIsStencilBufferEnabled();
        }
    }
    
    //@OnlyIn(Dist.CLIENT)
    public static void setIsStencilEnabled(RenderTarget renderTarget, boolean cond) {
        // Immersive Aeronautics: a change recreates the target's textures; mods that wrap the main one are told
        boolean recreatesMain = renderTarget == Minecraft.getInstance().getMainRenderTarget()
            && getIsStencilEnabled(renderTarget) != cond;
        setIsStencilEnabledAndReload(renderTarget, cond);
        if (recreatesMain) {
            IPVeilCompat.onMainTargetRecreated(renderTarget);
        }
    }

    private static void setIsStencilEnabledAndReload(RenderTarget renderTarget, boolean cond) {
        if (isPortingLibPresent) {
            
            boolean oldValue = getIsStencilEnabled(renderTarget);
            
            if (oldValue != cond) {
                Helper.noError(
                    () -> {
                        f_port_lib$stencilEnabled.set(renderTarget, cond);
                        return null;
                    }
                );
                renderTarget.resize(
                    renderTarget.viewWidth, renderTarget.viewHeight, Minecraft.ON_OSX
                );
            }
        }
        else {
            ((IEFrameBuffer) renderTarget).ip_setIsStencilBufferEnabledAndReload(cond);
        }
        
    }
}
