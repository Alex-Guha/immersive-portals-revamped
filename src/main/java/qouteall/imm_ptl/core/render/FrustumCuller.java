/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.render;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.CHelper;
import qouteall.imm_ptl.core.IPCGlobal;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.compat.iris_compatibility.IrisInterface;
import qouteall.imm_ptl.core.compat.sodium_compatibility.SodiumInterface;
import qouteall.imm_ptl.core.portal.Mirror;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.animation.UnilateralPortalState;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;
import qouteall.imm_ptl.core.render.context_management.RenderStates;
import qouteall.q_misc_util.my_util.BoxPredicateF;
import qouteall.q_misc_util.my_util.Plane;

import java.util.Comparator;
import java.util.UUID;

@OnlyIn(Dist.CLIENT)
public class FrustumCuller {
    private @Nullable BoxPredicateF canDetermineInvisibleFunc;
    private double camX;
    private double camY;
    private double camZ;
    // Immersive Aeronautics: whether the func is a portal's inner culling (the cut to its opening), which Sodium's
    // section test also applies (canCullSection)
    private boolean innerCulling;
    // Immersive Aeronautics: the portal whose outer culling the func is (what it hides in the player's own view), and
    // the frame it was built in
    private @Nullable OuterCullingKey outerCulling;
    private int frameIndex = -1;
    
    /**
     * Immersive Aeronautics: what an outer culling func depends on besides the camera: the portal and where it is.
     * Sodium rebuilds its section lists only when the camera moves or chunks change, so a change of this (a portal on
     * a moving ship, one that appears, goes or stops being cullable) must mark its graph dirty.
     */
    public record OuterCullingKey(UUID portal, UnilateralPortalState state) {
    }
    
    /**
     * Immersive Aeronautics: the camera must be farther than this from the portal's plane. Nearer, the near plane
     * (0.05 along the view axis, up to about 0.1 from the camera at the screen's corners) can cut into the flat view
     * quad, and the player's own world shows through the cut part.
     */
    private static final double OUTER_CULLING_MIN_PLANE_DISTANCE = 0.25;
    
    public FrustumCuller() {
    }
    
    public void update(double cameraX, double cameraY, double cameraZ) {
        innerCulling = false;
        outerCulling = null;
        frameIndex = RenderStates.frameIndex;
        canDetermineInvisibleFunc = getCanDetermineInvisibleFunc(cameraX, cameraY, cameraZ);
        camX = cameraX;
        camY = cameraY;
        camZ = cameraZ;
    }
    
    /** Immersive Aeronautics: the outer culling this func applies, null when it is not outer culling. */
    public @Nullable OuterCullingKey getOuterCulling() {
        return outerCulling;
    }
    
    public boolean canDetermineInvisibleWithCameraCoord(
        float minX, float minY, float minZ, float maxX, float maxY, float maxZ
    ) {
        if (canDetermineInvisibleFunc == null) {
            return false;
        }
        
        return canDetermineInvisibleFunc.test(
            minX, minY, minZ,
            maxX, maxY, maxZ
        );
    }
    
    public boolean canDetermineInvisibleWithCameraCoord(
        double minX, double minY, double minZ, double maxX, double maxY, double maxZ
    ) {
        if (canDetermineInvisibleFunc == null) {
            return false;
        }
        
        return canDetermineInvisibleFunc.test(
            (float) minX, (float) minY, (float) minZ,
            (float) maxX, (float) maxY, (float) maxZ
        );
    }
    
    /**
     * Immersive Aeronautics: Sodium 0.6+'s section search tests each 16^3 section by its centre
     * ({@code Viewport.isBoxVisible}, {@code isBoxVisibleLooser}), not through the box test the inner culling was
     * hooked into, so without this a portal view drew every section in the screen's cone behind the portal. Only the
     * inner culling: the outer culling drops sections from Sodium's draw lists instead (canOuterCullWorldBox), so the
     * search still walks through the sections a portal hides to what lies beside it.
     */
    public boolean canCullSection(float centerX, float centerY, float centerZ, float halfSize) {
        if (!innerCulling || canDetermineInvisibleFunc == null) {
            return false;
        }
        return canDetermineInvisibleFunc.test(
            centerX - halfSize, centerY - halfSize, centerZ - halfSize,
            centerX + halfSize, centerY + halfSize, centerZ + halfSize
        );
    }
    
