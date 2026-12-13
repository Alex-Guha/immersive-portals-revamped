/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import qouteall.imm_ptl.core.compat.sable_straddle.IPPortalIsometry;
import qouteall.imm_ptl.core.compat.sable_straddle.IPPortalSimilarity;
import qouteall.imm_ptl.core.portal.Mirror;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * The map of a portal from one space into another, scale included: {@code p -> dest + k R (p - origin)}, as Immersive
 * Portals' {@code Portal.transformPoint} (k is the portal's scale, 1 for most portals). Immutable.
 * <p>
 * Vectors come in two kinds, and every method says which: a {@linkplain #mapDirection direction} (a normal, an axis, a
 * look vector, an angular velocity) is turned by R only; a {@linkplain #mapDisplacement displacement} (the difference of
 * two points, a linear velocity) is also scaled by k. Using one for the other is right only at k = 1, so a mod tested on
 * unscaled portals alone would not notice.
 * <p>
 * To save a map, save {@link #origin()}, {@link #dest()}, {@link #rotation()} and {@link #scale()}, and rebuild it with
 * {@link #of}.
 */
public final class PortalMap {
    /** The map that leaves everything where it is. */
    public static final PortalMap IDENTITY = new PortalMap(IPPortalSimilarity.IDENTITY);

    private final IPPortalSimilarity map;

    private PortalMap(final IPPortalSimilarity map) {
        this.map = map;
    }

    /**
     * @param origin   a point of the source space
     * @param dest     where {@code origin} goes
     * @param rotation the turn from the source space into the destination (copied; normalised)
     * @param scale    how many times larger things are in the destination; positive
     */
    public static PortalMap of(final Vec3 origin, final Vec3 dest, final Quaterniondc rotation, final double scale) {
        if (!(scale > 0.0) || Double.isInfinite(scale)) {
            throw new IllegalArgumentException("a portal map's scale must be positive and finite: " + scale);
        }
        return new PortalMap(new IPPortalSimilarity(new IPPortalIsometry(origin, dest,
                new Quaterniond(rotation).normalize()), scale));
    }

    /**
     * The map of {@code portal}, what Immersive Portals' {@code Portal.transformPoint} does: from the portal's side into
     * its destination, scale included.
     *
     * @throws IllegalArgumentException for a mirror (Immersive Portals' {@code Mirror}): a reflection is no turn
     */
    public static PortalMap of(final Portal portal) {
        if (portal instanceof Mirror) {
            throw new IllegalArgumentException("a mirror's reflection is no portal map: " + portal);
        }
        return new PortalMap(IPPortalSimilarity.of(portal));
    }

    /** A point of the source space; {@link #dest()} is where it goes. */
    public Vec3 origin() {
        return this.map.origin();
    }

    /** Where {@link #origin()} goes. */
    public Vec3 dest() {
        return this.map.dest();
    }

    /** The turn R from the source space into the destination, unit length. */
    public Quaterniondc rotation() {
        return new Quaterniond(this.map.rotation());
    }

    /** k: how many times larger things are in the destination (1 for most portals). */
    public double scale() {
        return this.map.scale();
    }

    /** Whether the scale is other than 1. */
    public boolean isScaled() {
        return this.map.isScaled();
    }

    /** A point of the source space in the destination: {@code dest + k R (p - origin)}. */
    public Vec3 mapPoint(final Vec3 point) {
        return this.map.mapPoint(point);
    }

    /** A displacement (a difference of points, a linear velocity) in the destination: {@code k R v}. */
    public Vec3 mapDisplacement(final Vec3 displacement) {
        return this.map.mapDisplacement(displacement);
    }

    /** A direction (a normal, an axis, a look vector, an angular velocity) in the destination: {@code R v}. */
    public Vec3 mapDirection(final Vec3 direction) {
        return this.map.mapDirection(direction);
    }

    /** A length in the destination: {@code k l}. */
    public double mapLength(final double length) {
        return this.map.mapLength(length);
    }

    /** An orientation of the source space in the destination: {@code R q}. */
    public Quaterniond mapOrientation(final Quaterniondc orientation) {
        return this.map.mapOrientation(orientation);
    }

    /**
     * A Sable pose in the destination: position mapped, orientation turned, scale times k. The pose returned maps a
     * ship's plot points to where this map takes the world points {@code pose} gives them.
     */
    public Pose3d mapPose(final Pose3dc pose) {
        return this.map.mapPose(pose);
    }

    /** The point of the source space that {@link #mapPoint} takes to {@code point}. */
    public Vec3 unmapPoint(final Vec3 point) {
        return this.map.unmapPoint(point);
    }

    /** The displacement of the source space that {@link #mapDisplacement} takes to {@code displacement}. */
    public Vec3 unmapDisplacement(final Vec3 displacement) {
        return this.map.unmapDisplacement(displacement);
    }

    /** The direction of the source space that {@link #mapDirection} takes to {@code direction}. */
    public Vec3 unmapDirection(final Vec3 direction) {
        return this.map.unmapDirection(direction);
    }

    /** The pose of the source space that {@link #mapPose} takes to {@code pose}. */
    public Pose3d unmapPose(final Pose3dc pose) {
        return this.map.unmapPose(pose);
    }

    /** The map back from the destination into the source space. */
    public PortalMap inverse() {
        return new PortalMap(this.map.inverse());
    }

    /** The map {@code p -> next.mapPoint(this.mapPoint(p))}: this one, then {@code next}. */
    public PortalMap then(final PortalMap next) {
        return new PortalMap(this.map.then(next.map));
    }

    /** Whether this map and {@code other} take every point and direction to the same place, within rounding. */
    public boolean sameAs(final PortalMap other) {
        return this.map.sameAs(other.map);
    }

    @Override
    public boolean equals(final Object other) {
        return other instanceof final PortalMap map && this.map.equals(map.map);
    }

    @Override
    public int hashCode() {
        return this.map.hashCode();
    }

    @Override
    public String toString() {
        return "PortalMap[origin=" + this.origin() + ", dest=" + this.dest() + ", rotation=" + this.map.rotation()
                + ", scale=" + this.scale() + "]";
    }

    /** For our own code: wraps an internal map. Not part of the API. */
    static PortalMap wrap(final IPPortalSimilarity map) {
        return new PortalMap(map);
    }
}
