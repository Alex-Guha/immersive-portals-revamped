/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.IPPortalLinks;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.UUID;

/**
 * Links between blocks through a portal, for blocks that keep a position of another block (a chain's other wheel, a
 * target, a paired block): the far block is kept as a {@link PortalTarget} (the portal, the far dimension, the far
 * position), resolved when needed, and {@link #unfold}ed into the near block's own frame for the geometry a mod already
 * does in one level (lengths, angles, limits) as if the portal were not there. Server and client.
 * <p>
 * A block's frame is the plot of the ship it is on (Sable), or the world. A portal mounted on a ship carries its side
 * with that ship: a link holds between a block riding with one side of the portal and a block riding with the other
 * (both fixed, a ship and the fixed side, two ships), whose places stay put relative to each other through the portal
 * however the ships fly. Between a block on a ship and a portal fixed in the world (or the other way round) there is
 * no lasting link: {@link #between} says so.
 */
public final class IPPortalLinkAPI {
    private IPPortalLinkAPI() {
    }

    /**
     * A block through a portal: what a block keeps of a link to it. Save it with {@link #save} and {@link #load}.
     *
     * @param portal    the portal's UUID (a portal entity or a global portal in the near block's level)
     * @param dimension the level past the portal
     * @param pos       the far block
     */
    public record PortalTarget(UUID portal, ResourceKey<Level> dimension, BlockPos pos) {
        public CompoundTag save() {
            final CompoundTag tag = new CompoundTag();
            tag.putUUID("portal", this.portal);
            tag.putString("dimension", this.dimension.location().toString());
            tag.put("pos", NbtUtils.writeBlockPos(this.pos));
            return tag;
        }

        /** @return the target saved in {@code tag}, or null when it is not one */
        @Nullable
        public static PortalTarget load(final CompoundTag tag) {
            final ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("dimension"));
            if (!tag.hasUUID("portal") || dimension == null) {
                return null;
            }
            return NbtUtils.readBlockPos(tag, "pos").map(pos -> new PortalTarget(tag.getUUID("portal"),
                    ResourceKey.create(Registries.DIMENSION, dimension), pos)).orElse(null);
        }
    }

    /**
     * A {@link PortalTarget} found. A record mods read and never construct.
     *
     * @param level  the far level
     * @param pos    the far block
     * @param portal the portal between
     * @param map    from the near block's frame to the far block's ({@link #between})
     */
    public record Resolved(Level level, BlockPos pos, Portal portal, PortalMap map) {
    }

    /**
     * @return {@code target} resolved from {@code near} in {@code level} (the level its portal is in), or null when it
     * cannot be now: the portal is gone or leads elsewhere, either block no longer rides with its side of the portal
     * ({@link #between}), or the far block is not loaded (on a client: its level not loaded here). A link whose portal is
     * gone or leads elsewhere is broken; one whose far side is not loaded is only waiting
     */
    @Nullable
    public static Resolved resolve(final Level level, final BlockPos near, final PortalTarget target) {
        return IPPortalLinks.resolve(level, near, target);
    }

    /**
     * @return {@code portal}'s map from {@code near}'s frame (in {@code nearLevel}, the portal's level) to {@code far}'s
     * (in {@code farLevel}, where it leads), or null when there is no lasting link through it: it leads elsewhere, either
     * block does not ride with its side of the portal (a block on a ship with a portal fixed in the world, or the other
     * way round), or a ship side's place on its ship is not known yet
     */
    @Nullable
    public static PortalMap between(final Level nearLevel, final BlockPos near, final Portal portal, final Level farLevel, final BlockPos far) {
        final IPPortalLinks.Framed framed = IPPortalLinks.between(nearLevel, near, portal, farLevel, far);
        return framed == null ? null : framed.map();
    }

    /**
     * @return whether {@code map} takes blocks onto blocks keeping their orientation (unscaled, not turned, on the block
     * grid): then a far block {@link #unfold}s onto a block position, and a mod's block-grid geometry holds through it
     */
    public static boolean mapsBlocks(final PortalMap map) {
        return IPPortalLinks.mapsBlocks(map);
    }

    /** @return the far block {@code far} seen back through {@code map} ({@link #between}), in the near block's frame */
    public static BlockPos unfold(final PortalMap map, final BlockPos far) {
        return IPPortalLinks.unfold(map, far);
    }
}
