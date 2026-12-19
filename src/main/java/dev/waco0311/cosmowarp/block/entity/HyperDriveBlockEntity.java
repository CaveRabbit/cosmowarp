package dev.waco0311.cosmowarp.block.entity;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.waco0311.cosmowarp.Config;
import dev.waco0311.cosmowarp.compat.cosmonautics.DeepSpaceBridge;
import dev.waco0311.cosmowarp.network.HyperFxPayload;
import dev.waco0311.cosmowarp.network.ModNetworking;
import dev.waco0311.cosmowarp.util.SafeWarp;
import dev.waco0311.cosmowarp.world.ModDimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Hyper Drive: opens a "gate" ahead of the ship, charges for Config.HYPER_CHARGE_TICKS, then jumps
 * the whole structure into Hyperspace (X/Z / 100) or back out (X/Z * 100).
 *
 * Effects during the charge (all server-driven, visible to everyone nearby):
 *  - a ring of particles in front of the ship (drive FACING = forward) that grows, spins and
 *    gets denser; streams of particles flow from the ship into it; a vortex pulls in for the
 *    last second
 *  - rising charge sounds, a countdown on the action bar of players on the ship
 * Personal effects for players on the ship are sent as HyperFxPayload (screen distortion shader,
 * camera shake, white flash on the jump) -- see HyperFxClient.
 *
 * originDimension / originPos / entryPos / cooldown are saved BEFORE the warp: Dimensional Sable
 * copies block entity NBT into the rebuilt structure, so the drive on the arriving ship inherits
 * them. The charge itself is transient (never persisted): the client effect auto-expires anyway.
 */
public class HyperDriveBlockEntity extends BlockEntity implements net.minecraft.world.MenuProvider {

    /** Stay inside the vanilla world border (30M) with some margin. */
    private static final double MAX_COORD = 29_000_000.0;

    /**
     * If the ship is still within this many blocks (horizontally) of where it arrived in
     * Hyperspace, the exit jump snaps back to the exact original position instead of scaling.
     * Without this, the tiny drift every ship has after a rebuild (~1-2 blocks) comes out x100.
     */
    private static final double SNAP_RADIUS = 4.0;

    /** Gate distance in front of the ship's hull, in blocks. */
    private static final double GATE_GAP = 6.0;

    @Nullable
    private ResourceKey<Level> originDimension;
    @Nullable
    private Vec3 originPos;   // ship pose in the origin dimension, before entering
    @Nullable
    private Vec3 entryPos;    // ship pose in Hyperspace, right after entering

    private int cooldownTicks = 0;

    // Deep Space round trip (see DeepSpaceBridge): the orbit we left, and the off-plane height.
    @Nullable
    private byte[] deepOrbit;
    private double deepSolarY;

    // --- transient charge state ---
    private int chargeTotal = 0;
    private int chargeRemaining = 0;
    private boolean chargeExiting = false;
    private List<UUID> fxPlayers = List.of();
    private boolean lastPowered = false;

    public HyperDriveBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    // --- FE buffer (same pattern as WarpDriveBlockEntity) ---------------------------------------

    public static long jumpCostFE() {
        return Config.HYPER_COST_FE.get();
    }

    private final SyncingEnergyStorage energyStorage;
    {
        int cap = (int) Math.max(1, Math.min(Integer.MAX_VALUE, jumpCostFE()));
        energyStorage = new SyncingEnergyStorage(cap, cap, cap);
    }

    private class SyncingEnergyStorage extends net.neoforged.neoforge.energy.EnergyStorage {
        SyncingEnergyStorage(int capacity, int maxReceive, int maxExtract) {
            super(capacity, maxReceive, maxExtract);
        }

        @Override
        public int receiveEnergy(int toReceive, boolean simulate) {
            int received = super.receiveEnergy(toReceive, simulate);
            if (!simulate && received > 0) syncToClient();
            return received;
        }

        @Override
        public int extractEnergy(int toExtract, boolean simulate) {
            int extracted = super.extractEnergy(toExtract, simulate);
            if (!simulate && extracted > 0) syncToClient();
            return extracted;
        }

