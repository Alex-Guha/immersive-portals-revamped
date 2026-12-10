/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.Event;
import org.jetbrains.annotations.Nullable;

/**
 * Is {@link #target()} closed for {@link #entity()} right now? Posted on the NeoForge bus, server side, ahead of time
 * and often: for each online player about once a second (and on login, dimension change, an advancement, or
 * {@link IPPortalAccessAPI#refresh}), for every dimension and for each kind of portal near them, and again before every
 * crossing. A player's client learns the answer, so it draws a closed portal as an empty frame and walks the player
 * through it, with no crossing predicted and undone.
 * <p>
 * Listeners must be cheap and have no side effects: answer from state you already have. A decision with side effects
 * (counting crossings, a fee) belongs in {@link PortalCrossingEvent}.
 */
public final class PortalAccessQueryEvent extends Event {
    private final Entity entity;
    private final PortalAccessTarget target;
    @Nullable
    private Component message;
    private boolean closed;

    /** Posted by us; mods listen to it and never post it. */
    public PortalAccessQueryEvent(final Entity entity, final PortalAccessTarget target) {
        this.entity = entity;
        this.target = target;
    }

    public Entity entity() {
        return this.entity;
    }

    public PortalAccessTarget target() {
        return this.target;
    }

    /**
     * Closes the target for the entity. {@code message} is shown to a player who walks into such a portal, on the action
     * bar; null for our generic one. The first message set stands.
     */
    public void close(@Nullable final Component message) {
        if (!this.closed) {
            this.closed = true;
            this.message = message;
        }
    }

    public boolean isClosed() {
        return this.closed;
    }

    @Nullable
    public Component message() {
        return this.message;
    }
}
