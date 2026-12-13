/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * An entity is about to go through {@link #portal()}: {@link #cancel} to keep it on this side. Posted on the NeoForge bus, server
 * side, once per crossing, after {@link PortalAccessQueryEvent} found it open and before NeoForge's
 * {@code EntityTravelToDimensionEvent} (which we post too, for crossings into another dimension). Also for portals within
 * one dimension, which NeoForge's event cannot express.
 * <p>
 * Side effects are fine here. But a refusal here is known only at the crossing: a player's client has already started
 * through, and is put back once (then the portal stays closed for them until they have been out of it for two
 * seconds). A rule that can be known ahead belongs in {@link PortalAccessQueryEvent}, which spares players that.
 * <p>
 * Not posted ahead of a vehicle's move (a Create train stopping in front of a portal, an elevator refusing a call), nor
 * for a player sitting down on a seat in another dimension: those ask {@link PortalAccessQueryEvent} and NeoForge's
 * event only. A train's rider is asked at the crossing itself ({@link Kind#TRAIN_RIDER}), a ship's riders as the ship
 * is about to reach the portal ({@link Kind#SHIP_RIDER}).
 */
public final class PortalCrossingEvent extends Event implements ICancellableEvent {
    /** What is crossing. More kinds may come in later versions. */
    public enum Kind {
        /** A player, on foot or riding something that crosses with them. */
        PLAYER,
        /** Any other entity, a dimension stack's planes included. */
        ENTITY,
        /** A player carried by a Create train, at their carriage's crossing. */
        TRAIN_RIDER,
        /**
         * A player aboard a ship (seated, or standing on it), when the ship is about to start through the portal: a
         * cancel keeps the whole ship on this side, flying on through the frame.
         */
        SHIP_RIDER
    }

    private final Entity entity;
    private final Portal portal;
    private final Kind kind;
    @Nullable
    private Component message;

    /** Posted by us; mods listen to it and never post it. */
    public PortalCrossingEvent(final Entity entity, final Portal portal, final Kind kind) {
        this.entity = entity;
        this.portal = portal;
        this.kind = kind;
    }

    public Entity entity() {
        return this.entity;
    }

    public Portal portal() {
        return this.portal;
    }

    public Kind kind() {
        return this.kind;
    }

    /**
     * Refuses, telling the player {@code message} on the action bar (null: our generic message). The first refusal's
     * message stands; {@code setCanceled(true)} refuses with our generic message.
     */
    public void cancel(@Nullable final Component message) {
        if (!this.isCanceled()) {
            this.setCanceled(true);
            this.message = message;
        }
    }

    /** The message of the refusal; null for our generic one, or when not refused. */
    @Nullable
    public Component message() {
        return this.isCanceled() ? this.message : null;
    }
}