    /**
     * Immersive Aeronautics: whether a box in world coordinates is wholly hidden by the portal nearest the camera in
     * the player's own view (the outer culling), built this frame. Sodium's draw lists and DH's LOD list ask this; the
     * section search and Sodium's frustum tests do not, so the search still walks through what the portal hides.
     */
    public boolean canOuterCullWorldBox(
        double minX, double minY, double minZ, double maxX, double maxY, double maxZ
    ) {
        if (outerCulling == null || canDetermineInvisibleFunc == null || frameIndex != RenderStates.frameIndex) {
            return false;
        }
        return canDetermineInvisibleWithCameraCoord(
            minX - camX, minY - camY, minZ - camZ,
            maxX - camX, maxY - camY, maxZ - camZ
        );
    }
    
    /**
     * Immersive Aeronautics: the inner culling (the cut to the opening of the portal this pass is drawn through) of a
     * box in world coordinates; false outside portal passes, where the func is not the inner culling.
     */
    public boolean canInnerCullWorldBox(
        double minX, double minY, double minZ, double maxX, double maxY, double maxZ
    ) {
        if (!innerCulling || canDetermineInvisibleFunc == null) {
            return false;
        }
        return canDetermineInvisibleWithCameraCoord(
            minX - camX, minY - camY, minZ - camZ,
            maxX - camX, maxY - camY, maxZ - camZ
        );
    }
    
    public boolean canDetermineInvisibleWithWorldCoord(
        double minX, double minY, double minZ, double maxX, double maxY, double maxZ
    ) {
        if (canDetermineInvisibleFunc == null) {
            return false;
        }
        
        return canDetermineInvisibleWithCameraCoord(
            minX - camX, minY - camY, minZ - camZ,
            maxX - camX, maxY - camY, maxZ - camZ
        );
    }
    
    private @Nullable BoxPredicateF getCanDetermineInvisibleFunc(
        double cameraX,
        double cameraY,
        double cameraZ
    ) {
        if (!IPCGlobal.doUseAdvancedFrustumCulling) {
            return null;
        }
        if (IrisInterface.invoker.isRenderingShadowMap()) {
            return null;
        }
        
        // Immersive Aeronautics: with a frustum captured (F3+U), the rim of the portal the captured camera sees
        // this view through, none where it sees it directly (IPFrustumCapture)
        if (IPFrustumCapture.isCulling()) {
            Portal rim = IPFrustumCapture.rimPortal();
            if (rim != null) {
                innerCulling = true;
                return rim.getPortalShape().getInnerFrustumCullingFunc(rim, new Vec3(cameraX, cameraY, cameraZ));
            }
            if (PortalRendering.isRendering()) {
                return null;
            }
        }
        
        if (PortalRendering.isRendering()) {
            Portal renderingPortal = PortalRendering.getRenderingPortal();
            
            // do inner frustum culling
            
            innerCulling = true;
            return renderingPortal.getPortalShape().getInnerFrustumCullingFunc(
                renderingPortal, new Vec3(cameraX, cameraY, cameraZ)
            );
        }
        else {
            if (!IPCGlobal.useSuperAdvancedFrustumCulling) {
                return null;
            }
            
            // don't do outer frustum culling when sodium is not present
            // in vanilla, it rebuilds visibility section list lazily
            // if the player moves but does not rotate camera, it won't update immediately
            // that will cause artifacts with outer frustum culling
            // the inner frustum culling is controlled by ImmPtl and is correct
            if (!SodiumInterface.invoker.isSodiumPresent()) {
                return null;
            }
            
            // do outer frustum culling
            
            // Immersive Aeronautics: with a frustum captured (F3+U), the portal nearest the captured camera
            Portal portal = getCurrentNearestVisibleCullablePortal(
                IPFrustumCapture.isCulling() ? new Vec3(cameraX, cameraY, cameraZ) :
                    Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()
            );
            if (portal != null) {
                BoxPredicateF func = portal.getPortalShape().getOuterFrustumCullingFunc(
                    portal, new Vec3(cameraX, cameraY, cameraZ)
                );
                if (func != null) {
                    outerCulling = new OuterCullingKey(portal.getUUID(), portal.getThisSideState());
                }
                return func;
            }
        }
        
        return null;
    }
    
