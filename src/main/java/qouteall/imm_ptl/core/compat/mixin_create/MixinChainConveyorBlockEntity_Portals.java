/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.base.IRotate;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity;
import iprevamped.api.IPPortalLinkAPI;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.compat.IPPortalLinks;
import qouteall.imm_ptl.core.compat.create_integration.IPChainPortalLinks;
import qouteall.imm_ptl.core.compat.create_integration.IPCreateChainPortalPackages;
import qouteall.imm_ptl.core.compat.create_integration.IPCreateChainPortals;
import qouteall.imm_ptl.core.compat.create_integration.IPCreateChainPortalStrands;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Create's chain conveyors through portals (`docs/plans/chains-through-portals.md`): a connection to a wheel past a
 * portal is kept as Create keeps any, by its offset, here the far wheel's unfolded position (the far wheel seen back
 * through the portal), so all of Create's geometry holds in each wheel's own frame; and in a side table, by that offset,
 * the portal and the far wheel. Create's lookups of the other wheel by that offset go to the far wheel in its level,
 * saved and sent to clients with the wheel. Not through Create's rotation: a block at the unfolded spot in this level
 * would join the network.
 */
@Mixin(value = ChainConveyorBlockEntity.class, remap = false)
public abstract class MixinChainConveyorBlockEntity_Portals implements IPChainPortalLinks {
    @Unique
    private final Map<BlockPos, IPPortalLinkAPI.PortalTarget> ip_links = new HashMap<>();

    @Override
    public Map<BlockPos, IPPortalLinkAPI.PortalTarget> ip_portalLinks() {
        return this.ip_links;
    }

    @Unique
    private BlockEntity ip_self() {
        return (BlockEntity) (Object) this;
    }

