/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;

import java.util.Objects;

/**
 * What an entity may or may not go into, as {@link PortalAccessQueryEvent} asks it: a dimension, reached through
 * portals of one kind or through any. A kind, not one portal entity, so the answer can be known ahead of the crossing
 * (for a decision about one portal, listen to {@link PortalCrossingEvent}).
 */
public final class PortalAccessTarget {
    private final ResourceKey<Level> destination;
    @Nullable
    private final String portalTag;
    private final boolean stackSide;
    private final boolean anyPortal;

    private PortalAccessTarget(final ResourceKey<Level> destination, @Nullable final String portalTag, final boolean stackSide,
                               final boolean anyPortal) {
        this.destination = destination;
        this.portalTag = portalTag;
        this.stackSide = stackSide;
        this.anyPortal = anyPortal;
    }

    /** Entering {@code dimension} at all, through whatever portal. */
    public static PortalAccessTarget dimension(final ResourceKey<Level> dimension) {
        return new PortalAccessTarget(Objects.requireNonNull(dimension), null, false, true);
    }

    /**
     * Going through portals like {@code portal}: its destination, its tag, and whether it is a dimension stack side.
     *
     * @throws NullPointerException for a portal that leads nowhere yet ({@code getDestDim()} null)
     */
    public static PortalAccessTarget of(final Portal portal) {
        return kind(portal.getDestDim(), portal.portalTag, portal instanceof VerticalConnectingPortal);
    }

    /** Going through portals into {@code destination} with tag {@code portalTag} (null for none), stack sides or not. */
    public static PortalAccessTarget kind(final ResourceKey<Level> destination, @Nullable final String portalTag,
                                          final boolean stackSide) {
        return new PortalAccessTarget(Objects.requireNonNull(destination), portalTag, stackSide, false);
    }

    /** The dimension gone into. */
    public ResourceKey<Level> destination() {
        return this.destination;
    }

    /**
     * The portal's tag ({@code Portal.portalTag}), null for none or for {@link #dimension} targets. Portals made by a
     * custom portal generation (a datapack's {@code custom_portal_generation}) carry that generation's id here.
     */
    @Nullable
    public String portalTag() {
        return this.portalTag;
    }

    /** Whether the portal is a side of a dimension stack (a floor or ceiling joining two dimensions). */
    public boolean isStackSide() {
        return this.stackSide;
    }

    /** Whether this asks about the dimension through any portal ({@link #dimension}), rather than one kind. */
    public boolean isAnyPortal() {
        return this.anyPortal;
    }

    @Override
    public boolean equals(final Object other) {
        return other instanceof final PortalAccessTarget target && this.stackSide == target.stackSide
                && this.anyPortal == target.anyPortal && this.destination.equals(target.destination)
                && Objects.equals(this.portalTag, target.portalTag);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.destination, this.portalTag, this.stackSide, this.anyPortal);
    }

    @Override
    public String toString() {
        return "PortalAccessTarget[" + this.destination.location() + (this.anyPortal ? ", any portal"
                : (this.portalTag == null ? ", untagged" : ", tag " + this.portalTag) + (this.stackSide ? ", stack side" : ""))
                + "]";
    }
}
