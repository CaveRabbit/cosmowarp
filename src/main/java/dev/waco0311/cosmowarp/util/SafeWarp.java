package dev.waco0311.cosmowarp.util;

import dev.waco0311.cosmowarp.Config;
import dev.waco0311.cosmowarp.Cosmonauticswarpdrive;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * Wraps dev.egg.SubLevelWarper.WarpSubLevel() so players sitting in a seat can be put back on it.
 *
 * Dimensional Sable's TeleportEntity() calls Entity#unRide() on everything before moving it, so
 * every rider is dropped. The seat entity IS carried over (same UUID, mapped into the new plot) but
 * ends up empty, and Create's SeatEntity discards itself on its next tick without a passenger.
 *
 * Re-seating in the same tick as the warp froze/flung the client (the client doesn't have the
 * new sub-level yet, so the riding player is projected through garbage). So the re-seat is
 * DELAYED by Config.RESEAT_DELAY_TICKS: we remember who sat where (and what type of vehicle), and later
 * either reuse the surviving vehicle or spawn a fresh one of the same type at the same spot --
 * the same thing Create's SeatBlock.sitDown() does. Gated by Config.RESEAT_RIDERS.
 */
@EventBusSubscriber(modid = Cosmonauticswarpdrive.MODID)
public final class SafeWarp {

    private SafeWarp() {}

    private record Ride(UUID rider, UUID vehicle) {}

    private static final class PendingReseat {
        final UUID rider;
        final UUID vehicleId;
        final EntityType<?> vehicleType;
        final ResourceKey<Level> dimension;
        final Vec3 pos;
        int ticksLeft = Config.RESEAT_DELAY_TICKS.get();

        PendingReseat(UUID rider, UUID vehicleId, EntityType<?> vehicleType, ResourceKey<Level> dimension, Vec3 pos) {
            this.rider = rider;
            this.vehicleId = vehicleId;
            this.vehicleType = vehicleType;
            this.dimension = dimension;
            this.pos = pos;
        }
    }

    private static final List<PendingReseat> PENDING = new ArrayList<>();

    public static void warp(ServerSubLevel subLevel, ServerLevel destLevel, Vector3d destPos) {
        if (!Config.RESEAT_RIDERS.get()) {
            dev.egg.dimensionalsable.SubLevelWarper.warpConnectedSubLevels(subLevel, destLevel, destPos);
            return;
        }

        List<Ride> rides = captureRides(subLevel.getLevel());

        dev.egg.dimensionalsable.SubLevelWarper.warpConnectedSubLevels(subLevel, destLevel, destPos);

        // Where did each seat end up? Remember it, but don't touch the player yet.
        for (Ride ride : rides) {
            Entity vehicle = destLevel.getEntity(ride.vehicle());
            if (vehicle == null || vehicle.isRemoved()) continue;
            PENDING.add(new PendingReseat(ride.rider(), ride.vehicle(), vehicle.getType(),
                    destLevel.dimension(), vehicle.position()));
        }
    }

    private static List<Ride> captureRides(ServerLevel level) {
        List<Ride> rides = new ArrayList<>();
        ServerSubLevelContainer container = ServerSubLevelContainer.getContainer(level);
        if (container == null) return rides;

        for (ServerPlayer player : level.players()) {
            Entity vehicle = player.getVehicle();
            if (vehicle == null) continue;
            // Seats on a ship live in plot coordinates, so a plot exists at their chunk.
            if (container.getPlot(new ChunkPos(vehicle.blockPosition())) == null) continue;
            rides.add(new Ride(player.getUUID(), vehicle.getUUID()));
        }
        return rides;
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) return;
        MinecraftServer server = event.getServer();

        Iterator<PendingReseat> it = PENDING.iterator();
        while (it.hasNext()) {
            PendingReseat p = it.next();
            if (--p.ticksLeft > 0) continue;
            it.remove();
            try {
                reseat(server, p);
            } catch (Exception e) {
                Cosmonauticswarpdrive.LOGGER.warn("cosmowarp: could not re-seat rider after warp", e);
            }
        }
    }

    private static void reseat(MinecraftServer server, PendingReseat p) {
        ServerPlayer player = server.getPlayerList().getPlayer(p.rider);
        ServerLevel level = server.getLevel(p.dimension);
        if (player == null || level == null || !player.isAlive()) return;
        if (player.isPassenger() || player.level() != level) return;

        // Reuse the old seat if it somehow survived, otherwise spawn a fresh one of the same type
        // at the same spot (what SeatBlock.sitDown() does).
        Entity vehicle = level.getEntity(p.vehicleId);
        if (vehicle == null || vehicle.isRemoved()) {
            if (level.getBlockState(BlockPos.containing(p.pos)).isAir()) return; // seat block is gone
            vehicle = p.vehicleType.create(level);
            if (vehicle == null) return;
            vehicle.setPos(p.pos);
            level.addFreshEntity(vehicle);
        }
        player.startRiding(vehicle, true);
    }
}
