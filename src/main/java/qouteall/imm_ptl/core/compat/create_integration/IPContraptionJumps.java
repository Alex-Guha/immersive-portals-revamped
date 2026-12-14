/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/**
 * Create's entity collision ({@code ContraptionCollider.collideEntities}) takes a contraption's step this tick (its
 * position minus its previous one) as its motion, and scans every block position in the entity's box stretched by that
 * motion and widened by the box's aspect ratio. A contraption that jumps instead of moving (a train carriage's copy that
 * Create places at the other end of its own level, a world position against a ship's plot 20 million blocks away) makes
 * that box billions of positions: vanilla's {@code BlockPos.betweenClosed} counts them in an {@code int}, so the scan
 * runs for an arbitrary count up to about four billion and the game freezes for up to about half a minute. A step longer
 * than any contraption moves in a tick is a jump: it counts as no motion for the collision.
 */
public final class IPContraptionJumps {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** Blocks per tick, 320 m/s: faster than any train, elevator or ship carries a contraption. */
    private static final double MAX_STEP = 16;
    private static final int MAX_LINES = 100;
    private static int lines;

    private IPContraptionJumps() {
    }

    public static Vec3 collisionMotion(final AbstractContraptionEntity contraption, final Vec3 motion) {
        if (motion.lengthSqr() <= MAX_STEP * MAX_STEP) {
            return motion;
        }
        if (lines >= MAX_LINES) {
            return Vec3.ZERO;
        }
        lines++;
        LOGGER.info("[IPContraptionJump] {} {} in {} ({}) jumped {} blocks in a tick, from {} to {}{}: no entity collision this tick{}{}",
            contraption.level().isClientSide() ? "client" : "server",
            contraption.getClass().getSimpleName() + " " + contraption.getId(),
            contraption.level().dimension().location(),
            IPElevatorFrames.isOnShip(contraption) ? "in a ship's plot" : "in the world",
            Math.round(motion.length()), contraption.getPrevPositionVec(), contraption.position(),
            contraption.position().subtract(contraption.getPrevPositionVec()).lengthSqr() > MAX_STEP * MAX_STEP
                ? "" : " (the step is short in the contraption's own frame, long in the world's)",
            describeCarriage(contraption), lines == MAX_LINES ? " (the last line about jumps this session)" : "");
        return Vec3.ZERO;
    }

    private static String describeCarriage(final AbstractContraptionEntity contraption) {
        if (!(contraption instanceof CarriageContraptionEntity copy)) {
            return "";
        }
        try {
            final Carriage carriage = copy.getCarriage();
            if (carriage == null) {
                return "; carriage " + copy.carriageIndex + " of train " + copy.trainId + " not bound";
            }
            return "; carriage " + copy.carriageIndex + " of " + carriage.train.name.getString()
                + ", leading bogey " + describeBogey(carriage.leadingBogey())
                + ", trailing bogey " + describeBogey(carriage.trailingBogey())
                + ", records: " + IPCreateTrainSides.describeRecords(carriage);
        } catch (final RuntimeException e) {
            return "; carriage not described: " + e;
        }
    }

    private static String describeBogey(final CarriageBogey bogey) {
        if (bogey == null) {
            return "none";
        }
        final var dimension = bogey.getDimension();
        return (dimension == null ? "split between levels" : "in " + dimension.location())
            + (dimension == null ? "" : " at " + bogey.getAnchorPosition());
    }
}
