/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.render;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * Whether a dimension stack's floor lies under solid ground, so that nothing past the loaded terrain can show it.
 * <p>
 * Past the render distance only LODs stand in front of a floor, and where they are missing (DH still generating, or a
 * gap at their edge) the floor showed the dimension below through what is ground in the real world: the overworld's
 * floor drew the nether's fog from the edge of the terrain to the horizon. A floor under void (the Aether, the End) is
 * worth drawing that far: it is the view down to the dimension below. The loaded chunks tell the two apart: the
 * bottom layers of the columns around the camera are solid (bedrock, or the stack's replacement for it) or empty.
 */
public final class IPStackFloorCover {
    /** The bottom layers looked at in each column. */
    private static final int LAYERS = 5;
    /** Columns looked at, one per chunk, in a square of this many chunks each way around the camera's. */
    private static final int RADIUS_CHUNKS = 8;
    /** At least this share of the loaded columns solid: the floor is under ground. */
    private static final double SOLID_SHARE = 0.75;
    private static final long RECHECK_NANOS = 1_000_000_000L;

    private static ResourceKey<Level> checkedDimension = null;
    private static int checkedFloorY = Integer.MIN_VALUE;
    private static long checkedAt = 0;
    private static boolean covered = false;
    private static ResourceKey<Level> lastLogged = null;
    private static int lastLoaded = 0;
    private static int lastSolid = 0;
    private static final Logger LOGGER = LogUtils.getLogger();

    private IPStackFloorCover() {
    }

    /** Whether {@code portal} is a floor seen from above whose dimension has solid ground over it. */
    public static boolean isUnderGround(Portal portal) {
        if (portal.getNormal().y < 0.5) {
            return false;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || level != portal.level()) {
            return false;
        }
        int floorY = (int) Math.round(portal.getOriginPos().y);
        long now = System.nanoTime();
        if (level.dimension() != checkedDimension || floorY != checkedFloorY || now - checkedAt > RECHECK_NANOS) {
            checkedDimension = level.dimension();
            checkedFloorY = floorY;
            checkedAt = now;
            boolean wasCovered = covered;
            covered = sample(level, floorY);
            if (covered != wasCovered || lastLogged != level.dimension()) {
                lastLogged = level.dimension();
                LOGGER.info("[IPStackFloorCover] {} floor at y {}: {} of {} loaded columns solid in the bottom {} layers, {}",
                    level.dimension().location(), floorY, lastSolid, lastLoaded, LAYERS,
                    covered ? "under ground (drawn to the render distance)" : "under void (drawn to the draw distance)");
            }
        }
        return covered;
    }

    private static boolean sample(ClientLevel level, int floorY) {
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        int centerX = SectionPos.blockToSectionCoord(camera.x);
        int centerZ = SectionPos.blockToSectionCoord(camera.z);
        int loaded = 0;
        int solid = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int cx = centerX - RADIUS_CHUNKS; cx <= centerX + RADIUS_CHUNKS; cx++) {
            for (int cz = centerZ - RADIUS_CHUNKS; cz <= centerZ + RADIUS_CHUNKS; cz++) {
                if (!level.getChunkSource().hasChunk(cx, cz)) {
                    continue;
                }
                loaded++;
                int x = SectionPos.sectionToBlockCoord(cx, 8);
                int z = SectionPos.sectionToBlockCoord(cz, 8);
                for (int y = floorY; y < floorY + LAYERS; y++) {
                    if (!level.getBlockState(pos.set(x, y, z)).isAir()) {
                        solid++;
                        break;
                    }
                }
            }
        }
        lastLoaded = loaded;
        lastSolid = solid;
        return loaded > 0 && solid >= loaded * SOLID_SHARE;
    }
}
