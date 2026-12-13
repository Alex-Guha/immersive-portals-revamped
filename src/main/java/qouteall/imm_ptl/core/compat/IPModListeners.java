/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.Set;
import java.util.function.Consumer;

/**
 * Calls the listeners other mods register through {@code iprevamped.api}. The API promises that a listener that throws
 * is caught and logged once: the others still run, and it is called again the next time.
 */
public final class IPModListeners {
    private static final Logger LOGGER = LogUtils.getLogger();

    private IPModListeners() {
    }

    /**
     * Calls {@code call} on every one of {@code listeners}. One that throws is logged the first time, as "a mod's
     * {@code what} threw", and remembered in {@code threw}.
     */
    public static <L> void callEach(final Iterable<L> listeners, final Set<L> threw, final String what, final Consumer<L> call) {
        for (final L listener : listeners) {
            try {
                call.accept(listener);
            } catch (final RuntimeException e) {
                if (threw.add(listener)) {
                    LOGGER.error("[IPShipPortal] a mod's {} threw (logged once): {}", what, listener, e);
                }
            }
        }
    }
}
