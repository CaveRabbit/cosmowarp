package dev.waco0311.cosmowarp.menu;

import dev.waco0311.cosmowarp.block.entity.HyperDriveBlockEntity;
import dev.waco0311.cosmowarp.registry.ModMenuTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Status/control panel for the Hyper Drive. No item slots: everything shown is read straight from
 * the (client-synced) block entity, like WarpDriveMenu does for its FE bar.
 */
public class HyperDriveMenu extends AbstractContainerMenu {

    public final HyperDriveBlockEntity blockEntity;
    private final ContainerLevelAccess access;

    public HyperDriveMenu(int containerId, Inventory playerInventory, BlockPos pos) {
        super(ModMenuTypes.HYPER_DRIVE_MENU.get(), containerId);
        this.access = ContainerLevelAccess.create(playerInventory.player.level(), pos);
        BlockEntity be = playerInventory.player.level().getBlockEntity(pos);
        if (!(be instanceof HyperDriveBlockEntity drive)) {
            throw new IllegalStateException("No HyperDriveBlockEntity at " + pos);
        }
        this.blockEntity = drive;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(access, player, blockEntity.getBlockState().getBlock());
    }
}
