package dev.waco0311.cosmowarp.client.screen;

import dev.waco0311.cosmowarp.block.entity.HyperDriveBlockEntity;
import dev.waco0311.cosmowarp.compat.cosmonautics.DeepSpaceBridge;
import dev.waco0311.cosmowarp.menu.HyperDriveMenu;
import dev.waco0311.cosmowarp.network.HyperDriveActionPayload;
import dev.waco0311.cosmowarp.util.FeFormat;
import dev.waco0311.cosmowarp.world.ModDimensions;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Hyper Drive panel: where you are, where a jump goes, FE, charge/cooldown, JUMP button.
 * Black/orange console look; drawn with fills (no texture yet), like the other cosmowarp screens.
 */
public class HyperDriveScreen extends AbstractContainerScreen<HyperDriveMenu> {

    private static final int W = 220;
    private static final int H = 132;

    private static final int BG = 0xF0101014;
    private static final int FRAME = 0xFFFF8C1A;
    private static final int TEXT = 0xFFF0F0F0;
    private static final int MUTED = 0xFF9A9AA8;
    private static final int ACCENT = 0xFFFFB050;
    private static final int BAR_BG = 0xFF26262E;
    private static final int BAR_FE = 0xFFFF8C1A;
    private static final int BAR_CHARGE = 0xFF8C6CFF;
    private static final int BAR_COOL = 0xFF5A5A66;

    private Button jumpButton;

    public HyperDriveScreen(HyperDriveMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = W;
        this.imageHeight = H;
    }

    @Override
    protected void init() {
        super.init();
        jumpButton = addRenderableWidget(Button.builder(Component.translatable("gui.cosmowarp.hyper.jump"),
                        b -> PacketDistributor.sendToServer(new HyperDriveActionPayload(HyperDriveActionPayload.JUMP)))
                .bounds(leftPos + W - 70, topPos + H - 26, 60, 18)
                .build());
    }

    private HyperDriveBlockEntity be() {
        return menu.blockEntity;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        HyperDriveBlockEntity be = be();
        boolean ready = be.getChargeRemaining() <= 0 && be.getCooldownTicks() <= 0
                && (HyperDriveBlockEntity.jumpCostFE() <= 0
                    || be.getEnergyStorage().getEnergyStored() >= HyperDriveBlockEntity.jumpCostFE());
        jumpButton.active = ready;
    }

    private static String dimName(ResourceKey<Level> key) {
        if (key == null) return "?";
        if (key.equals(ModDimensions.HYPERSPACE)) return Component.translatable("biome.cosmowarp.hyperspace").getString();
        if (key.equals(ModDimensions.HYPERSPACE_DEEP)) return Component.translatable("biome.cosmowarp.hyperspace_deep").getString();
        return key.location().getPath().replace('_', ' ');
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        g.fill(x, y, x + W, y + H, BG);
        // frame + accent stripe
        g.fill(x, y, x + W, y + 1, FRAME);
        g.fill(x, y + H - 1, x + W, y + H, FRAME);
        g.fill(x, y, x + 1, y + H, FRAME);
        g.fill(x + W - 1, y, x + W, y + H, FRAME);
        g.fill(x + 1, y + 18, x + W - 1, y + 19, 0x80FF8C1A);

        HyperDriveBlockEntity be = be();
        Level level = be.getLevel();
        if (level == null) return;

        // --- where / where to ---
        ResourceKey<Level> here = level.dimension();
        boolean inHyper = ModDimensions.isHyperspace(here);
        String target;
        if (inHyper) {
            target = dimName(be.getOriginDimension() != null ? be.getOriginDimension() : Level.OVERWORLD);
        } else if (DeepSpaceBridge.isDeepSpace(level)) {
            target = dimName(ModDimensions.HYPERSPACE_DEEP) + String.format("  1:%,.0f", ModDimensions.scaleOf(ModDimensions.HYPERSPACE_DEEP));
        } else {
            target = dimName(ModDimensions.HYPERSPACE) + String.format("  1:%,.0f", ModDimensions.HYPER_SCALE);
        }
        g.drawString(font, Component.translatable("gui.cosmowarp.hyper.location", dimName(here)), x + 8, y + 26, TEXT, false);
        g.drawString(font, Component.translatable("gui.cosmowarp.hyper.target", target), x + 8, y + 38, ACCENT, false);

        // --- FE ---
        long fe = be.getEnergyStorage().getEnergyStored();
        long cost = HyperDriveBlockEntity.jumpCostFE();
        float feFrac = cost <= 0 ? 1f : Math.min(1f, (float) fe / cost);
        int barX = x + 8, barW = W - 16;
        g.drawString(font, Component.translatable("gui.cosmowarp.hyper.energy",
                FeFormat.shortForm(fe), FeFormat.shortForm(cost)), barX, y + 54, MUTED, false);
        g.fill(barX, y + 64, barX + barW, y + 70, BAR_BG);
        g.fill(barX, y + 64, barX + (int) (barW * feFrac), y + 70, BAR_FE);

        // --- charge / cooldown / ready ---
        Component state;
        int stateColor;
        float frac;
        int barColor;
        if (be.getChargeRemaining() > 0 && be.getChargeTotal() > 0) {
            frac = 1f - (float) be.getChargeRemaining() / be.getChargeTotal();
            state = Component.translatable("gui.cosmowarp.hyper.charging", (be.getChargeRemaining() + 19) / 20);
            stateColor = 0xFFC0B0FF;
            barColor = BAR_CHARGE;
        } else if (be.getCooldownTicks() > 0) {
            frac = 1f;
            state = Component.translatable("gui.cosmowarp.hyper.cooling", (be.getCooldownTicks() + 19) / 20);
            stateColor = MUTED;
            barColor = BAR_COOL;
        } else if (cost > 0 && fe < cost) {
            frac = 0f;
            state = Component.translatable("gui.cosmowarp.hyper.no_power");
            stateColor = 0xFFFF6060;
            barColor = BAR_COOL;
        } else {
            frac = 1f;
            state = Component.translatable("gui.cosmowarp.hyper.ready");
            stateColor = 0xFF80FF90;
            barColor = 0xFF40C060;
        }
        g.drawString(font, state, barX, y + 80, stateColor, false);
        g.fill(barX, y + 90, barX + barW, y + 94, BAR_BG);
        g.fill(barX, y + 90, barX + (int) (barW * frac), y + 94, barColor);

        g.drawString(font, Component.translatable("gui.cosmowarp.hyper.hint"), x + 8, y + H - 20, MUTED, false);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 8, 6, ACCENT, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }
}
