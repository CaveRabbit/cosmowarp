package dev.waco0311.cosmowarp.network;

import dev.waco0311.cosmowarp.Cosmonauticswarpdrive;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

// Sent when a saved-location row is clicked; server copies that point's dim/pos in as the
// current target (see CreativeDriveBlockEntity#selectSavedPoint). No BlockPos: resolved via the
// player's open menu server-side.
public record CreativeDriveSelectPayload(UUID id) implements CustomPacketPayload {

    public static final Type<CreativeDriveSelectPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Cosmonauticswarpdrive.MODID, "creative_drive_select"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CreativeDriveSelectPayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, CreativeDriveSelectPayload::id,
            CreativeDriveSelectPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
