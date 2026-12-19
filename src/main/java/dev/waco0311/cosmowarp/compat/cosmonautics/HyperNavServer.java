package dev.waco0311.cosmowarp.compat.cosmonautics;

import dev.waco0311.cosmowarp.Cosmonauticswarpdrive;
import dev.waco0311.cosmowarp.network.HyperNavPayload;
import dev.waco0311.cosmowarp.world.ModDimensions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/** Once a second, tells everyone in Deep Hyperspace where the planets are (see HyperNavPayload). */
@EventBusSubscriber(modid = Cosmonauticswarpdrive.MODID)
public final class HyperNavServer {

    private HyperNavServer() {}

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 0) return;
        ServerLevel deep = server.getLevel(ModDimensions.HYPERSPACE_DEEP);
        if (deep == null || deep.players().isEmpty()) return;

        double scale = ModDimensions.scaleOf(ModDimensions.HYPERSPACE_DEEP);
        List<HyperNavPayload.Entry> entries = new ArrayList<>();
        for (DeepSpaceBridge.Body b : DeepSpaceBridge.bodies(server)) {
            entries.add(new HyperNavPayload.Entry(b.name(), b.x() / scale, b.z() / scale,
                    b.roi() < 0 ? -1 : b.roi() / scale, b.radius() / scale));
        }
        HyperNavPayload payload = new HyperNavPayload(entries);
        for (ServerPlayer p : deep.players()) {
            PacketDistributor.sendToPlayer(p, payload);
            // Seated players live in plot coordinates: project them out first.
            net.minecraft.world.phys.Vec3 pos = dev.ryanhcode.sable.companion.SableCompanion.INSTANCE
                    .projectOutOfSubLevel(deep, p.position());
            DeepSpaceBridge.sendPreviewPosition(server, p, pos.x * scale, 0.0, pos.z * scale);
        }
    }
}
