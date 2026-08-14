package org.yanbwe.modularshootpanel.network;

import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Client-to-server install request packet.
 *
 * <p>Sent by the client when the player asks to install a plugin onto a gun.
 * The {@code gunUuid} picks the gun instance, {@code preferredTypeId} lets the
 * client hint at a preferred plugin type id (empty to let the server decide),
 * and {@code creativePluginStack} carries a concrete item stack in Creative
 * mode so the server can install the exact plugin it references.</p>
 *
 * <p><b>Note:</b> {@code creativePluginStack} is only populated in Creative
 * mode. In Survival the client leaves it empty; the server instead derives
 * the material directly from the player's carried item, so a hacked client
 * cannot fabricate a plugin stack for free installs.</p>
 *
 * @param gunUuid           the uuid of the gun instance to install onto
 * @param preferredTypeId   optional preferred plugin type id
 * @param creativePluginStack the plugin stack carried in Creative mode (empty otherwise)
 */
public record InstallRequestPacket(
        UUID gunUuid,
        Optional<ResourceLocation> preferredTypeId,
        Optional<ItemStack> creativePluginStack) implements CustomPacketPayload {

    /** Payload identifier: {@code modularshootpanel:install_request}. */
    public static final CustomPacketPayload.Type<InstallRequestPacket> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath("modularshootpanel", "install_request"));

    /**
     * Stream codec for {@link InstallRequestPacket}.
     *
     * <p>Serializes the gun uuid, the optional plugin type id, and the
     * optional creative plugin stack. The {@link ItemStack} uses
     * {@link ItemStack#OPTIONAL_STREAM_CODEC}, which writes an empty/missing
     * stack as a single sentinel byte.</p>
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, InstallRequestPacket> STREAM_CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC, InstallRequestPacket::gunUuid,
                    ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC), InstallRequestPacket::preferredTypeId,
                    ByteBufCodecs.optional(ItemStack.OPTIONAL_STREAM_CODEC), InstallRequestPacket::creativePluginStack,
                    InstallRequestPacket::new);

    /**
     * {@return the payload type identifier used by NeoForge to route this packet}
     */
    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}