/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.access;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Set;
import java.util.TreeSet;
import qouteall.imm_ptl.core.compat.IPRevampedIds;

/** World flags for access rules ({@code /immersive_portals_revamped access flag}), saved with the overworld. */
final class IPAccessFlags extends SavedData {
    private static final String NAME = IPRevampedIds.MOD_ID + "_access_flags";
    private final Set<String> flags = new TreeSet<>();

    static IPAccessFlags get(final MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(IPAccessFlags::new, IPAccessFlags::load), NAME);
    }

    private static IPAccessFlags load(final CompoundTag tag, final HolderLookup.Provider registries) {
        final IPAccessFlags flags = new IPAccessFlags();
        for (final Tag element : tag.getList("flags", Tag.TAG_STRING)) {
            flags.flags.add(element.getAsString());
        }
        return flags;
    }

    @Override
    public CompoundTag save(final CompoundTag tag, final HolderLookup.Provider registries) {
        final ListTag list = new ListTag();
        for (final String flag : this.flags) {
            list.add(StringTag.valueOf(flag));
        }
        tag.put("flags", list);
        return tag;
    }

    boolean isSet(final String name) {
        return this.flags.contains(name);
    }

    /** @return whether it changed */
    boolean set(final String name, final boolean on) {
        final boolean changed = on ? this.flags.add(name) : this.flags.remove(name);
        if (changed) {
            this.setDirty();
        }
        return changed;
    }

    Set<String> all() {
        return Set.copyOf(this.flags);
    }
}
