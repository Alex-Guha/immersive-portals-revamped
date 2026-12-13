/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Posts the events of {@code iprevamped.api} for other mods. The API promises that a listener that throws is caught and
 * logged once: here, once per event type, and the event is then answered as if no listener had run (each caller's
 * default), never with what the listeners before the one that threw had said.
 */
public final class IPModEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<Class<?>> THREW = ConcurrentHashMap.newKeySet();

    private IPModEvents() {
    }

    /** @return {@code event} after the listeners, or null when one threw (answer as if none had run) */
    @Nullable
    public static <E extends Event> E post(final E event) {
        try {
            return NeoForge.EVENT_BUS.post(event);
        } catch (final RuntimeException e) {
            if (THREW.add(event.getClass())) {
                LOGGER.error("[IPR] a mod's {} listener threw (logged once): answered as if no listener had run",
                        event.getClass().getSimpleName(), e);
            }
            return null;
        }
    }
}
