package dev.waco0311.cosmowarp.network;

import dev.waco0311.cosmowarp.Cosmonauticswarpdrive;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Sent whenever the player edits an XYZ field or picks a dimension tab in the Creative Drive GUI.
 * No BlockPos-of-the-drive here, same reasoning as WarpDriveSimpleActionPayload: the server
 * resolves the target block entity from the player's currently open menu.
 */
public record CreativeDriveSetTargetPayload(ResourceKey<Level> dimension, BlockPos pos) implements CustomPacketPayload {

    public static final Type<CreativeDriveSetTargetPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Cosmonauticswarpdrive.MODID, "creative_drive_set_target"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CreativeDriveSetTargetPayload> STREAM_CODEC = StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION), CreativeDriveSetTargetPayload::dimension,
            BlockPos.STREAM_CODEC, CreativeDriveSetTargetPayload::pos,
            CreativeDriveSetTargetPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
