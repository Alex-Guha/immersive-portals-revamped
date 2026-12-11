/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import org.jetbrains.annotations.Nullable;

/**
 * A frame is about to light into a portal: {@link #cancel} to leave it unlit (the fire, or whatever lit it, stays as in an
 * unfinished frame). Posted on the NeoForge bus, server side, once the frame has matched and before anything in the
 * world changes, for portals Immersive Portals generates: nether portals, and datapack portal generations (item use,
 * thrown items, ...). Not for {@code /portal} commands, the wand, or portals other mods make through code.
 */
public final class PortalCreationEvent extends Event implements ICancellableEvent {
    private final ServerLevel level;
    private final BlockPos pos;
    @Nullable
    private final Entity igniter;
    @Nullable
    private final ServerPlayer player;
    @Nullable
    private final ResourceLocation generation;
    private final ResourceKey<Level> destination;
    @Nullable
    private Component message;

    /** Posted by us; mods listen to it and never post it. */
    public PortalCreationEvent(final ServerLevel level, final BlockPos pos, @Nullable final Entity igniter, @Nullable final ServerPlayer player,
                               @Nullable final ResourceLocation generation, final ResourceKey<Level> destination) {
        this.level = level;
        this.pos = pos;
        this.igniter = igniter;
        this.player = player;
        this.generation = generation;
        this.destination = destination;
    }

    public ServerLevel level() {
        return this.level;
    }

    /** The middle of the frame's opening. */
    public BlockPos pos() {
        return this.pos;
    }

    /** What lit it, when known: a player with flint and steel, a thrown item, ...; null for fire spread or a dispenser. */
    @Nullable
    public Entity igniter() {
        return this.igniter;
    }

    /**
     * The player to judge it by: the igniter when that is a player (or a player's thrown item), otherwise the nearest
     * player in survival or adventure within 16 blocks of the frame; null when none, so only world-wide conditions count.
     */
    @Nullable
    public ServerPlayer player() {
        return this.player;
    }

    /** The portal generation's id ({@code imm_ptl:intrinsic_nether_portal} for nether portals), null for one without. */
    @Nullable
    public ResourceLocation generation() {
        return this.generation;
    }

    /** Where the portal would lead. */
    public ResourceKey<Level> destination() {
        return this.destination;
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
