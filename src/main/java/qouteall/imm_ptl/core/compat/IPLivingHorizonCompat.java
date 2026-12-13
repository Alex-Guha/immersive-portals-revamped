/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.logging.LogUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.ClientWorldLoader;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Tells Living Horizon (livinghorizon) which mobs are already in the player's new world after a crossing.
 * <p>
 * Living Horizon draws remembered copies of mobs that are no longer loaded. It learns which mobs are in the player's
 * world from entity join events, and when {@code Minecraft.level} changes it turns the old world's mobs into copies,
 * expecting the new world's mobs to join afterwards. IP loads the destination's mobs into its own client world for the
 * portal view before the crossing, so they joined while that world was not the player's, and Living Horizon dropped
 * them. After a crossing back, it drew the copies it made on leaving beside the real mobs, and in single player moved
 * each copy to where the server has its mob, onto the real one.
 * <p>
 * So on a crossing each entity of the new world is passed to its public {@code MobMemory.onLoad}, as if it had just
 * joined: the copy of a mob already there is dropped. Looked up by reflection once; nothing runs without the mod.
 */
public class IPLivingHorizonCompat {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final boolean LOADED = ModList.get().isLoaded("livinghorizon");

    /** {@code FarPlayerTracker.get().mobs()}, then {@code MobMemory.onLoad(Entity)}; null until looked up. */
    private static @Nullable MethodHandle memory;
    private static @Nullable MethodHandle onLoad;
    private static boolean failed = false;
    private static boolean loggedFirst = false;

    public static void onPlayerChangeDimensionClient(ResourceKey<Level> to) {
        if (!LOADED || failed) {
            return;
        }
        ClientLevel world = ClientWorldLoader.getOptionalWorld(to);
        if (world == null) {
            return;
        }
        try {
            if (onLoad == null) {
                lookUp();
            }
            Object mobs = memory.invoke();
            int count = 0;
            for (Entity entity : world.entitiesForRendering()) {
                onLoad.invoke(mobs, entity);
                count++;
            }
            if (!loggedFirst) {
                loggedFirst = true;
                LOGGER.info("[IPLivingHorizon] told Living Horizon of the {} entities already in {}",
                    count, to.location());
            }
        }
        catch (Throwable e) {
            failed = true;
            LOGGER.warn("[IPLivingHorizon] could not pass the new world's mobs to Living Horizon; its copies of " +
                "mobs may show beside the real ones after a crossing", e);
        }
    }

    private static void lookUp() throws ReflectiveOperationException {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        Class<?> tracker = Class.forName("fr.clixmods.livinghorizon.track.FarPlayerTracker");
        Class<?> mobMemory = Class.forName("fr.clixmods.livinghorizon.track.MobMemory");
        MethodHandle get = lookup.findStatic(tracker, "get", MethodType.methodType(tracker));
        MethodHandle mobs = lookup.findVirtual(tracker, "mobs", MethodType.methodType(mobMemory));
        memory = MethodHandles.filterReturnValue(get, mobs);
        onLoad = lookup.findVirtual(mobMemory, "onLoad", MethodType.methodType(void.class, Entity.class));
    }
}
