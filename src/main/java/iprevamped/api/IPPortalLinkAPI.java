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
     * @param map    the portal's map, from the near side to the far one
     */
    public record Resolved(Level level, BlockPos pos, Portal portal, PortalMap map) {
    }

    /**
     * @return {@code target} resolved from {@code level} (the level its portal is in), or null when it cannot be now:
     * the portal is gone or leads elsewhere, or the far block is not loaded (on a client: its level not loaded here). A
     * link whose portal is gone or leads elsewhere is broken; one whose far side is not loaded is only waiting
     */
    @Nullable
    public static Resolved resolve(final Level level, final PortalTarget target) {
        return IPPortalLinks.resolve(level, target);
    }

    /**
     * @return whether {@code portal} maps blocks onto blocks keeping their orientation (unscaled, not turned, on the
     * block grid): then a far block {@link #unfold}s onto a block position, and a mod's block-grid geometry holds through it
     */
    public static boolean mapsBlocks(final Portal portal) {
        return IPPortalLinks.mapsBlocks(portal);
    }

    /** @return the far block {@code far} seen back through {@code portal}, in the portal's own level */
    public static BlockPos unfold(final Portal portal, final BlockPos far) {
        return IPPortalLinks.unfold(portal, far);
    }
}
