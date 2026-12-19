package dev.waco0311.cosmowarp.network;

import dev.waco0311.cosmowarp.Cosmonauticswarpdrive;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

// No BlockPos: resolved via the player's open menu server-side. See WarpDriveSimpleActionPayload.
public record CreativeDriveSimpleActionPayload(Action action) implements CustomPacketPayload {

    public enum Action { SAVE, GO }

    public static final Type<CreativeDriveSimpleActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Cosmonauticswarpdrive.MODID, "creative_drive_simple_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CreativeDriveSimpleActionPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.idMapper(id -> Action.values()[id], Action::ordinal), CreativeDriveSimpleActionPayload::action,
            CreativeDriveSimpleActionPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
