/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.portal.shape;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.collision.CollisionHelper;
import qouteall.imm_ptl.core.collision.PortalCollisionHandler;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.animation.UnilateralPortalState;
import qouteall.imm_ptl.core.render.FrustumCuller;
import qouteall.imm_ptl.core.render.ViewAreaRenderer;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.my_util.*;

public final class RectangularPortalShape implements PortalShape {
    public static final RectangularPortalShape INSTANCE = new RectangularPortalShape();
    
    public static void init() {
        PortalShapeSerialization.addSerializer(new PortalShapeSerialization.Serializer<>(
            "rectangular",
            RectangularPortalShape.class,
            s -> new CompoundTag(),
            t -> INSTANCE
        ));
    }
    
    @Override
    public boolean isPlanar() {
        return true;
    }
    
    @Override
    public AABB getBoundingBox(
        UnilateralPortalState portalState, boolean limitSize,
        double boxExpand
    ) {
        double halfW = portalState.width() / 2;
        double halfH = portalState.height() / 2;
        
        if (limitSize) {
            halfW = Math.min(halfW, 64);
            halfH = Math.min(halfH, 64);
        }
        
        return Helper.boundingBoxOfPoints(
            new Vec3[]{
                portalState.transformLocalToGlobal(halfW, halfH, boxExpand),
                portalState.transformLocalToGlobal(halfW, -halfH, boxExpand),
                portalState.transformLocalToGlobal(-halfW, halfH, boxExpand),
                portalState.transformLocalToGlobal(-halfW, -halfH, boxExpand),
                portalState.transformLocalToGlobal(halfW, halfH, -boxExpand),
                portalState.transformLocalToGlobal(halfW, -halfH, -boxExpand),
                portalState.transformLocalToGlobal(-halfW, halfH, -boxExpand),
                portalState.transformLocalToGlobal(-halfW, -halfH, -boxExpand)
            }
        );
    }
    
    @Override
    public double roughDistanceToPortalShape(UnilateralPortalState portalState, Vec3 pos) {
        Vec3 localPos = portalState.transformGlobalToLocal(pos);
        
        double distToRec = Helper.getDistanceToRectangle(
            localPos.x(), localPos.y(),
            -portalState.width() / 2, -portalState.height() / 2,
            portalState.width() / 2, portalState.height() / 2
        );
        
        return Math.sqrt(distToRec * distToRec + localPos.z() * localPos.z());
    }
    
    public @Nullable RayTraceResult raytracePortalShapeByLocalPos(
        UnilateralPortalState portalState,
        Vec3 localFrom, Vec3 localTo, double leniency
    ) {
        double width = portalState.width();
        double height = portalState.height();
        
        if (localFrom.z() > 0 && localTo.z() < 0) {
            double deltaZ = localTo.z() - localFrom.z();
            
            // localFrom + (localTo - localFrom) * t = 0
            // localFrom.z() + deltaZ * t = 0
            // t = -localFrom.z() / deltaZ
            // Note: do not trust GitHub copilot. It may use z as up axis.
            
            double t = -localFrom.z() / deltaZ;
            Vec3 hit = localFrom.add(localTo.subtract(localFrom).scale(t));
            if (Math.abs(hit.x()) < width / 2 + leniency &&
                Math.abs(hit.y()) < height / 2 + leniency
            ) {
                return new RayTraceResult(
                    t, hit, new Vec3(0, 0, 1)
                );
            }
        }
        
        return null;
    }
    
    // the plane's normal points to the "remaining" side
    @Override
    public Plane getOuterClipping(UnilateralPortalState portalState) {
        return new Plane(
            portalState.position(),
            portalState.getNormal()
        );
    }
    
    @Override
    public Plane getInnerClipping(
        UnilateralPortalState thisSideState, UnilateralPortalState otherSideState,
        Portal portal
    ) {
        return new Plane(
            otherSideState.position(),
            otherSideState.getNormal()
        );
    }
    
    @Override
    public PortalShape getFlipped() {
        return this;
    }
    
    @Override
    public PortalShape getReverse() {
        return this;
    }
    
