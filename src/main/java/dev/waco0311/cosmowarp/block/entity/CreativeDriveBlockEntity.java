package dev.waco0311.cosmowarp.block.entity;

import dev.waco0311.cosmowarp.data.WarpPoint;
import dev.waco0311.cosmowarp.menu.CreativeDriveMenu;
import dev.waco0311.cosmowarp.registry.ModDataComponents;
import dev.ryanhcode.sable.companion.SableCompanion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Creative Drive: an instant, free, no-charge-up warp to any typed XYZ + dimension, instead of
 * only a registered point. Meant as a creative/admin convenience (testing, building, moving
 * physicalized ships around), not a survival mechanic -- see CreativeDriveBlock's class comment.
 *
 * The Creative Memory Card slot is OPTIONAL: GO always fires from whatever is currently in
 * targetDimension/targetPos (typed directly in the GUI, or copied in by clicking a saved row), a
 * card is only needed if the player wants that target list to survive the block being broken (the
 * block itself drops nothing -- see CreativeDriveBlock). Reuses WarpPoint and the existing
 * WARP_POINTS/SELECTED_WARP_POINT data components so the Crystal Driver's existing copy/delete UI
 * works on a Creative Memory Card completely unchanged (see CrystalDriverMenu's slot filter).
 */
public class CreativeDriveBlockEntity extends BlockEntity implements MenuProvider {

    private final ItemStackHandler cardSlot = new ItemStackHandler(1) {
        @Override
        protected void onContentsChanged(int slot) {
            syncToClient();
        }
    };

    public CreativeDriveBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public ItemStackHandler getCardSlot() {
        return cardSlot;
    }

    private ItemStack card() {
        return cardSlot.getStackInSlot(0);
    }

    public boolean hasCard() {
        return !card().isEmpty();
    }

    public List<WarpPoint> getSavedPoints() {
        return card().getOrDefault(ModDataComponents.WARP_POINTS.get(), List.of());
    }

    // --- current target: always present (defaults to this block's own position/dimension so GO
    // never fires at an uninitialized 0,0,0), edited directly via the XYZ fields/dimension tabs,
    // or copied in wholesale by selecting a saved row. ---
    private ResourceKey<Level> targetDimension;
    private BlockPos targetPos = BlockPos.ZERO;
    // Must be explicitly (re)confirmed -- by editing a field, picking a tab, or selecting a saved
    // row -- before GO will fire, and is cleared again after every successful jump. Mirrors the
    // "select before warp" misfire guard used throughout this mod's other GUIs.
    private boolean targetConfirmed = false;

    // Populated fresh from the server's registered dimensions every saveAdditional() call and
    // carried to the client purely as sync data (see the field comment on chargingEffectPlayers in
    // WarpDriveBlockEntity for why riding NBT sync, rather than a one-off packet, is the pattern
    // used here) -- the screen reads this to draw the dimension tabs.
    private List<ResourceKey<Level>> availableDimensions = List.of();

    public List<ResourceKey<Level>> getAvailableDimensions() {
        return availableDimensions;
    }

    public ResourceKey<Level> getTargetDimension() {
        return targetDimension != null ? targetDimension : defaultDimension();
    }

    public BlockPos getTargetPos() {
        return targetPos;
    }

    public boolean isTargetConfirmed() {
        return targetConfirmed;
    }

    private ResourceKey<Level> defaultDimension() {
        return level != null ? level.dimension() : Level.OVERWORLD;
    }

    /** Called from the GUI whenever the player edits an XYZ field or picks a dimension tab. */
    public void setTarget(ResourceKey<Level> dimension, BlockPos pos) {
        this.targetDimension = dimension;
        this.targetPos = pos;
        this.targetConfirmed = true;
        syncToClient();
    }

    /** Called from the GUI when a saved row is clicked: copies that point's dim/pos in as the target. */
    public void selectSavedPoint(UUID id) {
        WarpPoint point = getSavedPoints().stream().filter(p -> p.id().equals(id)).findFirst().orElse(null);
        if (point == null) return;
        setTarget(point.dimension(), point.pos());
    }

    /**
     * Appends the CURRENT target (not this block's own location) onto the inserted card. Unlike
     * Memory Card, a Creative Memory Card has no configured capacity cap -- it's a creative/admin
     * convenience list, not a balanced progression item.
     */
    public boolean saveCurrentTarget() {
        ItemStack stack = card();
        if (stack.isEmpty()) return false;

        List<WarpPoint> existing = getSavedPoints();
        WarpPoint point = WarpPoint.newlyRegistered(
                "Location " + (existing.size() + 1), getTargetDimension(), targetPos);

        List<WarpPoint> updated = new ArrayList<>(existing);
        updated.add(point);
        stack.set(ModDataComponents.WARP_POINTS.get(), List.copyOf(updated));
        syncToClient();
        return true;
    }

    /**
     * Fires the actual jump immediately -- no FE cost, no charge-up/hyperspace effect, unlike
     * Warp Drive. Only allowed for a creative-mode player, as a safety net in case this block ever
     * ends up somewhere a survival player could reach it (it has no recipe/drop, but a creative
     * player could still place one in a shared world).
     */
    public GoResult go(Player player) {
        if (level == null || level.isClientSide) return GoResult.NOT_SERVER;
        if (!player.isCreative()) return GoResult.NOT_CREATIVE;
        if (!targetConfirmed) return GoResult.NOT_CONFIRMED;

        net.minecraft.server.level.ServerLevel serverLevel = (net.minecraft.server.level.ServerLevel) level;

        dev.ryanhcode.sable.sublevel.ServerSubLevel serverSubLevel = findServerSubLevel();
        if (serverSubLevel == null) return GoResult.NOT_PHYSICALIZED;

        net.minecraft.server.level.ServerLevel destLevel = serverLevel.getServer().getLevel(getTargetDimension());
        if (destLevel == null) return GoResult.INVALID_DESTINATION;

        org.joml.Vector3d destPos = new org.joml.Vector3d(
                targetPos.getX() + 0.5, targetPos.getY() + 0.5, targetPos.getZ() + 0.5);

        serverLevel.playSound(null, worldPosition,
                net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT, net.minecraft.sounds.SoundSource.BLOCKS,
                1.0f, 1.0f);

        dev.waco0311.cosmowarp.util.SafeWarp.warp(serverSubLevel, destLevel, destPos);

        destLevel.playSound(null, targetPos,
                net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT, net.minecraft.sounds.SoundSource.BLOCKS,
                1.0f, 1.0f);

        targetConfirmed = false;
        syncToClient();
        return GoResult.SUCCESS;
    }

    public enum GoResult {
        SUCCESS,
        NOT_SERVER,
        NOT_CREATIVE,
        NOT_CONFIRMED,
        NOT_PHYSICALIZED,
        INVALID_DESTINATION
    }

    @Nullable
    private dev.ryanhcode.sable.sublevel.plot.LevelPlot findLevelPlot() {
        if (!(level instanceof net.minecraft.server.level.ServerLevel serverLevel)) return null;
        dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer container =
                dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer.getContainer(serverLevel);
        if (container == null) return null;
        return container.getPlot(new net.minecraft.world.level.ChunkPos(worldPosition));
    }

    @Nullable
    private dev.ryanhcode.sable.sublevel.ServerSubLevel findServerSubLevel() {
        dev.ryanhcode.sable.sublevel.plot.LevelPlot plot = findLevelPlot();
        if (plot == null) return null;
        dev.ryanhcode.sable.sublevel.SubLevel subLevel = plot.getSubLevel();
        return subLevel instanceof dev.ryanhcode.sable.sublevel.ServerSubLevel serverSubLevel ? serverSubLevel : null;
    }

    // Same projectOutOfSubLevel pattern as WarpDriveBlockEntity#registerHere -- if this Creative
    // Drive is physicalized, worldPosition is a raw plot-storage coordinate, not real world space.
    private BlockPos ownRealPosition() {
        if (level == null) return worldPosition;
        Vec3 globalPos = SableCompanion.INSTANCE.projectOutOfSubLevel(level, Vec3.atCenterOf(worldPosition));
        return BlockPos.containing(globalPos);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.cosmowarp.creative_drive");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory playerInventory, Player player) {
        // First-ever open (or after a successful GO reset confirmation): default the shown
        // target to this drive's own current position/dimension rather than leaving it at
        // 0,0,0/overworld, which would look like a real (and potentially harmful) destination.
        // Does NOT itself set targetConfirmed -- GO still requires an explicit edit/selection.
        if (!targetConfirmed) {
            targetDimension = defaultDimension();
            targetPos = ownRealPosition();
        }

        // Refresh availableDimensions/target defaults right before the GUI opens, since nothing
        // else proactively pushes a sync otherwise (see the field comment above).
        syncToClient();
        return new CreativeDriveMenu(containerId, playerInventory, worldPosition);
    }

    private void syncToClient() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        loadAdditional(tag, registries);
    }

    @Nullable
    @Override
    public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("CardSlot", cardSlot.serializeNBT(registries));

        tag.putString("TargetDimension", getTargetDimension().location().toString());
        // Plain x/y/z ints rather than relying on a specific NbtUtils BlockPos helper -- avoids
        // guessing at an API surface that has shifted across 1.21.x releases.
        tag.putInt("TargetX", targetPos.getX());
        tag.putInt("TargetY", targetPos.getY());
        tag.putInt("TargetZ", targetPos.getZ());
        tag.putBoolean("TargetConfirmed", targetConfirmed);

        // Server-side only (level.getServer() is null on the client) -- the client simply keeps
        // whatever list it last received via this same tag.
        if (level instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            ListTag dimsTag = new ListTag();
            for (ResourceKey<Level> key : serverLevel.getServer().levelKeys()) {
                dimsTag.add(StringTag.valueOf(key.location().toString()));
            }
            tag.put("AvailableDimensions", dimsTag);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        cardSlot.deserializeNBT(registries, tag.getCompound("CardSlot"));

        if (tag.contains("TargetDimension")) {
            ResourceLocation loc = ResourceLocation.parse(tag.getString("TargetDimension"));
            targetDimension = ResourceKey.create(Registries.DIMENSION, loc);
        }
        if (tag.contains("TargetX")) {
            targetPos = new BlockPos(tag.getInt("TargetX"), tag.getInt("TargetY"), tag.getInt("TargetZ"));
        }
        targetConfirmed = tag.getBoolean("TargetConfirmed");

        if (tag.contains("AvailableDimensions")) {
            ListTag dimsTag = tag.getList("AvailableDimensions", net.minecraft.nbt.Tag.TAG_STRING);
            List<ResourceKey<Level>> dims = new ArrayList<>(dimsTag.size());
            for (net.minecraft.nbt.Tag idTag : dimsTag) {
                ResourceLocation loc = ResourceLocation.parse(idTag.getAsString());
                dims.add(ResourceKey.create(Registries.DIMENSION, loc));
            }
            availableDimensions = List.copyOf(dims);
        }

        if (targetDimension == null) {
            targetDimension = defaultDimension();
        }
    }
}