    @Nullable
    private static Portal getCurrentNearestVisibleCullablePortal(Vec3 cameraPos) {
        if (TransformationManager.isIsometricView) {
            return null;
        }
        // Immersive Aeronautics: only where the portal's view is sure to cover what it hides: not without portal
        // views (render mode none, or debug), not with the portal limit at 0
        if (IPGlobal.renderMode != IPGlobal.RenderMode.normal &&
            IPGlobal.renderMode != IPGlobal.RenderMode.compatibility) {
            return null;
        }
        if (IPGlobal.portalRenderLimit <= 0) {
            return null;
        }
        
        return CHelper.getClientNearbyPortals(16).filter(
            // Immersive Aeronautics: not with the camera on the plane (OUTER_CULLING_MIN_PLANE_DISTANCE)
            portal -> portal.getDistanceToPlane(cameraPos) > OUTER_CULLING_MIN_PLANE_DISTANCE
        ).filter(
            Portal::canDoOuterFrustumCulling
        ).filter(
            // Immersive Aeronautics: not a portal fading out at its draw distance, whose fade blends back what was
            // drawn behind it (IPPortalDrawDistance)
            portal -> IPPortalDrawDistance.visibility(portal) >= 1
        ).filter(
            // Immersive Aeronautics: not a portal that is not drawn (one closed for this player is an empty frame,
            // IPPortalAccessClient): nothing would cover what it hides
            portal -> net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(
                new qouteall.imm_ptl.core.render.renderer.PortalRenderer.PortalRenderingPredicateEvent(portal)).canRender()
        ).min(
            Comparator.comparingDouble(portal -> portal.getDistanceToNearestPointInPortal(cameraPos))
        ).orElse(null);
    }
    
    // 2  1
    // 3  0
    public static Vec3[] getRectPortalFourVerticesCounterClockwise(
        UnilateralPortalState thisSideState
    ) {
        double halfWidth = thisSideState.width() / 2;
        double halfHeight = thisSideState.height() / 2;
        return new Vec3[]{
            thisSideState.transformLocalToGlobal(halfWidth, -halfHeight, 0),
            thisSideState.transformLocalToGlobal(halfWidth, halfHeight, 0),
            thisSideState.transformLocalToGlobal(-halfWidth, halfHeight, 0),
            thisSideState.transformLocalToGlobal(-halfWidth, -halfHeight, 0)
        };
    }
    
    public static Frustum4Planes getFrustumPlanesFromFourVerticesCounterClockwise(
        Vec3[] vertices
    ) {
        // 2  1
        // 3  0
        Vec3 normal0 = vertices[1].cross(vertices[0]).normalize();
        Vec3 normal1 = vertices[2].cross(vertices[1]).normalize();
        Vec3 normal2 = vertices[3].cross(vertices[2]).normalize();
        Vec3 normal3 = vertices[0].cross(vertices[3]).normalize();
        
        // assume that the plane origin is in the coordinate origin, so W is 0
        return new Frustum4Planes(
            (float) normal0.x, (float) normal0.y, (float) normal0.z, 0,
            (float) normal1.x, (float) normal1.y, (float) normal1.z, 0,
            (float) normal2.x, (float) normal2.y, (float) normal2.z, 0,
            (float) normal3.x, (float) normal3.y, (float) normal3.z, 0
        );
    }
    