    //@OnlyIn(Dist.CLIENT)
    @Override
    public void renderViewAreaMesh(
        Vec3 portalOriginRelativeToCamera,
        UnilateralPortalState portalState,
        TriangleConsumer vertexOutput,
        boolean isGlobalPortal
    ) {
        final double w = Math.min(portalState.width(), 23333);
        final double h = Math.min(portalState.height(), 23333);
        
        // Immersive Aeronautics: a large area as a grid, fine around the camera
        if (Math.max(w, h) > VIEW_AREA_CELL * 4) {
            // the true size: the grid keeps to a window around the camera itself
            outputViewAreaGrid(
                portalOriginRelativeToCamera, portalState, portalState.width(), portalState.height(), vertexOutput
            );
            return;
        }
        
        Vec3 localXAxis = portalState.getAxisW().scale(w / 2);
        Vec3 localYAxis = portalState.getAxisH().scale(h / 2);
        
        ViewAreaRenderer.outputFullQuad(
            vertexOutput, portalOriginRelativeToCamera, localXAxis, localYAxis
        );
    }
    
    /**
     * Immersive Aeronautics: half the side of the view area's cell around the camera; the cells grow four times a ring.
     */
    private static final double VIEW_AREA_CELL = 16;
    
    /**
     * Immersive Aeronautics: half the side of the largest view area drawn, around the camera: a dimension stack's floor
     * or ceiling is billions of blocks across, too far for float vertices.
     */
    private static final double VIEW_AREA_MAX_HALF = 23333 / 2.0;
    
    /**
     * Immersive Aeronautics: the view area of a large portal (a dimension stack's floor or ceiling) as a grid whose
     * cells grow from {@link #VIEW_AREA_CELL} around the camera's foot on the plane. Drawn as one quad, its corners
     * thousands of blocks away left the depth interpolated near the camera a hair off the plane: where a wall meets
     * the plane, the view area won over the wall's last centimetres and the far world was drawn there, a dashed line
     * that flickered as the camera moved. The cells share their corners, so the grid has no gaps. The grid covers
     * {@link #VIEW_AREA_MAX_HALF} each way from the camera's foot, within the portal: centred on the portal's origin,
     * a stack's plane ended in sight 10000 blocks away from it once its draw distance went past the render distance.
     */
    private static void outputViewAreaGrid(
        Vec3 portalOriginRelativeToCamera, UnilateralPortalState portalState, double w, double h,
        TriangleConsumer vertexOutput
    ) {
        Vec3 axisW = portalState.getAxisW();
        Vec3 axisH = portalState.getAxisH();
        double[] us = gridLines(-portalOriginRelativeToCamera.dot(axisW), w / 2);
        double[] vs = gridLines(-portalOriginRelativeToCamera.dot(axisH), h / 2);
        for (int i = 0; i + 1 < us.length; i++) {
            for (int j = 0; j + 1 < vs.length; j++) {
                Vec3 p00 = portalOriginRelativeToCamera.add(axisW.scale(us[i])).add(axisH.scale(vs[j]));
                Vec3 p10 = portalOriginRelativeToCamera.add(axisW.scale(us[i + 1])).add(axisH.scale(vs[j]));
                Vec3 p01 = portalOriginRelativeToCamera.add(axisW.scale(us[i])).add(axisH.scale(vs[j + 1]));
                Vec3 p11 = portalOriginRelativeToCamera.add(axisW.scale(us[i + 1])).add(axisH.scale(vs[j + 1]));
                // the winding of ViewAreaRenderer.outputFullQuad
                vertexOutput.accept(p11.x, p11.y, p11.z, p01.x, p01.y, p01.z, p10.x, p10.y, p10.z);
                vertexOutput.accept(p01.x, p01.y, p01.z, p00.x, p00.y, p00.z, p10.x, p10.y, p10.z);
            }
        }
    }
    
    /** Immersive Aeronautics: the grid's lines on one axis, from {@code -half} to {@code half}, dense near {@code center}. */
    private static double[] gridLines(double center, double half) {
        double c = Math.max(-half, Math.min(half, center));
        double lo = Math.max(-half, c - VIEW_AREA_MAX_HALF);
        double hi = Math.min(half, c + VIEW_AREA_MAX_HALF);
        java.util.TreeSet<Double> lines = new java.util.TreeSet<>();
        lines.add(lo);
        lines.add(hi);
        for (double step = VIEW_AREA_CELL; step < hi - lo; step *= 4) {
            if (c - step > lo) {
                lines.add(c - step);
            }
            if (c + step < hi) {
                lines.add(c + step);
            }
        }
        return lines.stream().mapToDouble(Double::doubleValue).toArray();
    }
    
