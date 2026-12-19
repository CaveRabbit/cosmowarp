package dev.waco0311.cosmowarp.network;

import dev.waco0311.cosmowarp.Cosmonauticswarpdrive;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server -> client: Hyper Drive screen effects for players on the ship.
 * phase: see the PHASE_* constants. ticks: charge length (only used by the CHARGE phases).
 */
public record HyperFxPayload(BlockPos sourcePos, int phase, int ticks) implements CustomPacketPayload {

    public static final int PHASE_CHARGE_ENTER = 0;
    public static final int PHASE_CHARGE_EXIT = 1;
    public static final int PHASE_CANCEL = 2;
    public static final int PHASE_JUMP = 3;

    public static final Type<HyperFxPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Cosmonauticswarpdrive.MODID, "hyper_fx"));

    public static final StreamCodec<RegistryFriendlyByteBuf, HyperFxPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, HyperFxPayload::sourcePos,
            ByteBufCodecs.VAR_INT, HyperFxPayload::phase,
            ByteBufCodecs.VAR_INT, HyperFxPayload::ticks,
            HyperFxPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
