/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.portal.global_portals;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.apache.commons.lang3.Validate;
import qouteall.imm_ptl.core.ClientWorldLoader;
import qouteall.imm_ptl.core.ducks.IEClientWorld;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.q_misc_util.Helper;

import java.util.List;

import static qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage.getGlobalPortals;
import static qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage.getPortalsFromTag;

public final class GlobalPortalStorageClient {
    private GlobalPortalStorageClient() {}

    // Immersive Aeronautics: global portals are not ticked as entities: a client tick hands the animated ones to the
    // animation manager (PortalAnimation.tick marks them), as an entity portal's own tick does
    public static void tickAnimations() {
        if (!ClientWorldLoader.getIsInitialized()) {
            return;
        }
        for (ClientLevel clientWorld : ClientWorldLoader.getClientWorlds()) {
            List<Portal> portals = ((IEClientWorld) clientWorld).ip_getGlobalPortals();
            if (portals == null) {
                continue;
            }
            for (Portal portal : portals) {
                if (portal.animation.hasAnimationDriver()) {
                    portal.animation.tick(portal);
                }
            }
        }
    }

    public static void onClientCleanup() {
        if (ClientWorldLoader.getIsInitialized()) {
            for (ClientLevel clientWorld : ClientWorldLoader.getClientWorlds()) {
                for (Portal globalPortal : getGlobalPortals(clientWorld)) {
                    globalPortal.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                }
            }
        }
    }

    // Immersive Aeronautics: some global portals of one dimension added, changed or removed (GlobalPortalDeltaPacket); a
    // changed one is updated in place, so what holds it (its animation, a ship straddling it) keeps it
    public static void receiveGlobalPortalDelta(ResourceKey<Level> dimension, List<CompoundTag> upserts,
                                                List<java.util.UUID> removals) {
        ClientLevel world = ClientWorldLoader.getWorld(dimension);
        List<Portal> old = ((IEClientWorld) world).ip_getGlobalPortals();
        List<Portal> portals = old == null ? new java.util.ArrayList<>() : new java.util.ArrayList<>(old);
        portals.removeIf(p -> {
            if (removals.contains(p.getUUID())) {
                p.remove(Entity.RemovalReason.KILLED);
                return true;
            }
            return false;
        });
        for (CompoundTag tag : upserts) {
            java.util.UUID id = tag.hasUUID("UUID") ? tag.getUUID("UUID") : null;
            Portal existing = null;
            for (Portal p : portals) {
                if (p.getUUID().equals(id)) {
                    existing = p;
                    break;
                }
            }
            if (existing != null) {
                net.minecraft.nbt.ListTag pos = tag.getList("Pos", net.minecraft.nbt.Tag.TAG_DOUBLE);
                existing.acceptDataSync(new net.minecraft.world.phys.Vec3(pos.getDouble(0), pos.getDouble(1), pos.getDouble(2)), tag);
                existing.updateCache();
                continue;
            }
            Portal portal = GlobalPortalStorage.readPortalFromTag(world, tag);
            if (portal == null) {
                continue;
            }
            portal.myUnsetRemoved();
            portal.isGlobalPortal = true;
            if (!portal.isPortalValid()) {
                continue;
            }
            ClientWorldLoader.getWorld(portal.getDestDim());
            portals.add(portal);
        }
        ((IEClientWorld) world).ip_setGlobalPortals(portals);
    }

    public static void receiveGlobalPortalSync(ResourceKey<Level> dimension, CompoundTag compoundTag) {
        ClientLevel world = ClientWorldLoader.getWorld(dimension);

        List<Portal> oldGlobalPortals = ((IEClientWorld) world).ip_getGlobalPortals();
        if (oldGlobalPortals != null) {
            for (Portal p : oldGlobalPortals) {
                p.remove(Entity.RemovalReason.KILLED);
            }
        }

        List<Portal> newPortals = getPortalsFromTag(compoundTag, world);
        for (Portal p : newPortals) {
            p.myUnsetRemoved();
            p.isGlobalPortal = true;

            Validate.isTrue(p.isPortalValid());

            ClientWorldLoader.getWorld(p.getDestDim());
        }

        ((IEClientWorld) world).ip_setGlobalPortals(newPortals);

        Helper.log("Global Portals Updated " + dimension.location());
    }
}
