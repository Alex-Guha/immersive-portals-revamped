/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package de.nick1st.imm_ptl.networking;

import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import qouteall.imm_ptl.core.network.ImmPtlNetworkConfig;
import qouteall.imm_ptl.core.network.ImmPtlNetworking;
import qouteall.imm_ptl.core.network.PacketRedirection;
import qouteall.imm_ptl.core.platform_specific.IPModEntry;

public class Payloads {
    @SubscribeEvent
    public static void register(final RegisterPayloadHandlersEvent event) {
        final PayloadRegistrar registrar = event.registrar(IPModEntry.MODID);

        // Configuration
        registrar.configurationToClient(ImmPtlNetworkConfig.S2CConfigStartPacket.TYPE,
                ImmPtlNetworkConfig.S2CConfigStartPacket.CODEC,
                ImmPtlNetworkConfig.S2CConfigStartPacket::handle);

        registrar.configurationToServer(ImmPtlNetworkConfig.C2SConfigCompletePacket.TYPE,
                ImmPtlNetworkConfig.C2SConfigCompletePacket.CODEC,
                ImmPtlNetworkConfig.C2SConfigCompletePacket::handle);

        // Play
        registrar.playToServer(ImmPtlNetworking.TeleportPacket.TYPE, ImmPtlNetworking.TeleportPacket.CODEC, ((teleportPacket, iPayloadContext) -> teleportPacket.handle((ServerPayloadContext) iPayloadContext)));

        registrar.playToClient(ImmPtlNetworking.GlobalPortalSyncPacket.TYPE, ImmPtlNetworking.GlobalPortalSyncPacket.CODEC, (globalPortalSyncPacket, iPayloadContext) -> globalPortalSyncPacket.handle());
        // Immersive Aeronautics: one global portal at a time
        registrar.playToClient(ImmPtlNetworking.GlobalPortalDeltaPacket.TYPE, ImmPtlNetworking.GlobalPortalDeltaPacket.CODEC, (packet, iPayloadContext) -> packet.handle());

        registrar.playToClient(ImmPtlNetworking.PortalSyncPacket.TYPE, ImmPtlNetworking.PortalSyncPacket.CODEC, (p, c) ->
                p.handle());

        final PayloadRegistrar redirector = event.registrar("i");
        redirector.playToClient(PacketRedirection.Payload.TYPE, PacketRedirection.Payload.CODEC, (p, c) -> p.handle((ClientGamePacketListener) c.listener()));
    }
}
