/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.neoforged.bus.api.Event;

/**
 * Posted on NeoForge's event bus around each portal view, on the client's render thread: {@link Begin} before the far
 * world is drawn for it, {@link End} after, nested as views are (a view inside a view begins and ends within its outer
 * one). Not posted for the player's own view. A listener that throws is logged once.
 */
public abstract class PortalViewEvent extends Event {
    private final IPPortalRenderAPI.View view;

    protected PortalViewEvent(final IPPortalRenderAPI.View view) {
        this.view = view;
    }

    /** The view beginning or ending; {@link IPPortalRenderAPI#currentView} gives the same one during it. */
    public IPPortalRenderAPI.View view() {
        return this.view;
    }

    /** Before the far world is drawn for this view: set up per-view state here. */
    public static final class Begin extends PortalViewEvent {
        public Begin(final IPPortalRenderAPI.View view) {
            super(view);
        }
    }

    /** After the far world is drawn for this view: restore what {@link Begin} changed. */
    public static final class End extends PortalViewEvent {
        public End(final IPPortalRenderAPI.View view) {
            super(view);
        }
    }
}
