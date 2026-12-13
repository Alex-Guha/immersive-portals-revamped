/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import net.minecraft.core.HolderLookup;
import net.minecraft.world.level.saveddata.SavedData;

import java.io.File;

/** Saved data under our mod id ({@link IPRevampedIds#savedData}), which may have taken over 2.x's file. */
public abstract class IPRevampedSavedData extends SavedData {
    /** Writes the file, then removes 2.x's copy of it, if any ({@link IPRevampedIds#dropOldData}). */
    @Override
    public void save(final File file, final HolderLookup.Provider registries) {
        super.save(file, registries);
        IPRevampedIds.dropOldData(file);
    }
}
