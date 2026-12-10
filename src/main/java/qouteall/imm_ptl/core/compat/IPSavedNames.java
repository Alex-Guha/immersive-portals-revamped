/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.logging.LogUtils;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.IOUtilities;
import org.slf4j.Logger;

/**
 * Names saved under 3.x's mod id. 3.0 renames the mod id from {@code ip_aeronautics} to
 * {@code immersive_portals_revamped} and saves its names under the new one, removing ours; this line reads either and
 * writes ours, removing 3.x's copy, so a world can go back and forth between the latest 2.x and 3.x.
 */
public final class IPSavedNames {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Our mod id, under which we save. */
    public static final String OWN_ID = "ip_aeronautics";
    /** The mod id of 3.x: read where 3.x saved a name under it, never written. */
    public static final String NEXT_ID = "immersive_portals_revamped";

    private IPSavedNames() {
    }

    /**
     * The overworld's saved data under {@code ip_aeronautics_<name>}, else taken over from 3.x's
     * {@code immersive_portals_revamped_<name>}: loaded and marked to be written under our name. 3.x's file goes once
     * ours is written ({@link #dropNextData}, from the data's {@code save}), so a crash before that loses nothing.
     */
    public static <T extends SavedData> T savedData(final MinecraftServer server, final SavedData.Factory<T> factory,
                                                    final String name) {
        final DimensionDataStorage storage = server.overworld().getDataStorage();
        final HolderLookup.Provider registries = server.registryAccess();
        final String ours = OWN_ID + "_" + name;
        final T existing = storage.get(factory, ours);
        if (existing != null) {
            return existing;
        }
        final Path next = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(NEXT_ID + "_" + name + ".dat");
        if (Files.isRegularFile(next)) {
            try {
                final CompoundTag tag = NbtIo.readCompressed(next, NbtAccounter.unlimitedHeap());
                final T taken = factory.deserializer().apply(tag.getCompound("data"), registries);
                storage.set(ours, taken);
                taken.setDirty();
                LOGGER.info("[IPR] took over {} from {}", ours, next.getFileName());
                return taken;
            } catch (final IOException | RuntimeException e) {
                LOGGER.error("[IPR] could not read {}: starting {} empty", next, ours, e);
            }
        }
        return storage.computeIfAbsent(factory, ours);
    }

    /**
     * After saved data was handed over to be written to {@code file} (ours), removes 3.x's copy beside it, if any.
     * NeoForge writes saved data on its IO queue, in order, so the removal is queued behind the write and done only once
     * ours is on disk.
     */
    public static void dropNextData(final File file) {
        final String name = file.getName();
        if (!name.startsWith(OWN_ID + "_")) {
            return;
        }
        final Path next = file.toPath().resolveSibling(NEXT_ID + name.substring(OWN_ID.length()));
        IOUtilities.withIOWorker(() -> {
            if (!file.isFile()) {
                return;
            }
            try {
                if (Files.deleteIfExists(next)) {
                    LOGGER.info("[IPR] removed {}: its data is in {} now", next.getFileName(), name);
                }
            } catch (final IOException e) {
                LOGGER.warn("[IPR] could not remove {}", next, e);
            }
        });
    }

    /**
     * A key in {@code tag} saved under our id or 3.x's ({@code <id><rest>}): 3.x's moves to ours. Returns whether the
     * key is there now.
     */
    public static boolean adoptKey(final CompoundTag tag, final String rest) {
        final String ours = OWN_ID + rest;
        final String next = NEXT_ID + rest;
        if (tag.contains(next)) {
            if (!tag.contains(ours)) {
                tag.put(ours, tag.get(next));
            }
            tag.remove(next);
        }
        return tag.contains(ours);
    }
}
