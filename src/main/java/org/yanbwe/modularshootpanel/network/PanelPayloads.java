package org.yanbwe.modularshootpanel.network;

import org.yanbwe.modularshootpanel.ModularShootPanel;
import org.yanbwe.modularshootpanel.client.PanelClientNetHandler;
import org.yanbwe.modularshootpanel.server.PanelRequestProcessor;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.handling.IPayloadHandler;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Central registration of all {@link net.minecraft.network.protocol.common.custom.CustomPacketPayload
 * custom payloads} for ModularShoot: Panel, wired through NeoForge 1.21.1's
 * {@link RegisterPayloadHandlersEvent} + {@link PayloadRegistrar} system.
 *
 * <p>This class is auto-registered on the <em>mod event bus</em> via
 * {@link EventBusSubscriber}, so the main mod class does not need to
 * reference it — the {@link #onRegisterPayloads(RegisterPayloadHandlersEvent)}
 * method is discovered and invoked reflectively by NeoForge.</p>
 *
 * <p><b>Protocol version:</b> all payloads are registered under version
 * {@value #PROTOCOL_VERSION}. On Neo-to-Neo connections the handshake
 * requires both sides to agree on this version; on vanilla/FML connections
 * the version is ignored. Bump this constant whenever a payload's wire format
 * changes in a backwards-incompatible way.</p>
 *
 * <p><b>Threading:</b> {@link PayloadRegistrar} wraps every handler so it
 * executes on the main game thread by default, so server-side handlers may
 * safely touch world/player state. Client-side handlers that run UI updates
 * are additionally dispatched via {@link IPayloadContext#enqueueWork(Runnable)}.</p>
 */
@EventBusSubscriber(modid = ModularShootPanel.MODID)
public final class PanelPayloads {

    /** Network protocol version shared by all ModularShoot: Panel payloads. */
    public static final String PROTOCOL_VERSION = "1";

    private PanelPayloads() {}

    /**
     * Registers every ModularShoot: Panel payload with NeoForge's network
     * registry.
     *
     * <p>Fired on the mod event bus during network setup. A fresh
     * {@link PayloadRegistrar} is obtained from the event (scoped to
     * {@link #PROTOCOL_VERSION}) and used to register each payload with its
     * type, {@link net.minecraft.network.codec.StreamCodec}, and handler.</p>
     *
     * @param event the payload-registration event
     */
    @SubscribeEvent
    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PROTOCOL_VERSION);
        // C → S (client-to-server)
        registrar.playToServer(InstallRequestPacket.TYPE, InstallRequestPacket.STREAM_CODEC, handleInstall());
        registrar.playToServer(UninstallRequestPacket.TYPE, UninstallRequestPacket.STREAM_CODEC, handleUninstall());
        // S → C (server-to-client)
        registrar.playToClient(InstallResultPacket.TYPE, InstallResultPacket.STREAM_CODEC, handleInstallResult());
        registrar.playToClient(UninstallResultPacket.TYPE, UninstallResultPacket.STREAM_CODEC, handleUninstallResult());
    }

    /**
     * Builds the handler for {@link InstallRequestPacket}.
     *
     * <p>Obtains the sending {@link ServerPlayer} from the packet context and
     * delegates to
     * {@link PanelRequestProcessor#handleInstall(ServerPlayer, InstallRequestPacket, IPayloadContext)}.</p>
     *
     * @return the payload handler
     */
    private static IPayloadHandler<InstallRequestPacket> handleInstall() {
        return (payload, context) ->
                PanelRequestProcessor.handleInstall((ServerPlayer) context.player(), payload, context);
    }

    /**
     * Builds the handler for {@link UninstallRequestPacket}.
     *
     * <p>Obtains the sending {@link ServerPlayer} from the packet context and
     * delegates to
     * {@link PanelRequestProcessor#handleUninstall(ServerPlayer, UninstallRequestPacket, IPayloadContext)}.</p>
     *
     * @return the payload handler
     */
    private static IPayloadHandler<UninstallRequestPacket> handleUninstall() {
        return (payload, context) ->
                PanelRequestProcessor.handleUninstall((ServerPlayer) context.player(), payload, context);
    }

    /**
     * Builds the handler for {@link InstallResultPacket}.
     *
     * <p>Runs the client-side result handling on the main client thread via
     * {@link IPayloadContext#enqueueWork(Runnable)},
     * delegating to {@link PanelClientNetHandler#handleInstallResult}.</p>
     *
     * @return the payload handler
     */
    private static IPayloadHandler<InstallResultPacket> handleInstallResult() {
        return (payload, context) ->
                context.enqueueWork(() -> PanelClientNetHandler.handleInstallResult(payload, context));
    }

    /**
     * Builds the handler for {@link UninstallResultPacket}.
     *
     * <p>Runs the client-side result handling on the main client thread via
     * {@link IPayloadContext#enqueueWork(Runnable)},
     * delegating to {@link PanelClientNetHandler#handleUninstallResult}.</p>
     *
     * @return the payload handler
     */
    private static IPayloadHandler<UninstallResultPacket> handleUninstallResult() {
        return (payload, context) ->
                context.enqueueWork(() -> PanelClientNetHandler.handleUninstallResult(payload, context));
    }
}
