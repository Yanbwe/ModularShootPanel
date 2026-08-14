package org.yanbwe.modularshootpanel.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server-to-client install-result packet.
 *
 * <p>Sent by the server in reply to an {@link InstallRequestPacket}, carrying
 * whether the install succeeded and a human-readable message to show the
 * player (success or failure reason).</p>
 *
 * @param success  whether the install succeeded
 * @param message  feedback message (success or failure reason)
 */
public record InstallResultPacket(boolean success, Component message) implements CustomPacketPayload {

    /** Payload identifier: {@code modularshootpanel:install_result}. */
    public static final CustomPacketPayload.Type<InstallResultPacket> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath("modularshootpanel", "install_result"));

    /**
     * Stream codec for {@link InstallResultPacket}, serializing the success
     * flag followed by the message {@link Component}.
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, InstallResultPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BOOL, InstallResultPacket::success,
                    ComponentSerialization.STREAM_CODEC, InstallResultPacket::message,
                    InstallResultPacket::new);

    /**
     * {@return the payload type identifier used by NeoForge to route this packet}
     */
    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