        void setStoredEnergy(int value) {
            this.energy = Math.max(0, Math.min(value, this.getMaxEnergyStored()));
        }
    }

    public net.neoforged.neoforge.energy.EnergyStorage getEnergyStorage() {
        return energyStorage;
    }

    private boolean hasEnoughEnergy() {
        return jumpCostFE() <= 0 || energyStorage.getEnergyStored() >= jumpCostFE();
    }

    // --- GUI ----------------------------------------------------------------------------------

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.cosmowarp.hyper_drive");
    }

    @Override
    public net.minecraft.world.inventory.AbstractContainerMenu createMenu(int containerId,
            net.minecraft.world.entity.player.Inventory playerInventory, net.minecraft.world.entity.player.Player player) {
        syncToClient();
        return new dev.waco0311.cosmowarp.menu.HyperDriveMenu(containerId, playerInventory, worldPosition);
    }

    // Read by HyperDriveScreen on the client (kept current by syncToClient()).
    public int getChargeRemaining() { return chargeRemaining; }
    public int getChargeTotal() { return chargeTotal; }
    public int getCooldownTicks() { return cooldownTicks; }
    @Nullable
    public ResourceKey<Level> getOriginDimension() { return originDimension; }

    private void syncToClient() {
        if (level == null || isRemoved()) return;
        setChanged();
        if (level.isClientSide) return;
        // Inside a Sable plot that no longer exists (e.g. right after this ship was warped away),
        // sendBlockUpdated throws "Cannot change blocks in nonexistent plot holder".
        if (findLevelPlot() == null && level.getBlockEntity(worldPosition) != this) return;
        try {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        } catch (UnsupportedOperationException ignored) {
            // plot torn down mid-tick: nothing to sync
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        // transient charge state, only for the GUI
        tag.putInt("ChargeRemaining", chargeRemaining);
        tag.putInt("ChargeTotal", chargeTotal);
        return tag;
    }

    @Override
    public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    public enum JumpResult {
        CHARGING_ENTER,
        CHARGING_EXIT,
        ALREADY_CHARGING,
        COOLDOWN,
        NOT_PHYSICALIZED,
        INVALID_DESTINATION,
        NOT_ENOUGH_POWER,
        EXIT_BLOCKED
    }

    public boolean inHyperspace() {
        return level != null && ModDimensions.isHyperspace(level.dimension());
    }

    public boolean isCharging() {
        return chargeRemaining > 0;
    }

    public Component statusMessage() {
        if (isCharging()) {
            return Component.translatable("message.cosmowarp.hyper.countdown", (chargeRemaining + 19) / 20);
        }
        if (cooldownTicks > 0) {
            return Component.translatable("message.cosmowarp.hyper.cooldown", (cooldownTicks + 19) / 20);
        }
        if (inHyperspace()) {
            String origin = originDimension != null ? originDimension.location().toString() : "minecraft:overworld";
            return Component.translatable("message.cosmowarp.hyper.status_inside", origin);
        }
        return Component.translatable("message.cosmowarp.hyper.status_outside");
    }

    /** Redstone: a rising edge starts a jump, same as sneak + right-click. */
    public void onRedstone(boolean powered) {
        if (powered && !lastPowered) beginJump();
        lastPowered = powered;
    }

    // ------------------------------------------------------------------------------------------
    // Charge
    // ------------------------------------------------------------------------------------------

    public JumpResult beginJump() {
        if (!(level instanceof ServerLevel serverLevel)) return JumpResult.INVALID_DESTINATION;
        if (isCharging()) return JumpResult.ALREADY_CHARGING;
        if (cooldownTicks > 0) return JumpResult.COOLDOWN;
        if (findServerSubLevel() == null) return JumpResult.NOT_PHYSICALIZED;
        if (!hasEnoughEnergy()) return JumpResult.NOT_ENOUGH_POWER;

        boolean exiting = inHyperspace();
        ResourceKey<Level> destKey = exiting
                ? (originDimension != null ? originDimension : Level.OVERWORLD)
                : (DeepSpaceBridge.isDeepSpace(serverLevel) ? ModDimensions.HYPERSPACE_DEEP : ModDimensions.HYPERSPACE);
        if (serverLevel.getServer().getLevel(destKey) == null) return JumpResult.INVALID_DESTINATION;

        chargeTotal = Config.HYPER_CHARGE_TICKS.get();
        chargeRemaining = chargeTotal;
        chargeExiting = exiting;

        List<ServerPlayer> onShip = findPlayersOnShip();
        fxPlayers = onShip.stream().map(Entity::getUUID).toList();
        ModNetworking.sendHyperFx(onShip, worldPosition,
                exiting ? HyperFxPayload.PHASE_CHARGE_EXIT : HyperFxPayload.PHASE_CHARGE_ENTER, chargeTotal);

        Vec3 c = shipCenterWorld();
        if (c != null) {
            sound(serverLevel, c, SoundEvents.BEACON_ACTIVATE, 2.0f, exiting ? 1.3f : 0.6f);
            sound(serverLevel, c, SoundEvents.PORTAL_TRIGGER, 0.5f, exiting ? 1.6f : 0.8f);
        }
        syncToClient();
        return exiting ? JumpResult.CHARGING_EXIT : JumpResult.CHARGING_ENTER;
    }

    /**
     * Keeps the blockstate (phase / exit) in step with the drive, so the model shows idle /
     * charging / cooldown in violet (normal space) or cyan (in Hyperspace, next jump = exit).
     * Checked every tick but only writes when something changed. Also fixes up the state on the
     * rebuilt drive after a warp (the copied state would still say CHARGING).
     */
    private void updateVisualState() {
        if (level == null || isRemoved()) return;
        BlockState state = getBlockState();
        if (!state.hasProperty(dev.waco0311.cosmowarp.block.HyperDriveBlock.PHASE)) return;
        dev.waco0311.cosmowarp.block.HyperDrivePhase phase = isCharging()
                ? dev.waco0311.cosmowarp.block.HyperDrivePhase.CHARGING
                : cooldownTicks > 0 ? dev.waco0311.cosmowarp.block.HyperDrivePhase.COOLDOWN
                : dev.waco0311.cosmowarp.block.HyperDrivePhase.IDLE;
        boolean exit = inHyperspace();
        if (state.getValue(dev.waco0311.cosmowarp.block.HyperDriveBlock.PHASE) == phase
                && state.getValue(dev.waco0311.cosmowarp.block.HyperDriveBlock.EXIT) == exit) return;
        if (level.getBlockEntity(worldPosition) != this) return; // plot torn down / moved
        try {
            level.setBlock(worldPosition, state
                    .setValue(dev.waco0311.cosmowarp.block.HyperDriveBlock.PHASE, phase)
                    .setValue(dev.waco0311.cosmowarp.block.HyperDriveBlock.EXIT, exit),
                    net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        } catch (UnsupportedOperationException ignored) {
            // Sable plot gone mid-tick
        }
    }

    /** Called every server tick (see HyperDriveBlock#getTicker). */
    public void tick() {
        if (!(level instanceof ServerLevel serverLevel)) return;
        updateVisualState();

        if (cooldownTicks > 0) {
            cooldownTicks--;
            if (cooldownTicks % 20 == 0) syncToClient();
        }
        if (!isCharging()) return;

        if (findServerSubLevel() == null) {
            cancelCharge(serverLevel);
            return;
        }

        chargeRemaining--;
        if (chargeRemaining % 10 == 0) syncToClient();
        int elapsed = chargeTotal - chargeRemaining;
        float progress = chargeTotal > 0 ? (float) elapsed / chargeTotal : 1f;

        spawnGateParticles(serverLevel, progress);
        chargeSounds(serverLevel, elapsed, progress);

        if (chargeRemaining % 20 == 0 && chargeRemaining > 0) {
            Component msg = Component.translatable("message.cosmowarp.hyper.countdown", chargeRemaining / 20);
            for (ServerPlayer p : fxPlayersOnline(serverLevel)) p.displayClientMessage(msg, true);
        }

        if (chargeRemaining <= 0) {
            executeJump(serverLevel);
        }
    }

    private void cancelCharge(ServerLevel serverLevel) {
        List<ServerPlayer> players = fxPlayersOnline(serverLevel);
        ModNetworking.sendHyperFx(players, worldPosition, HyperFxPayload.PHASE_CANCEL, 0);
        Component msg = Component.translatable("message.cosmowarp.hyper.cancelled");
        for (ServerPlayer p : players) p.displayClientMessage(msg, true);
        chargeRemaining = 0;
        fxPlayers = List.of();
        syncToClient();
    }

    private void chargeSounds(ServerLevel serverLevel, int elapsed, float progress) {
        Vec3 c = shipCenterWorld();
        if (c == null) return;
        if (elapsed % 10 == 0) {
            sound(serverLevel, c, SoundEvents.RESPAWN_ANCHOR_CHARGE, 1.2f, 0.5f + 1.5f * progress);
        }
        if (chargeRemaining <= 20 && chargeRemaining % 4 == 0) {
            sound(serverLevel, c, SoundEvents.BEACON_POWER_SELECT, 1.5f, 0.8f + progress);
        }
        if (elapsed % 40 == 0) {
            sound(serverLevel, c, SoundEvents.BEACON_AMBIENT, 2.0f, chargeExiting ? 1.4f : 0.7f);
        }
    }

    // ------------------------------------------------------------------------------------------
    // Gate particles
    // ------------------------------------------------------------------------------------------

    /** Ship geometry in plot-local space, or null if not physicalized. */
    private record Frame(Vec3 center, double radius, double fx, double fz) {
        Vec3 gateCenter() {
            return center.add(fx * (radius + GATE_GAP), 0, fz * (radius + GATE_GAP));
        }

        /** A point on the gate plane: u = horizontal perpendicular, v = up. */
        Vec3 onGate(double u, double v) {
            Vec3 g = gateCenter();
            return new Vec3(g.x - fz * u, g.y + v, g.z + fx * u);
        }
    }

    @Nullable
    private Frame frame() {
        LevelPlot plot = findLevelPlot();
        if (plot == null) return null;
        BoundingBox3ic b = plot.getBoundingBox();
        Vec3 center = new Vec3((b.minX() + b.maxX()) / 2.0 + 0.5, (b.minY() + b.maxY()) / 2.0 + 0.5,
                (b.minZ() + b.maxZ()) / 2.0 + 0.5);
        double radius = Math.max(b.width(), b.length()) / 2.0;
        Direction facing = getBlockState().hasProperty(HorizontalDirectionalBlock.FACING)
                ? getBlockState().getValue(HorizontalDirectionalBlock.FACING)
                : Direction.NORTH;
        return new Frame(center, radius, facing.getStepX(), facing.getStepZ());
    }

    private Vec3 out(Vec3 local) {
        return SableCompanion.INSTANCE.projectOutOfSubLevel(level, local);
    }

    @Nullable
    private Vec3 shipCenterWorld() {
        Frame f = frame();
        return f == null ? null : out(f.center());
    }

    private void spawnGateParticles(ServerLevel serverLevel, float progress) {
        Frame f = frame();
        if (f == null) return;

        double t = chargeTotal - chargeRemaining;
        double eased = 1 - Math.pow(1 - Math.min(1, progress * 1.4), 3);
        double ringR = (f.radius() + 2.0) * eased + 0.5;

        ParticleOptions ring = chargeExiting ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.END_ROD;
        ParticleOptions spark = ParticleTypes.ELECTRIC_SPARK;

        // 1) the ring itself -- denser as it charges
        int ringCount = 24 + (int) (48 * progress);
        for (int i = 0; i < ringCount; i++) {
            double a = (2 * Math.PI / ringCount) * i + t * 0.08;
            Vec3 p = out(f.onGate(Math.cos(a) * ringR, Math.sin(a) * ringR));
            serverLevel.sendParticles(ring, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }

        // 2) counter-rotating inner ring of sparks
        if (progress > 0.3) {
            int n = 16;
            double r2 = ringR * 0.7;
            for (int i = 0; i < n; i++) {
                double a = (2 * Math.PI / n) * i - t * 0.15;
                Vec3 p = out(f.onGate(Math.cos(a) * r2, Math.sin(a) * r2));
                serverLevel.sendParticles(spark, p.x, p.y, p.z, 1, 0, 0, 0, 0);
            }
        }

        // 3) streams flowing from the ship into the gate
        if (level.random.nextFloat() < 0.4 + 0.6 * progress) {
            Vec3 from = out(f.center().add((level.random.nextDouble() - 0.5) * f.radius(),
                    (level.random.nextDouble() - 0.5) * f.radius() * 0.5,
                    (level.random.nextDouble() - 0.5) * f.radius()));
            Vec3 to = out(f.gateCenter());
            Vec3 v = to.subtract(from).scale(0.05);
            serverLevel.sendParticles(ParticleTypes.REVERSE_PORTAL, from.x, from.y, from.z, 0, v.x, v.y, v.z, 1.0);
        }

        // 4) last second: vortex pulled into the gate centre
        if (chargeRemaining <= 20) {
            Vec3 g = out(f.gateCenter());
            for (int i = 0; i < 12; i++) {
                double a = level.random.nextDouble() * Math.PI * 2;
                double r = ringR * (1.0 + level.random.nextDouble());
                Vec3 p = out(f.onGate(Math.cos(a) * r, Math.sin(a) * r));
                Vec3 v = g.subtract(p).scale(0.12);
                serverLevel.sendParticles(ring, p.x, p.y, p.z, 0, v.x, v.y, v.z, 1.0);
            }
        }
    }

    private void abortJump(ServerLevel serverLevel, List<ServerPlayer> players, String messageKey) {
        ModNetworking.sendHyperFx(players, worldPosition, HyperFxPayload.PHASE_CANCEL, 0);
        Component msg = Component.translatable(messageKey);
        for (ServerPlayer p : players) p.displayClientMessage(msg, true);
        syncToClient();
    }

    /**
     * Lowest spot at or above {@code target} where the ship's bounding box (taken as an upright
     * cylinder-ish box: horizontal half-extent covers any yaw) has no solid blocks or lava.
     * Above the build limit counts as clear. Null only if the scan gives up.
     */
    @Nullable
    private Vector3d findClearExit(ServerLevel dest, Vector3d target) {
        LevelPlot plot = findLevelPlot();
        if (plot == null) return target;
        BoundingBox3ic b = plot.getBoundingBox();
        int halfW = (int) Math.ceil(Math.min(24, Math.max(b.maxX() - b.minX() + 1, b.maxZ() - b.minZ() + 1) * 0.71)) + 1;
        int halfH = (b.maxY() - b.minY() + 1) / 2 + 1;
        int top = dest.getMaxBuildHeight() - halfH - 1;
        int bottom = dest.getMinBuildHeight() + halfH + 1;

        // Entirely above the build limit: there can be no blocks up there, nothing to check.
        if (target.y - halfH > dest.getMaxBuildHeight()) return target;

        int y = Math.max(bottom, (int) Math.floor(target.y));
        if (y > top) return target; // overlaps the limit only from above: still all air
        for (int tries = 0; tries < 64; tries++) {
            if (y > top) {
                // Pushed up past the last full-height spot: just put it above the build limit.
                return new Vector3d(target.x, dest.getMaxBuildHeight() + halfH + 2, target.z);
            }
            if (isAreaClear(dest, (int) Math.floor(target.x), y, (int) Math.floor(target.z), halfW, halfH)) {
                return new Vector3d(target.x, y + (target.y - Math.floor(target.y)), target.z);
            }
            y += Math.max(4, halfH);
        }
        return null;
    }

    private static boolean isAreaClear(ServerLevel level, int cx, int cy, int cz, int halfW, int halfH) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dy = -halfH; dy <= halfH; dy++) {
            for (int dx = -halfW; dx <= halfW; dx++) {
                for (int dz = -halfW; dz <= halfW; dz++) {
                    p.set(cx + dx, cy + dy, cz + dz);
                    BlockState s = level.getBlockState(p);
                    if (s.isAir()) continue;
                    if (s.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) return false;
                    if (!s.getCollisionShape(level, p).isEmpty()) return false;
                }
            }
        }
        return true;
    }

    private void burst(ServerLevel lvl, Vec3 c, double r, ParticleOptions type) {
        int n = 64;
        for (int i = 0; i < n; i++) {
            double a = (2 * Math.PI / n) * i;
            double vx = Math.cos(a) * r * 0.08;
            double vz = Math.sin(a) * r * 0.08;
            lvl.sendParticles(type, c.x, c.y, c.z, 0, vx, 0.02, vz, 1.0);
        }
        lvl.sendParticles(ParticleTypes.SONIC_BOOM, c.x, c.y, c.z, 1, 0, 0, 0, 0);
        lvl.sendParticles(ParticleTypes.EXPLOSION, c.x, c.y, c.z, 6, r * 0.3, r * 0.2, r * 0.3, 0);
    }

    // ------------------------------------------------------------------------------------------
    // Jump
    // ------------------------------------------------------------------------------------------

    private void executeJump(ServerLevel serverLevel) {
        List<ServerPlayer> players = fxPlayersOnline(serverLevel);
        fxPlayers = List.of();
        boolean exiting = chargeExiting;

        ServerSubLevel subLevel = findServerSubLevel();
        Frame f = frame();
        if (subLevel == null || f == null) {
            ModNetworking.sendHyperFx(players, worldPosition, HyperFxPayload.PHASE_CANCEL, 0);
            return;
        }

        // Use the ship's own pose position, not this block's: WarpSubLevel() puts the POSE at
        // destPos, so scaling the drive's position would add (drive - pose offset) each jump --
        // and the exit jump multiplies that by 100.
        org.joml.Vector3dc pose = subLevel.logicalPose().position();
        Vec3 here = new Vec3(pose.x(), pose.y(), pose.z());

        double scale = ModDimensions.scaleOf(serverLevel.dimension());
        boolean fromDeepSpace = !exiting && DeepSpaceBridge.isDeepSpace(serverLevel);
        boolean toDeepSpace = exiting && serverLevel.dimension().equals(ModDimensions.HYPERSPACE_DEEP)
                && originDimension != null && originDimension.equals(DeepSpaceBridge.deepSpaceKey());
        boolean barelyMoved = originPos != null && entryPos != null
                && Math.hypot(here.x - entryPos.x, here.z - entryPos.z) <= SNAP_RADIUS;

        ServerLevel destLevel;
        Vector3d destPos;
        DeepSpaceBridge.Snapshot snapshot = null;
        if (toDeepSpace) {
            destLevel = serverLevel.getServer().getLevel(DeepSpaceBridge.deepSpaceKey());
            destPos = null; // decided by DeepSpaceBridge.release (a fresh instance's centre)
        } else if (exiting) {
            ResourceKey<Level> back = originDimension != null ? originDimension : Level.OVERWORLD;
            destLevel = serverLevel.getServer().getLevel(back);
            if (destLevel == null) destLevel = serverLevel.getServer().getLevel(Level.OVERWORLD);
            if (barelyMoved) {
                destPos = new Vector3d(originPos.x, here.y, originPos.z);
            } else {
                destPos = new Vector3d(clamp(here.x * scale), here.y, clamp(here.z * scale));
            }
        } else if (fromDeepSpace) {
            snapshot = DeepSpaceBridge.capture(serverLevel, here.x, here.z);
            if (snapshot == null) {
                ModNetworking.sendHyperFx(players, worldPosition, HyperFxPayload.PHASE_CANCEL, 0);
                return;
            }
            double deepScale = ModDimensions.scaleOf(ModDimensions.HYPERSPACE_DEEP);
            destLevel = serverLevel.getServer().getLevel(ModDimensions.HYPERSPACE_DEEP);
            destPos = new Vector3d(clamp(snapshot.solarX() / deepScale), hyperspaceY(here.y), clamp(snapshot.solarZ() / deepScale));
        } else {
            destLevel = serverLevel.getServer().getLevel(ModDimensions.HYPERSPACE);
            destPos = new Vector3d(here.x / scale, hyperspaceY(here.y), here.z / scale);
        }
        if (destLevel == null) {
            ModNetworking.sendHyperFx(players, worldPosition, HyperFxPayload.PHASE_CANCEL, 0);
            return;
        }

        // Landing in a normal dimension: don't put the ship inside terrain. Moved straight up
        // until the ship's bounding box is clear (or give up and stay in Hyperspace).
        if (!toDeepSpace && !ModDimensions.isHyperspace(destLevel.dimension())) {
            Vector3d clear = findClearExit(destLevel, destPos);
            if (clear == null) {
                abortJump(serverLevel, players, "message.cosmowarp.hyper.exit_blocked");
                return;
            }
            destPos = clear;
        }

        if (!hasEnoughEnergy()) {
            abortJump(serverLevel, players, "message.cosmowarp.hyper.not_enough_power");
            return;
        }
        if (jumpCostFE() > 0) energyStorage.extractEnergy((int) jumpCostFE(), false);

        // Values the Deep Space exit needs, read before they are cleared below.
        ResourceKey<Level> keepOrigin = originDimension;
        Vec3 keepOriginPos = originPos, keepEntryPos = entryPos;
        byte[] keepOrbit = deepOrbit;
        byte[] exitOrbit = barelyMoved ? deepOrbit : null;
        double exitSolarX = here.x * scale, exitSolarY = deepSolarY, exitSolarZ = here.z * scale;

        if (exiting) {
            originDimension = null;
            originPos = null;
            entryPos = null;
            deepOrbit = null;
            deepSolarY = 0;
        } else {
            originDimension = serverLevel.dimension();
            originPos = here;
            entryPos = new Vec3(destPos.x, destPos.y, destPos.z);
            if (snapshot != null) {
                deepOrbit = snapshot.orbit();
                deepSolarY = snapshot.solarY();
            }
        }
        cooldownTicks = Config.HYPER_COOLDOWN_TICKS.get();

        // Must be saved before the warp so the rebuilt drive inherits it (see class comment).
        setChanged();

        // Departure: shockwave at the gate, boom.
        Vec3 gate = out(f.gateCenter());
        ParticleOptions tint = exiting ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.END_ROD;
        burst(serverLevel, gate, f.radius() + 2, tint);
        sound(serverLevel, gate, SoundEvents.WARDEN_SONIC_BOOM, 3.0f, exiting ? 1.2f : 0.7f);
        sound(serverLevel, gate, SoundEvents.BEACON_DEACTIVATE, 2.0f, 0.5f);

        ModNetworking.sendHyperFx(players, worldPosition, HyperFxPayload.PHASE_JUMP, 0);

        if (toDeepSpace) {
            destPos = DeepSpaceBridge.release(serverLevel.getServer(), subLevel, exitOrbit, exitSolarX, exitSolarY, exitSolarZ);
            if (destPos == null) {
                // Nothing moved: put the round-trip data back so the player can try again.
                originDimension = keepOrigin;
                originPos = keepOriginPos;
                entryPos = keepEntryPos;
                deepOrbit = keepOrbit;
                deepSolarY = exitSolarY;
                cooldownTicks = 0;
                energyStorage.setStoredEnergy(energyStorage.getEnergyStored() + (int) jumpCostFE());
                setChanged();
                ModNetworking.sendHyperFx(players, worldPosition, HyperFxPayload.PHASE_CANCEL, 0);
                for (ServerPlayer p : players) p.displayClientMessage(Component.translatable("message.cosmowarp.hyper.deep_failed"), true);
                return;
            }
        } else {
            SafeWarp.warp(subLevel, destLevel, destPos);
        }

        // Arrival: burst + sound where the ship came out.
        Vec3 arrive = new Vec3(destPos.x, destPos.y, destPos.z);
        burst(destLevel, arrive, f.radius() + 3, tint);
        sound(destLevel, arrive, SoundEvents.END_PORTAL_SPAWN, 1.5f, exiting ? 1.4f : 0.8f);
        sound(destLevel, arrive, SoundEvents.BEACON_ACTIVATE, 2.0f, exiting ? 1.5f : 0.5f);

        Component msg = Component.translatable(exiting ? "message.cosmowarp.hyper.exited" : "message.cosmowarp.hyper.entered");
        for (ServerPlayer p : players) p.displayClientMessage(msg, true);
        // No syncToClient() here: after the warp this block entity belongs to the OLD plot,
        // which Sable has already torn down. The rebuilt drive on the new ship syncs itself.
    }

    // ------------------------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------------------------

    private static void sound(ServerLevel lvl, Vec3 at, SoundEvent s, float vol, float pitch) {
        lvl.playSound(null, at.x, at.y, at.z, s, SoundSource.BLOCKS, vol, pitch);
    }

    /**
     * Y to use inside Hyperspace. Cosmonautics silences every sound while the camera is between
     * y=1000 and y=2000 (its "vacuum" band -- Deep Space instances live there), in ANY dimension,
     * so a ship coming from Deep Space (y~1100) would be completely silent in Hyperspace too.
     */
    private static double hyperspaceY(double y) {
        return (y >= 900 && y < 2100) ? 200 : y;
    }

    private static double clamp(double v) {
        return Math.max(-MAX_COORD, Math.min(MAX_COORD, v));
    }

    private List<ServerPlayer> fxPlayersOnline(ServerLevel serverLevel) {
        return fxPlayers.stream()
                .map(id -> serverLevel.getServer().getPlayerList().getPlayer(id))
                .filter(Objects::nonNull)
                .toList();
    }

    /** Same approach as WarpDriveBlockEntity#findPlayersOnShip. */
    private List<ServerPlayer> findPlayersOnShip() {
        if (!(level instanceof ServerLevel serverLevel)) return List.of();
        ServerSubLevel mine = findServerSubLevel();
        if (mine == null) return List.of();
        List<ServerPlayer> result = new ArrayList<>();
        for (ServerPlayer player : serverLevel.players()) {
            if (SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player) == mine) result.add(player);
        }
        return result;
    }

    @Nullable
    private LevelPlot findLevelPlot() {
        if (!(level instanceof ServerLevel serverLevel)) return null;
        ServerSubLevelContainer container = ServerSubLevelContainer.getContainer(serverLevel);
        if (container == null) return null;
        return container.getPlot(new ChunkPos(worldPosition));
    }

    @Nullable
    private ServerSubLevel findServerSubLevel() {
        LevelPlot plot = findLevelPlot();
        if (plot == null) return null;
        SubLevel subLevel = plot.getSubLevel();
        return subLevel instanceof ServerSubLevel s ? s : null;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (originDimension != null) {
            tag.putString("OriginDimension", originDimension.location().toString());
        }
        if (originPos != null) putVec(tag, "OriginPos", originPos);
        if (entryPos != null) putVec(tag, "EntryPos", entryPos);
        if (cooldownTicks > 0) tag.putInt("Cooldown", cooldownTicks);
        tag.putInt("Energy", energyStorage.getEnergyStored());
        if (deepOrbit != null) {
            tag.putByteArray("DeepOrbit", deepOrbit);
            tag.putDouble("DeepSolarY", deepSolarY);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("OriginDimension")) {
            ResourceLocation id = ResourceLocation.tryParse(tag.getString("OriginDimension"));
            originDimension = id != null ? ResourceKey.create(Registries.DIMENSION, id) : null;
        } else {
            originDimension = null;
        }
        originPos = getVec(tag, "OriginPos");
        entryPos = getVec(tag, "EntryPos");
        cooldownTicks = tag.getInt("Cooldown");
        energyStorage.setStoredEnergy(tag.getInt("Energy"));
        if (tag.contains("ChargeTotal")) { // client-side GUI sync only
            chargeRemaining = tag.getInt("ChargeRemaining");
            chargeTotal = tag.getInt("ChargeTotal");
        }
        deepOrbit = tag.contains("DeepOrbit") ? tag.getByteArray("DeepOrbit") : null;
        deepSolarY = tag.getDouble("DeepSolarY");
    }

    private static void putVec(CompoundTag tag, String key, Vec3 v) {
        CompoundTag t = new CompoundTag();
        t.putDouble("X", v.x);
        t.putDouble("Y", v.y);
        t.putDouble("Z", v.z);
        tag.put(key, t);
    }

    @Nullable
    private static Vec3 getVec(CompoundTag tag, String key) {
        if (!tag.contains(key)) return null;
        CompoundTag t = tag.getCompound(key);
        return new Vec3(t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z"));
    }
}
