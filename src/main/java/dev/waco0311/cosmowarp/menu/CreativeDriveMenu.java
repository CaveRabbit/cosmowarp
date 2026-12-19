package dev.waco0311.cosmowarp.menu;

import dev.waco0311.cosmowarp.block.entity.CreativeDriveBlockEntity;
import dev.waco0311.cosmowarp.registry.ModItems;
import dev.waco0311.cosmowarp.registry.ModMenuTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.SlotItemHandler;

public class CreativeDriveMenu extends AbstractContainerMenu {

    private static final int CARD_SLOT_INDEX = 0;

    // Single source of truth for layout, shared with CreativeDriveScreen (same pattern as
    // WarpDriveMenu/WarpDriveScreen).
    public static final int PANEL_H = 150;
    public static final int CARD_SLOT_X = 10;
    public static final int CARD_SLOT_Y = 8;
    public static final int PLAYER_INV_Y = PANEL_H + 14;
    public static final int HOTBAR_Y = PLAYER_INV_Y + 58;

    public final CreativeDriveBlockEntity blockEntity;
    private final ContainerLevelAccess access;

    public CreativeDriveMenu(int containerId, Inventory playerInventory, BlockPos pos) {
        super(ModMenuTypes.CREATIVE_DRIVE_MENU.get(), containerId);
        this.access = ContainerLevelAccess.create(playerInventory.player.level(), pos);

        BlockEntity be = playerInventory.player.level().getBlockEntity(pos);
        if (!(be instanceof CreativeDriveBlockEntity creativeDrive)) {
            throw new IllegalStateException("No CreativeDriveBlockEntity at " + pos);
        }
        this.blockEntity = creativeDrive;

        // Card slot is optional -- see CreativeDriveBlockEntity's class comment. Only accepts a
        // Creative Memory Card, never a (survival) Warp Crystal/Memory Card.
        addSlot(new SlotItemHandler(blockEntity.getCardSlot(), 0, CARD_SLOT_X, CARD_SLOT_Y) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return stack.is(ModItems.CREATIVE_MEMORY_CARD.get());
            }
        });

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(playerInventory, col + row * 9 + 9, 8 + col * 18, PLAYER_INV_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(playerInventory, col, 8 + col * 18, HOTBAR_Y));
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        ItemStack result = ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (slot != null && slot.hasItem()) {
            ItemStack stackInSlot = slot.getItem();
            result = stackInSlot.copy();

            if (index == CARD_SLOT_INDEX) {
                if (!moveItemStackTo(stackInSlot, 1, slots.size(), true)) {
                    return ItemStack.EMPTY;
                }
            } else {
                if (stackInSlot.is(ModItems.CREATIVE_MEMORY_CARD.get())) {
                    if (!moveItemStackTo(stackInSlot, 0, 1, false)) {
                        return ItemStack.EMPTY;
                    }
                } else {
                    return ItemStack.EMPTY;
                }
            }

            if (stackInSlot.isEmpty()) {
                slot.set(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
        }
        return result;
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(access, player, blockEntity.getBlockState().getBlock());
    }
}
