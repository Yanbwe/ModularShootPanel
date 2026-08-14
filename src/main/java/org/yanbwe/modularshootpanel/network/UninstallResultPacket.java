package org.yanbwe.modularshootpanel.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server-to-client uninstall-result packet.
 *
 * <p>Sent by the server in reply to an {@link UninstallRequestPacket},
 * carrying whether the uninstall succeeded and a human-readable message to
 * show the player.</p>
 *
 * @param success  whether the uninstall succeeded
 * @param message  feedback message (success or failure reason)
 */
public record UninstallResultPacket(boolean success, Component message) implements CustomPacketPayload {

    /** Payload identifier: {@code modularshootpanel:uninstall_result}. */
    public static final CustomPacketPayload.Type<UninstallResultPacket> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath("modularshootpanel", "uninstall_result"));

    /**
     * Stream codec for {@link UninstallResultPacket}, serializing the success
     * flag followed by the message {@link Component}.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, UninstallResultPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL, UninstallResultPacket::success,
                    ComponentSerialization.STREAM_CODEC, UninstallResultPacket::message,
                    UninstallResultPacket::new);

    /**
     * {@return the payload type identifier used by NeoForge to route this packet}
     */
    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
