package dev.waco0311.cosmowarp.item;

import dev.waco0311.cosmowarp.data.WarpPoint;
import dev.waco0311.cosmowarp.registry.ModDataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * Creative-only companion item for Creative Drive (see CreativeDriveBlock/CreativeDriveBlockEntity):
 * holds a bookmark list of XYZ+dimension targets so they survive the block being broken (Creative
 * Drive drops nothing). Purely a convenience list -- unlike Memory Card it is NOT capacity-limited
 * (see CreativeDriveBlockEntity#saveCurrentTarget) and it cannot be inserted into a Warp Drive or
 * used to trigger a survival warp at all (see WarpDriveMenu's slot filter). It reuses the same
 * WARP_POINTS/SELECTED_WARP_POINT data components as Warp Crystal/Memory Card purely so the
 * existing Crystal Driver GUI can copy/delete its entries unchanged (see CrystalDriverMenu).
 */
public class CreativeMemoryCardItem extends Item {

    private static final int MAX_NAMES_SHOWN = 5;

    public CreativeMemoryCardItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);

        tooltip.add(Component.translatable("item.cosmowarp.creative_memory_card.tooltip.hint")
                .withStyle(ChatFormatting.LIGHT_PURPLE));

        List<WarpPoint> points = stack.getOrDefault(ModDataComponents.WARP_POINTS.get(), List.of());

        if (points.isEmpty()) {
            tooltip.add(Component.translatable("item.cosmowarp.creative_memory_card.tooltip.empty")
                    .withStyle(ChatFormatting.GRAY));
            return;
        }

        tooltip.add(Component.translatable("item.cosmowarp.creative_memory_card.tooltip.count", points.size())
                .withStyle(ChatFormatting.GRAY));

        int shown = Math.min(points.size(), MAX_NAMES_SHOWN);
        for (int i = 0; i < shown; i++) {
            tooltip.add(Component.literal(" • " + points.get(i).name())
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
        if (points.size() > MAX_NAMES_SHOWN) {
            tooltip.add(Component.translatable("item.cosmowarp.creative_memory_card.tooltip.more", points.size() - MAX_NAMES_SHOWN)
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
