/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.neoforged.fml.ModList;

/** Not part of the API: whether Sable is installed, for the calls a mod may make without it. */
final class SableCheck {
    /** Without Sable no ship exists: those calls answer as for a world with no ships. */
    static final boolean LOADED = ModList.get().isLoaded("sable");

    private SableCheck() {
    }
}
