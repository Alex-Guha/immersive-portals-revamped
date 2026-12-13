/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import com.simibubi.create.AllTags.AllItemTags;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorShape;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The far wheel's strand of a chain through a portal, on this side of the plane (IPCreateChainPortalStrands draws it),
 * as a pick shape of this wheel's own connection: the wrench takes the chain off from whichever strand it is put on, and
 * an item that rides chains rides off this piece on the far wheel's strand (its positions are along that strand, from
 * the plane on; `MixinChainConveyorRidingHandler_Portals` starts the ride there). Frogports and packages pick the strand
 * of the wheel on this side only, whose positions along the chain they know.
 */
public final class IPChainFarStrandShape extends ChainConveyorShape.ChainConveyorOBB {
    /** The far wheel and its strand (its world, position, connection), and how far along that strand the plane is. */
    public final ResourceKey<Level> farDimension;
    public final BlockPos farWheel;
    public final BlockPos farConnection;
    private final float farStart;
    private final double length;
    private final Vec3 start;
    private final BlockPos nearConnection;

    public IPChainFarStrandShape(final BlockPos connection, final Vec3 start, final Vec3 end, final ResourceKey<Level> farDimension,
                                 final BlockPos farWheel, final BlockPos farConnection, final float farStart) {
        super(connection, start, end);
        this.farDimension = farDimension;
        this.farWheel = farWheel.immutable();
        this.farConnection = farConnection.immutable();
        this.farStart = farStart;
        this.length = start.distanceTo(end);
        this.start = start;
        this.nearConnection = connection.immutable();
    }

    @Override
    @Nullable
    public Vec3 intersect(final Vec3 from, final Vec3 to) {
        final LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !player.isHolding(AllItemTags.CHAIN_RIDEABLE::matches)) {
            return null;
        }
        return super.intersect(from, to);
    }

    /** This wheel's connection the piece stands for. */
    public BlockPos connection() {
        return this.nearConnection;
    }

    /** Along the far wheel's strand. */
    @Override
    public float getChainPosition(final Vec3 intersection) {
        return this.farStart + (float) Math.min(this.length, intersection.distanceTo(this.start));
    }

    @Override
    public Vec3 getVec(final BlockPos anchor, final float position) {
        return super.getVec(anchor, position - this.farStart);
    }
}