    // the frustum culling func returning true means culled
    public static BoxPredicateF getFlatPortalInnerFrustumCullingFunc(
        Portal portal, Vec3 cameraPos
    ) {
        Vec3[] v = getRectPortalFourVerticesCounterClockwise(portal.getThisSideState());
        
        // 2  1
        // 3  0
        Vec3[] vTransformed = new Vec3[]{
            portal.transformPoint(v[0]).subtract(cameraPos),
            portal.transformPoint(v[1]).subtract(cameraPos),
            portal.transformPoint(v[2]).subtract(cameraPos),
            portal.transformPoint(v[3]).subtract(cameraPos)
        };
        
        if (portal instanceof Mirror) {
            // flip for mirror
            vTransformed = new Vec3[]{
                vTransformed[3], vTransformed[2], vTransformed[1], vTransformed[0]
            };
        }
        
        Frustum4Planes fourPlanes =
            getFrustumPlanesFromFourVerticesCounterClockwise(vTransformed);
        
        // to cull out, it must be fully outside portal frustum
        return fourPlanes::isFullyOutside;
    }
    
    // the frustum culling func returning true means culled
    public static BoxPredicateF getFlatPortalOuterFrustumCullingFunc(
        Portal portal, Vec3 cameraPos
    ) {
        Vec3[] v = getRectPortalFourVerticesCounterClockwise(portal.getThisSideState());
        
        Vec3[] vTransformed = new Vec3[]{
            v[0].subtract(cameraPos),
            v[1].subtract(cameraPos),
            v[2].subtract(cameraPos),
            v[3].subtract(cameraPos)
        };
        
        Frustum4Planes fourPlanes =
            getFrustumPlanesFromFourVerticesCounterClockwise(vTransformed);
        
        Plane portalPlane = new Plane(
            portal.getOriginPos().subtract(cameraPos), portal.getNormal()
        );
        
        float portalPlaneX = (float) portalPlane.getEquationX();
        float portalPlaneY = (float) portalPlane.getEquationY();
        float portalPlaneZ = (float) portalPlane.getEquationZ();
        float portalPlaneW = (float) portalPlane.getEquationW();
        
        // to cull out, it must be fully behind portal plane
        // and inside portal frustum
        return (float minX, float minY, float minZ, float maxX, float maxY, float maxZ) -> {
            boolean a = isFullyBehindPlane(
                minX, minY, minZ, maxX, maxY, maxZ,
                portalPlaneX, portalPlaneY, portalPlaneZ, portalPlaneW
            );
            boolean b = fourPlanes.isFullyInside(
                minX, minY, minZ, maxX, maxY, maxZ
            );
            return a && b;
        };
    }
    
    // (p - origin) * normal > 0
    // p * normal - origin * normal > 0
    // planeX * x + planeY * y + planeZ * z + planeW > 0
    // planeX = normal.x  planeY = normal.y  planeZ = normal.z  planeW = -origin * normal
    public static boolean isFullyInFrontOfPlane(
        float minX, float minY, float minZ, float maxX, float maxY, float maxZ,
        float planeX, float planeY, float planeZ, float planeW
    ) {
        float testingBoxX = planeX > 0 ? minX : maxX;
        float testingBoxY = planeY > 0 ? minY : maxY;
        float testingBoxZ = planeZ > 0 ? minZ : maxZ;
        
        return testingBoxX * planeX + testingBoxY * planeY + testingBoxZ * planeZ + planeW > 0;
    }
    
    public static boolean isFullyBehindPlane(
        float minX, float minY, float minZ, float maxX, float maxY, float maxZ,
        float planeX, float planeY, float planeZ, float planeW
    ) {
        float testingBoxX = planeX > 0 ? maxX : minX;
        float testingBoxY = planeY > 0 ? maxY : minY;
        float testingBoxZ = planeZ > 0 ? maxZ : minZ;
        
        return testingBoxX * planeX + testingBoxY * planeY + testingBoxZ * planeZ + planeW < 0;
    }
    
