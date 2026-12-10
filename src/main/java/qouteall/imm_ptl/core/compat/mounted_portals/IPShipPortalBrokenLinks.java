/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mounted_portals;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.NotNull;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import qouteall.imm_ptl.core.compat.IPRevampedIds;

/**
 * Portals of shattered clusters that could not break with the rest: not loaded, or on a ship that is not. They finish
 * when they can ({@link IPShipPortalAnchors}, end of the server tick). Saved, so a restart in between loses nothing.
 */
final class IPShipPortalBrokenLinks extends SavedData {
    private final Set<UUID> portals = new HashSet<>();

    static IPShipPortalBrokenLinks of(final MinecraftServer server) {
        return IPRevampedIds.savedData(server,
                new SavedData.Factory<>(IPShipPortalBrokenLinks::new, IPShipPortalBrokenLinks::load, null), "broken_links");
    }

    private static IPShipPortalBrokenLinks load(final CompoundTag tag, final HolderLookup.Provider registries) {
        final IPShipPortalBrokenLinks links = new IPShipPortalBrokenLinks();
        for (final Tag portal : tag.getList("portals", Tag.TAG_INT_ARRAY)) {
            links.portals.add(NbtUtils.loadUUID(portal));
        }
        return links;
    }

    /** Writes the file, then removes 2.x's copy of it, if any ({@link IPRevampedIds#savedData}). */
    @Override
    public void save(final java.io.File file, final HolderLookup.Provider registries) {
        super.save(file, registries);
        IPRevampedIds.dropOldData(file);
    }

    @Override
    public @NotNull CompoundTag save(final CompoundTag tag, final HolderLookup.Provider registries) {
        final ListTag list = new ListTag();
        for (final UUID portal : this.portals) {
            list.add(NbtUtils.createUUID(portal));
        }
        tag.put("portals", list);
        return tag;
    }

    boolean isEmpty() {
        return this.portals.isEmpty();
    }

    boolean contains(final UUID portal) {
        return this.portals.contains(portal);
    }

    List<UUID> portals() {
        return List.copyOf(this.portals);
    }

    void add(final UUID portal) {
        if (this.portals.add(portal)) {
            this.setDirty();
        }
    }

    void remove(final UUID portal) {
        if (this.portals.remove(portal)) {
            this.setDirty();
        }
    }
}
