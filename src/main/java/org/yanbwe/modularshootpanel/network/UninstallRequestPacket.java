package org.yanbwe.modularshootpanel.network;

import java.util.UUID;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client-to-server uninstall request packet.
 *
 * <p>Sent by the client when the player asks to remove a plugin from a gun.
 * Both {@code gunUuid} and {@code pluginUuid} are required so the server can
 * resolve the exact plugin instance to uninstall.</p>
 *
 * @param gunUuid    the uuid of the gun instance to uninstall from
 * @param pluginUuid the uuid of the plugin instance to uninstall
 */
public record UninstallRequestPacket(UUID gunUuid, UUID pluginUuid) implements CustomPacketPayload {

    /** Payload identifier: {@code modularshootpanel:uninstall_request}. */
    public static final CustomPacketPayload.Type<UninstallRequestPacket> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath("modularshootpanel", "uninstall_request"));

    /**
     * Stream codec for {@link UninstallRequestPacket}.
     *
     * <p>Serializes the gun uuid followed by the plugin uuid.</p>
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, UninstallRequestPacket> STREAM_CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC, UninstallRequestPacket::gunUuid,
                    UUIDUtil.STREAM_CODEC, UninstallRequestPacket::pluginUuid,
                    UninstallRequestPacket::new);

    /**
     * {@return the payload type identifier used by NeoForge to route this packet}
     */
    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