    @WrapOperation(method = {"tick", "canAcceptPackagesFor", "destroy", "notifyConnectedToValidate", "removeInvalidConnections"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"),
            remap = true)
    private BlockEntity ip_farWheel(final Level level, final BlockPos pos, final Operation<BlockEntity> original) {
        if (!this.ip_links.isEmpty()) {
            final IPPortalLinkAPI.PortalTarget target = this.ip_links.get(pos.subtract(ip_self().getBlockPos()));
            if (target != null) {
                final IPPortalLinkAPI.Resolved far = IPPortalLinks.resolve(level, target);
                return far == null ? null : far.level().getBlockEntity(far.pos());
            }
        }
        return original.call(level, pos);
    }

    @WrapOperation(method = {"notifyConnectedToValidate", "removeInvalidConnections"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isLoaded(Lnet/minecraft/core/BlockPos;)Z"),
            remap = true)
    private boolean ip_farWheelLoaded(final Level level, final BlockPos pos, final Operation<Boolean> original) {
        if (!this.ip_links.isEmpty()) {
            final IPPortalLinkAPI.PortalTarget target = this.ip_links.get(pos.subtract(ip_self().getBlockPos()));
            if (target != null) {
                // not loaded (kept, as Create keeps a connection to a wheel not loaded) unless the far wheel is there
                return IPPortalLinks.resolve(level, target) != null;
            }
        }
        return original.call(level, pos);
    }

    /** A strand through a portal is picked only up to its plane: behind it, nothing is drawn in this world. */
    @WrapOperation(method = "updateChainShapes", at = @At(value = "NEW",
            target = "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorShape$ChainConveyorOBB;"))
    private ChainConveyorShape.ChainConveyorOBB ip_shapeToThePlane(final BlockPos connection, final Vec3 start, final Vec3 end,
                                                                   final Operation<ChainConveyorShape.ChainConveyorOBB> original) {
        final IPPortalLinkAPI.PortalTarget target = this.ip_links.get(connection);
        final Level level = ip_self().getLevel();
        final Portal portal = target == null || level == null ? null : IPPortalLinks.find(level, target.portal());
        if (portal != null) {
            final Vec3 corner = Vec3.atLowerCornerOf(ip_self().getBlockPos());
            final double t = IPCreateChainPortals.crossing(portal, start.add(corner), end.add(corner));
            if (!Double.isNaN(t)) {
                return original.call(connection, start, start.lerp(end, t));
            }
        }
        return original.call(connection, start, end);
    }

    /** The far wheels' strands on this side of their portals are picked too (client: the shapes Create caches there). */
    @WrapOperation(method = "updateChainShapes", at = @At(value = "INVOKE",
            target = "Lcom/google/common/cache/Cache;put(Ljava/lang/Object;Ljava/lang/Object;)V"))
    private void ip_farStrandShapes(final com.google.common.cache.Cache<Object, Object> cache, final Object pos, final Object shapes,
                                    final Operation<Void> original) {
        if (!this.ip_links.isEmpty()) {
            @SuppressWarnings("unchecked") final List<ChainConveyorShape> list = (List<ChainConveyorShape>) shapes;
            IPCreateChainPortalStrands.addFarStrandShapes((ChainConveyorBlockEntity) (Object) this, list);
        }
        original.call(cache, pos, shapes);
    }

    @Inject(method = "removeConnectionTo", at = @At("TAIL"))
    private void ip_forgetLink(final BlockPos target, final CallbackInfoReturnable<Boolean> cir) {
        this.ip_links.remove(target.subtract(ip_self().getBlockPos()));
    }

    /** Create tells the other wheel to let go of this one by this one's position: through a portal, where it sees it. */
    @WrapOperation(method = "destroy", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorBlockEntity;removeConnectionTo(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean ip_letGoThroughPortal(final ChainConveyorBlockEntity other, final BlockPos self, final Operation<Boolean> original) {
        final BlockPos seen = IPCreateChainPortals.seenFrom(other, (ChainConveyorBlockEntity) (Object) this);
        return original.call(other, seen != null ? seen : self);
    }

    @Inject(method = "addPropagationLocations", at = @At("RETURN"))
    private void ip_notThroughPortals(final IRotate block, final BlockState state, final List<BlockPos> neighbours,
                                     final CallbackInfoReturnable<List<BlockPos>> cir) {
        if (!this.ip_links.isEmpty()) {
            final BlockPos here = ip_self().getBlockPos();
            cir.getReturnValue().removeIf(pos -> this.ip_links.containsKey(pos.subtract(here)));
        }
    }

    @Inject(method = "propagateRotationTo", at = @At("HEAD"), cancellable = true)
    private void ip_noRotationThroughPortals(final KineticBlockEntity target, final BlockState stateFrom, final BlockState stateTo,
                                            final BlockPos diff, final boolean connectedViaAxes, final boolean connectedViaCogs,
                                            final CallbackInfoReturnable<Float> cir) {
        if (this.ip_links.containsKey(diff)) {
            cir.setReturnValue(0f);
        }
    }

    @Inject(method = "write", at = @At("TAIL"))
    private void ip_writeLinks(final CompoundTag tag, final HolderLookup.Provider registries, final boolean clientPacket,
                               final CallbackInfo ci) {
        if (this.ip_links.isEmpty()) {
            return;
        }
        final ListTag list = new ListTag();
        for (final Map.Entry<BlockPos, IPPortalLinkAPI.PortalTarget> entry : this.ip_links.entrySet()) {
            final CompoundTag link = entry.getValue().save();
            link.put("offset", NbtUtils.writeBlockPos(entry.getKey()));
            list.add(link);
        }
        tag.put("ImmersivePortalsRevampedLinks", list);
    }

    @Inject(method = "read", at = @At("TAIL"))
    private void ip_readLinks(final CompoundTag tag, final HolderLookup.Provider registries, final boolean clientPacket,
                              final CallbackInfo ci) {
        this.ip_links.clear();
        for (final Tag entry : tag.getList("ImmersivePortalsRevampedLinks", Tag.TAG_COMPOUND)) {
            final CompoundTag link = (CompoundTag) entry;
            final IPPortalLinkAPI.PortalTarget target = IPPortalLinkAPI.PortalTarget.load(link);
            NbtUtils.readBlockPos(link, "offset").ifPresent(offset -> {
                if (target != null) {
                    this.ip_links.put(offset, target);
                }
            });
        }
    }

    /** Packages swing in worlds other than the player's too (IPCreateChainPortalPackages.tickElsewhere). */
    @Inject(method = "tick", at = @At("TAIL"))
    private void ip_swingElsewhere(final CallbackInfo ci) {
        final Level level = ip_self().getLevel();
        if (level != null && level.isClientSide()) {
            IPCreateChainPortalPackages.tickElsewhere((ChainConveyorBlockEntity) (Object) this);
        }
    }

    @Inject(method = "lazyTick", at = @At("TAIL"))
    private void ip_breakStaleLinks(final CallbackInfo ci) {
        final Level level = ip_self().getLevel();
        if (level == null || level.isClientSide() || this.ip_links.isEmpty()) {
            return;
        }
        IPCreateChainPortals.watch((ChainConveyorBlockEntity) (Object) this);
        final BlockPos here = ip_self().getBlockPos();
        for (final Map.Entry<BlockPos, IPPortalLinkAPI.PortalTarget> entry : List.copyOf(this.ip_links.entrySet())) {
            final Portal portal = IPPortalLinks.find(level, entry.getValue().portal());
            // a portal not loaded now may be loading still: only one that is here and no longer leads to the far wheel
            // breaks the chain (one removed is handled as it goes, IPCreateChainPortals)
            if (portal != null && (portal.getDestDim() != entry.getValue().dimension() || !IPPortalLinks.mapsBlocks(portal)
                    || !IPPortalLinks.unfold(portal, entry.getValue().pos()).equals(here.offset(entry.getKey())))) {
                IPCreateChainPortals.breakLink(
                        (ChainConveyorBlockEntity) (Object) this, entry.getKey());
            }
        }
    }
}