    public record Frustum4Planes(
        float p0X, float p0Y, float p0Z, float p0W,
        float p1X, float p1Y, float p1Z, float p1W,
        float p2X, float p2Y, float p2Z, float p2W,
        float p3X, float p3Y, float p3Z, float p3W
    ) {
        public boolean isFullyOutside(
            float minX, float minY, float minZ, float maxX, float maxY, float maxZ
        ) {
            return isFullyBehindPlane(
                minX, minY, minZ, maxX, maxY, maxZ,
                p0X, p0Y, p0Z, p0W
            ) || isFullyBehindPlane(
                minX, minY, minZ, maxX, maxY, maxZ,
                p1X, p1Y, p1Z, p1W
            ) || isFullyBehindPlane(
                minX, minY, minZ, maxX, maxY, maxZ,
                p2X, p2Y, p2Z, p2W
            ) || isFullyBehindPlane(
                minX, minY, minZ, maxX, maxY, maxZ,
                p3X, p3Y, p3Z, p3W
            );
        }
        
        public boolean isFullyInside(
            float minX, float minY, float minZ, float maxX, float maxY, float maxZ
        ) {
            return isFullyInFrontOfPlane(
                minX, minY, minZ, maxX, maxY, maxZ,
                p0X, p0Y, p0Z, p0W
            ) && isFullyInFrontOfPlane(
                minX, minY, minZ, maxX, maxY, maxZ,
                p1X, p1Y, p1Z, p1W
            ) && isFullyInFrontOfPlane(
                minX, minY, minZ, maxX, maxY, maxZ,
                p2X, p2Y, p2Z, p2W
            ) && isFullyInFrontOfPlane(
                minX, minY, minZ, maxX, maxY, maxZ,
                p3X, p3Y, p3Z, p3W
            );
        }
    }
    
    
    @Deprecated
    public static enum BatchTestResult {
        all_true,
        all_false,
        both
    }
    
    @Deprecated
    public static BatchTestResult testBoxTwoVertices(
        double minX, double minY, double minZ,
        double maxX, double maxY, double maxZ,
        double planeNormalX, double planeNormalY, double planeNormalZ,
        double planePosX, double planePosY, double planePosZ
    ) {
        double p1x;
        double p1y;
        double p1z;
        double p2x;
        double p2y;
        double p2z;
        
        if (planeNormalX > 0) {
            p1x = minX;
            p2x = maxX;
        }
        else {
            p1x = maxX;
            p2x = minX;
        }
        
        if (planeNormalY > 0) {
            p1y = minY;
            p2y = maxY;
        }
        else {
            p1y = maxY;
            p2y = minY;
        }
        
        if (planeNormalZ > 0) {
            p1z = minZ;
            p2z = maxZ;
        }
        else {
            p1z = maxZ;
            p2z = minZ;
        }
        
        boolean r1 = isInFrontOf(
            p1x - planePosX, p1y - planePosY, p1z - planePosZ,
            planeNormalX, planeNormalY, planeNormalZ
        );
        
        boolean r2 = isInFrontOf(
            p2x - planePosX, p2y - planePosY, p2z - planePosZ,
            planeNormalX, planeNormalY, planeNormalZ
        );
        
        if (r1 && r2) {
            return BatchTestResult.all_true;
        }
        
        if ((!r1) && (!r2)) {
            return BatchTestResult.all_false;
        }
        
        return BatchTestResult.both;
    }
    
    @Deprecated
    public static BatchTestResult testBoxTwoVertices(
        double minX, double minY, double minZ,
        double maxX, double maxY, double maxZ,
        Vec3 planeNormal
    ) {
        return testBoxTwoVertices(
            minX, minY, minZ, maxX, maxY, maxZ,
            planeNormal.x, planeNormal.y, planeNormal.z,
            0, 0, 0
        );
    }
    
    @Deprecated
    private static boolean isInFrontOf(
        double x, double y, double z,
        double planeNormalX, double planeNormalY, double planeNormalZ
    ) {
        return x * planeNormalX + y * planeNormalY + z * planeNormalZ >= 0;
    }
}
