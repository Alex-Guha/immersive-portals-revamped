/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.dh_integration;

/**
 * Keeps the player's portal crossings out of Distant Horizons' camera speed.
 * <p>
 * With "reduce overdraw with fast movement" on (DH's default), DH shrinks its near clip while the camera's average
 * speed is 10 blocks/s or more, to a fifth at 80 and above, so that LODs fill in where vanilla chunks have not loaded
 * yet. It samples the camera every 50 ms (outside portal passes) and averages the last 40 samples. A crossing moves
 * the camera to the far side between two samples (192 blocks at a dimension stack's plane), so for about 2 seconds
 * DH drew its LODs a few blocks from the player, over terrain that was already loaded and drawn: through a stack's
 * plane, the far world beyond the first few blocks was hidden behind the near world's LODs. The sample spanning a
 * crossing counts as no movement ({@code MixinDhClientApi_CrossingSpeed}).
 * <p>
 * No DH types here: this class is loaded whether or not DH is present.
 */
public final class IPDhCrossingSpeed {
    private static int crossings = 0;
    private static int crossingsSeen = 0;

    private IPDhCrossingSpeed() {
    }

    /** The client player has just crossed a portal. */
    public static void onPlayerCrossed() {
        crossings++;
    }

    /** Whether the player crossed a portal since the last call; DH's speed sample is taken once per call. */
    public static boolean takeCrossing() {
        boolean crossed = crossings != crossingsSeen;
        crossingsSeen = crossings;
        return crossed;
    }
}
