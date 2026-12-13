/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.compat;

import gravitychanger.api.GravityChangerAPI;
import gravitychanger.util.RotationUtil;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.CHelper;
import qouteall.imm_ptl.core.McHelper;
import qouteall.q_misc_util.my_util.DQuaternion;

public class GravityChangerInterface {
    public static Invoker invoker = new Invoker();
    
    public static class Invoker {
        public boolean isGravityChangerPresent() {
            return false;
        }
        
        public Vec3 getEyeOffset(Entity entity) {
            return new Vec3(0, entity.getEyeHeight(), 0);
        }
        
        public Direction getGravityDirection(Entity entity) {
            return Direction.DOWN;
        }
        
        public Direction getBaseGravityDirection(Entity entity) {
            return Direction.DOWN;
        }
        
        public void setClientPlayerGravityDirection(Player player, Direction direction) {
            warnGravityChangerNotPresent();
        }
        
        public void setBaseGravityDirectionServer(Entity entity, Direction direction) {
            // nothing
        }
        
        @Nullable
        public DQuaternion getExtraCameraRotation(Direction gravityDirection) {
            return null;
        }
        
        public Vec3 getWorldVelocity(Entity entity) {
            return entity.getDeltaMovement();
        }
        
        public void setWorldVelocity(Entity entity, Vec3 newVelocity) {
            entity.setDeltaMovement(newVelocity);
        }
        
        public Vec3 transformPlayerToWorld(Direction gravity, Vec3 vec3d) {
            return vec3d;
        }
        
        public Vec3 transformWorldToPlayer(Direction gravity, Vec3 vec3d) {
            return vec3d;
        }
        
        public Direction transformDirPlayerToWorld(Direction gravity, Direction direction) {
            return direction;
        }
        
        public Direction transformDirWorldToPlayer(Direction gravity, Direction direction) {
            return direction;
        }
    }
    
    private static boolean warned = false;
    
    //@OnlyIn(Dist.CLIENT)
    private static void warnGravityChangerNotPresent() {
        if (!warned) {
            warned = true;
            // Immersive Aeronautics: links to Gravity Control, the NeoForge port
            CHelper.printChat(Component.translatable("imm_ptl.missing_gravity_changer")
                .append(McHelper.getLinkText("https://www.curseforge.com/minecraft/mc-mods/gravity-control"))
            );
        }
    }

    /**
     * Immersive Aeronautics: filled in for Gravity Control (mod id {@code gravitychanger}), the NeoForge 1.21.1 port of qouteall's
     * Gravity Changer: same API as the original under the package {@code gravitychanger}.
     * Only instantiated when that mod is loaded, so its classes are never touched otherwise.
     */
    public static class OnGravityChangerPresent extends Invoker {
        @Override
        public boolean isGravityChangerPresent() {
            return true;
        }
        
        @Override
        public Vec3 getEyeOffset(Entity entity) {
            return GravityChangerAPI.getEyeOffset(entity);
        }
        
        @Override
        public Direction getGravityDirection(Entity entity) {
            return GravityChangerAPI.getGravityDirection(entity);
        }
        
        @Override
        public Direction getBaseGravityDirection(Entity entity) {
            return GravityChangerAPI.getBaseGravityDirection(entity);
        }
        
        @Override
        public void setBaseGravityDirectionServer(Entity entity, Direction direction) {
            GravityChangerAPI.setBaseGravityDirection(entity, direction);
        }
        
        @Override
        public void setClientPlayerGravityDirection(Player player, Direction direction) {
            GravityChangerAPI.instantlySetClientBaseGravityDirection(player, direction);
        }
        
        @Nullable
        @Override
        public DQuaternion getExtraCameraRotation(Direction gravityDirection) {
            if (gravityDirection == Direction.DOWN) {
                return null;
            }
            
            return DQuaternion.fromMcQuaternion(RotationUtil.getWorldRotationQuaternion(gravityDirection));
        }
        
        @Override
        public Vec3 getWorldVelocity(Entity entity) {
            return GravityChangerAPI.getWorldVelocity(entity);
        }
        
        @Override
        public void setWorldVelocity(Entity entity, Vec3 newVelocity) {
            GravityChangerAPI.setWorldVelocity(entity, newVelocity);
        }
        
        @Override
        public Vec3 transformPlayerToWorld(Direction gravity, Vec3 vec3d) {
            return RotationUtil.vecPlayerToWorld(vec3d, gravity);
        }
        
        @Override
        public Vec3 transformWorldToPlayer(Direction gravity, Vec3 vec3d) {
            return RotationUtil.vecWorldToPlayer(vec3d, gravity);
        }
        
        @Override
        public Direction transformDirPlayerToWorld(Direction gravity, Direction direction) {
            return RotationUtil.dirPlayerToWorld(direction, gravity);
        }
        
        @Override
        public Direction transformDirWorldToPlayer(Direction gravity, Direction direction) {
            return RotationUtil.dirWorldToPlayer(direction, gravity);
        }
    }
}
