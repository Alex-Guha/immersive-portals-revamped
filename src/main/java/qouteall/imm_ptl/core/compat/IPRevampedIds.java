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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.IOUtilities;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Our mod id, and the one it replaced. Up to 2.x the mod id was {@code ip_aeronautics}; 3.0 is
 * {@code immersive_portals_revamped}. Saved names 2.x wrote are read under either id and written under ours, the old
 * copy removed, so a world can go back and forth between the latest 2.x and 3.x (which read each other's names).
 * Commands and {@code -D} switches take our id only.
 */
public final class IPRevampedIds {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String MOD_ID = "immersive_portals_revamped";
    /** The mod id up to 2.x: read where 2.x saved a name under it, never written. */
    public static final String OLD_ID = "ip_aeronautics";

    private IPRevampedIds() {
    }

    public static ResourceLocation id(final String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }

    /** {@code -Dimmersive_portals_revamped.<name>}; null when not set. */
    @Nullable
    public static String property(final String name) {
        return System.getProperty(MOD_ID + "." + name);
    }

    public static String property(final String name, final String fallback) {
        final String value = property(name);
        return value != null ? value : fallback;
    }

    /** A switch on when set to {@code true}, as {@link Boolean#getBoolean}. */
    public static boolean flag(final String name) {
        return Boolean.parseBoolean(property(name));
    }

    /**
     * The overworld's saved data under {@code immersive_portals_revamped_<name>}, else taken over from 2.x's
     * {@code ip_aeronautics_<name>}: loaded and marked to be written under our name. The old file goes once ours is
     * written ({@link #dropOldData}, from the data's {@code save}), so a crash before that loses nothing.
     */
    public static <T extends SavedData> T savedData(final MinecraftServer server, final SavedData.Factory<T> factory,
                                                    final String name) {
        final DimensionDataStorage storage = server.overworld().getDataStorage();
        final HolderLookup.Provider registries = server.registryAccess();
        final String ours = MOD_ID + "_" + name;
        final T existing = storage.get(factory, ours);
        if (existing != null) {
            return existing;
        }
        final Path old = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(OLD_ID + "_" + name + ".dat");
        if (Files.isRegularFile(old)) {
            try {
                final CompoundTag tag = NbtIo.readCompressed(old, NbtAccounter.unlimitedHeap());
                final T taken = factory.deserializer().apply(tag.getCompound("data"), registries);
                storage.set(ours, taken);
                taken.setDirty();
                LOGGER.info("[IPR] took over {} from {}", ours, old.getFileName());
                return taken;
            } catch (final IOException | RuntimeException e) {
                LOGGER.error("[IPR] could not read {}: starting {} empty", old, ours, e);
            }
        }
        return storage.computeIfAbsent(factory, ours);
    }

    /**
     * After saved data was handed over to be written to {@code file} (ours), removes 2.x's copy beside it, if any. NeoForge
     * writes saved data on its IO queue, in order, so the removal is queued behind the write and done only once ours is
     * on disk.
     */
    public static void dropOldData(final File file) {
        final String name = file.getName();
        if (!name.startsWith(MOD_ID + "_")) {
            return;
        }
        final Path old = file.toPath().resolveSibling(OLD_ID + name.substring(MOD_ID.length()));
        IOUtilities.withIOWorker(() -> {
            if (!file.isFile()) {
                return;
            }
            try {
                if (Files.deleteIfExists(old)) {
                    LOGGER.info("[IPR] removed {}: its data is in {} now", old.getFileName(), name);
                }
            } catch (final IOException e) {
                LOGGER.warn("[IPR] could not remove {}", old, e);
            }
        });
    }

    /**
     * A key in {@code tag} saved under our id or the old one ({@code <id><rest>}): the old one moves to ours. Returns
     * whether the key is there now.
     */
    public static boolean adoptKey(final CompoundTag tag, final String rest) {
        final String ours = MOD_ID + rest;
        final String old = OLD_ID + rest;
        if (tag.contains(old)) {
            if (!tag.contains(ours)) {
                tag.put(ours, tag.get(old));
            }
            tag.remove(old);
        }
        return tag.contains(ours);
    }
}
