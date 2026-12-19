package dev.waco0311.cosmowarp.network;

import dev.waco0311.cosmowarp.Cosmonauticswarpdrive;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * Server -> client, once a second while in Deep Hyperspace: where every celestial body is, already
 * divided by the Deep Hyperspace scale (so x/z/roi/radius are in Deep Hyperspace blocks).
 * roi < 0 means "infinite" (the star).
 */
public record HyperNavPayload(List<Entry> bodies) implements CustomPacketPayload {

    public record Entry(String name, double x, double z, double roi, double radius) {}

    public static final Type<HyperNavPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Cosmonauticswarpdrive.MODID, "hyper_nav"));

    public static final StreamCodec<RegistryFriendlyByteBuf, HyperNavPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeVarInt(payload.bodies().size());
                for (Entry e : payload.bodies()) {
                    buf.writeUtf(e.name());
                    buf.writeDouble(e.x());
                    buf.writeDouble(e.z());
                    buf.writeDouble(e.roi());
                    buf.writeDouble(e.radius());
                }
            },
            buf -> {
                int n = buf.readVarInt();
                List<Entry> list = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    list.add(new Entry(buf.readUtf(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble()));
                }
                return new HyperNavPayload(list);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