    @Override
    public boolean roughTestVisibility(
        UnilateralPortalState portalState,
        Vec3 cameraPos,
        boolean isIrisShaderOn
    ) {
        Vec3 localPos = portalState.transformGlobalToLocal(cameraPos);
        
        return localPos.z() > 0;
    }
    
    @Override
    public boolean canCollideWith(
        Portal portal, UnilateralPortalState portalState, Vec3 entityEyePos,
        AABB entityBoundingBox
    ) {
        boolean inFrontOfPortal = portalState.transformGlobalToLocal(entityEyePos).z() > 0;
        
        if (!inFrontOfPortal) {
            return false;
        }
        
        return isBoxInPortalProjection(portalState, entityBoundingBox);
    }
    
    @Override
    public boolean isLocalBoxInPortalProjection(
        UnilateralPortalState portalState,
        double minX, double minY, double minZ, double maxX, double maxY, double maxZ
    ) {
        double halfWidth = portalState.width() / 2;
        double halfHeight = portalState.height() / 2;
        
        return Range.rangeIntersects(-halfWidth, halfWidth, minX, maxX)
            && Range.rangeIntersects(-halfHeight, halfHeight, minY, maxY);
    }
    
    @Override
    public Vec3 getMovementForPushingEntityOutOfPortal(
        Portal portal, UnilateralPortalState portalState, Entity entity,
        Vec3 attemptedMove
    ) {
        AABB originalBoundingBox = entity.getBoundingBox();
        
        return PortalCollisionHandler.getMovementForPushingEntityOutOfPortal(
            attemptedMove, portalState.position(), portalState.getNormal(), originalBoundingBox
        );
    }
    
    @Override
    public PortalShape cloneIfNecessary() {
        // the object does not contain any mutable field
        // no need to clone
        return this;
    }
    
    //@OnlyIn(Dist.CLIENT)
    @Override
    public boolean canDoOuterFrustumCulling() {
        return true;
    }
    
    //@OnlyIn(Dist.CLIENT)
    @Override
    public BoxPredicateF getInnerFrustumCullingFunc(
        Portal portal,
        Vec3 cameraPos
    ) {
        return FrustumCuller.getFlatPortalInnerFrustumCullingFunc(
            portal, cameraPos
        );
    }
    
    @Override
    public BoxPredicateF getOuterFrustumCullingFunc(
        Portal portal,
        Vec3 cameraPos
    ) {
        return FrustumCuller.getFlatPortalOuterFrustumCullingFunc(
            portal, cameraPos
        );
    }
    
    @Override
    public boolean shouldRenderInside(Portal portal, AABB box) {
        Plane innerClipping = getInnerClipping(
            portal.getThisSideState(), portal.getOtherSideState(), portal
        );
        
        // if the box is fully behind the plane, it should not render
        // so we should test the point that's furthest from plane normal
        
        double testX = innerClipping.normal().x < 0 ? box.minX : box.maxX;
        double testY = innerClipping.normal().y < 0 ? box.minY : box.maxY;
        double testZ = innerClipping.normal().z < 0 ? box.minZ : box.maxZ;
        
        return innerClipping.isPointOnPositiveSide(new Vec3(testX, testY, testZ));
    }
    
    @Override
    public VoxelShape getThisSideCollisionExclusion(
        UnilateralPortalState portalState
    ) {
        AABB thinAreaBox = getBoundingBox(portalState, true, 0);
        Vec3 reaching = portalState.getNormal().scale(-10);
        AABB exclusion = thinAreaBox.minmax(thinAreaBox.move(reaching));
        return Shapes.create(exclusion);
    }
    
    @Override
    public @Nullable AABB transformEntityActiveCollisionBox(Portal portal, AABB box, Entity entity) {
        return CollisionHelper.clipBox(
            box, portal.getOriginPos(), portal.getNormal()
        );
    }
}
