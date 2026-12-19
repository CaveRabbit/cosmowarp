package dev.waco0311.cosmowarp.client.screen;

import dev.waco0311.cosmowarp.data.WarpPoint;
import dev.waco0311.cosmowarp.menu.CreativeDriveMenu;
import dev.waco0311.cosmowarp.network.CreativeDriveSelectPayload;
import dev.waco0311.cosmowarp.network.CreativeDriveSetTargetPayload;
import dev.waco0311.cosmowarp.network.CreativeDriveSimpleActionPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.UUID;

/**
 * Creative Drive GUI: a card slot, a dimension dropdown, XYZ fields, an (optional-card-only) Save
 * button, a saved-locations list, and a Go button that only activates once the target has been
 * explicitly touched (see CreativeDriveBlockEntity#isTargetConfirmed).
 *
 * The dimension dropdown is a real Button (its label is just updated to show the current
 * selection) that toggles an open/closed flag; the open list itself is drawn as an OVERLAY on top
 * of everything else in render(), not laid into the panel's fixed vertical flow -- so however many
 * dimensions the server has, it never changes the panel's height (a fixed-size tab row previously
 * did, and a too-tall panel already pushed the player's own inventory off-screen once -- see
 * CreativeDriveMenu.PANEL_H's history). The saved-locations list below it is NOT a dropdown (it's
 * meant to stay visible while picking, since choosing a saved row also fills in the dimension/XYZ
 * fields) and keeps the same "cached-from-block-entity, refreshed every containerTick, manually
 * hit-tested on click" pattern as WarpDriveScreen/CrystalDriverScreen's warp-point lists.
 */
public class CreativeDriveScreen extends AbstractContainerScreen<CreativeDriveMenu> {

    private static final int PANEL_W = 220;
    private static final int PANEL_H = CreativeDriveMenu.PANEL_H;

    private static final int SLOT_LABEL_X = CreativeDriveMenu.CARD_SLOT_X + 22;
    private static final int SLOT_ROW_Y = CreativeDriveMenu.CARD_SLOT_Y + 5;

    // --- dimension dropdown ---
    private static final int DIM_BTN_Y = 28;
    private static final int DIM_BTN_H = 14;
    private static final int DIM_ROW_H = 12;
    private static final int DIM_VISIBLE_ROWS = 6;

    // --- XYZ fields ---
    private static final int XYZ_Y = 44;
    private static final int BOX_H = 14;
    private static final int BOX_W = 58;
    private static final int BOX_GAP = 5;

    private static final int SAVE_BTN_Y = 60;

    // Kept compact (3 rows, scrollable -- see mouseScrolled) rather than a taller list: at a
    // higher GUI Scale setting a too-tall panel pushed the player's own inventory/hotbar rows
    // below the bottom of the screen, making the hotbar unclickable (reported in-game).
    private static final int LIST_LABEL_Y = 76;
    private static final int LIST_X = 10;
    private static final int LIST_Y = 86;
    private static final int LIST_W = 200;
    private static final int ROW_H = 12;
    private static final int LIST_ROWS = 3;
    private static final int LIST_H = ROW_H * LIST_ROWS; // 36, ends at 122

    private static final int GO_BTN_Y = 128;

    private static final int COLOR_PANEL_BG = 0xFF2B2B2B;
    private static final int COLOR_LIST_BG = 0xFF1A1A1A;
    private static final int COLOR_ROW = 0xFF000000;
    private static final int COLOR_ROW_SELECTED = 0xFF4A6FA5;
    private static final int COLOR_ROW_HOVER = 0xFF3A3A3A;
    private static final int COLOR_TEXT = 0xFFE4E4E4;
    private static final int COLOR_TEXT_MUTED = 0xFF9A9A9A;
    private static final int COLOR_SLOT_BG = 0xFF3A3A3A;

    private EditBox xBox;
    private EditBox yBox;
    private EditBox zBox;
    private Button saveButton;
    private Button goButton;
    private Button dimButton;

    private List<ResourceKey<Level>> cachedDimensions = List.of();
    private List<WarpPoint> cachedPoints = List.of();
    private ResourceKey<Level> selectedDimension;
    private UUID selectedPointId = null;

    private boolean dimDropdownOpen = false;
    private int dimDropdownScroll = 0;
    private int listScrollOffset = 0;

    // While true, the XYZ fields get overwritten from the block entity's current target each
    // tick (initial open, or right after clicking a saved row). As soon as the player focuses one
    // of the boxes to type, this flips false so their keystrokes aren't fought every tick -- same
    // guard WarpDriveScreen uses on its rename box via nameBox.isFocused().
    private boolean followServerTarget = true;

    public CreativeDriveScreen(CreativeDriveMenu menu, net.minecraft.world.entity.player.Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = PANEL_W;
        this.imageHeight = CreativeDriveMenu.HOTBAR_Y + 18 + 6;
        this.inventoryLabelY = PANEL_H + 4;
        this.titleLabelY = 6;
    }

    @Override
    protected void init() {
        super.init();

        dimButton = addRenderableWidget(Button.builder(Component.literal(""), b -> dimDropdownOpen = !dimDropdownOpen)
                .bounds(leftPos + 10, topPos + DIM_BTN_Y, LIST_W, DIM_BTN_H)
                .build());

        xBox = addRenderableWidget(new EditBox(font, leftPos + 10, topPos + XYZ_Y, BOX_W, BOX_H, Component.literal("x")));
        yBox = addRenderableWidget(new EditBox(font, leftPos + 10 + BOX_W + BOX_GAP, topPos + XYZ_Y, BOX_W, BOX_H, Component.literal("y")));
        zBox = addRenderableWidget(new EditBox(font, leftPos + 10 + 2 * (BOX_W + BOX_GAP), topPos + XYZ_Y, BOX_W, BOX_H, Component.literal("z")));
        xBox.setHint(Component.literal("X"));
        yBox.setHint(Component.literal("Y"));
        zBox.setHint(Component.literal("Z"));
        for (EditBox box : List.of(xBox, yBox, zBox)) {
            box.setMaxLength(12);
            box.setBordered(true);
            box.setResponder(s -> onXyzEdited());
        }

        saveButton = addRenderableWidget(Button.builder(Component.translatable("gui.cosmowarp.save"),
                        b -> PacketDistributor.sendToServer(new CreativeDriveSimpleActionPayload(CreativeDriveSimpleActionPayload.Action.SAVE)))
                .bounds(leftPos + 10, topPos + SAVE_BTN_Y, LIST_W, 14)
                .build());

        goButton = addRenderableWidget(Button.builder(Component.translatable("gui.cosmowarp.go"),
                        b -> PacketDistributor.sendToServer(new CreativeDriveSimpleActionPayload(CreativeDriveSimpleActionPayload.Action.GO)))
                .bounds(leftPos + 10, topPos + GO_BTN_Y, LIST_W, 16)
                .build());

        selectedDimension = menu.blockEntity.getTargetDimension();
        refreshFromBlockEntity();
    }

    private void onXyzEdited() {
        followServerTarget = false;
        sendCurrentTarget();
    }

    private void sendCurrentTarget() {
        if (selectedDimension == null) return;
        BlockPos pos = new BlockPos(parseInt(xBox.getValue()), parseInt(yBox.getValue()), parseInt(zBox.getValue()));
        PacketDistributor.sendToServer(new CreativeDriveSetTargetPayload(selectedDimension, pos));
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void refreshFromBlockEntity() {
        cachedDimensions = menu.blockEntity.getAvailableDimensions();
        clampDimScroll();
        cachedPoints = menu.blockEntity.getSavedPoints();
        clampListScroll();

        if (followServerTarget) {
            selectedDimension = menu.blockEntity.getTargetDimension();
            BlockPos pos = menu.blockEntity.getTargetPos();
            if (!xBox.isFocused() && !yBox.isFocused() && !zBox.isFocused()) {
                xBox.setValue(String.valueOf(pos.getX()));
                yBox.setValue(String.valueOf(pos.getY()));
                zBox.setValue(String.valueOf(pos.getZ()));
            }
        }

        dimButton.setMessage(Component.literal(
                (selectedDimension != null ? shortDimensionName(selectedDimension) : "...") + "  ▼"));

        boolean hasCard = menu.blockEntity.hasCard();
        saveButton.active = hasCard;
        goButton.active = menu.blockEntity.isTargetConfirmed();
    }

    @Override
    public void containerTick() {
        super.containerTick();
        refreshFromBlockEntity();
    }

    private int maxDimScroll() {
        return Math.max(0, cachedDimensions.size() - DIM_VISIBLE_ROWS);
    }

    private void clampDimScroll() {
        dimDropdownScroll = Math.max(0, Math.min(dimDropdownScroll, maxDimScroll()));
    }

    private int maxListScroll() {
        return Math.max(0, cachedPoints.size() - LIST_ROWS);
    }

    private void clampListScroll() {
        listScrollOffset = Math.max(0, Math.min(listScrollOffset, maxListScroll()));
    }

    private void selectDimension(ResourceKey<Level> dim) {
        selectedDimension = dim;
        followServerTarget = false;
        dimDropdownOpen = false;
        sendCurrentTarget();
    }

    private void selectSavedRow(WarpPoint point) {
        selectedPointId = point.id();
        followServerTarget = true;
        xBox.setFocused(false);
        yBox.setFocused(false);
        zBox.setFocused(false);
        PacketDistributor.sendToServer(new CreativeDriveSelectPayload(point.id()));
        // Optimistic local echo so the fields update immediately rather than waiting a tick for
        // the server's sync packet to come back.
        selectedDimension = point.dimension();
        xBox.setValue(String.valueOf(point.pos().getX()));
        yBox.setValue(String.valueOf(point.pos().getY()));
        zBox.setValue(String.valueOf(point.pos().getZ()));
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + PANEL_H, COLOR_PANEL_BG);

        // --- card slot ---
        int slotX = leftPos + CreativeDriveMenu.CARD_SLOT_X - 1;
        int slotY = topPos + CreativeDriveMenu.CARD_SLOT_Y - 1;
        graphics.fill(slotX, slotY, slotX + 18, slotY + 18, COLOR_SLOT_BG);
        graphics.drawString(font, "Card (optional)", leftPos + SLOT_LABEL_X, topPos + SLOT_ROW_Y, COLOR_TEXT_MUTED, false);

        // --- saved-location list ---
        graphics.drawString(font, "Saved Locations", leftPos + LIST_X, topPos + LIST_LABEL_Y, COLOR_TEXT_MUTED, false);
        graphics.fill(leftPos + LIST_X - 2, topPos + LIST_Y - 2,
                leftPos + LIST_X + LIST_W + 2, topPos + LIST_Y + LIST_H + 2, COLOR_LIST_BG);

        if (!menu.blockEntity.hasCard()) {
            graphics.drawString(font, "insert a card to save/list locations", leftPos + LIST_X + 3, topPos + LIST_Y + 3, COLOR_TEXT_MUTED, false);
        } else if (cachedPoints.isEmpty()) {
            graphics.drawString(font, "no locations saved yet", leftPos + LIST_X + 3, topPos + LIST_Y + 3, COLOR_TEXT_MUTED, false);
        } else {
            int visibleRows = Math.min(LIST_ROWS, cachedPoints.size() - listScrollOffset);
            for (int i = 0; i < visibleRows; i++) {
                WarpPoint p = cachedPoints.get(listScrollOffset + i);
                int rowY = topPos + LIST_Y + i * ROW_H;
                int color = p.id().equals(selectedPointId) ? COLOR_ROW_SELECTED : COLOR_ROW;
                graphics.fill(leftPos + LIST_X, rowY, leftPos + LIST_X + LIST_W, rowY + ROW_H - 1, color);
                String line = p.name() + "  [" + shortDimensionName(p.dimension()) + "]";
                graphics.drawString(font, trimToWidth(line, LIST_W - 6), leftPos + LIST_X + 3, rowY + 3, COLOR_TEXT, false);
            }
        }
    }

    /**
     * Draws the dimension dropdown's open list, if any, as an overlay ON TOP of everything else
     * (including the player's own inventory slots) -- called from render() AFTER super.render()
     * so it layers correctly regardless of what's underneath it.
     */
    private void renderDimDropdown(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!dimDropdownOpen) return;

        int x = leftPos + 10;
        int y = topPos + DIM_BTN_Y + DIM_BTN_H + 2;
        int visibleRows = Math.min(DIM_VISIBLE_ROWS, cachedDimensions.size() - dimDropdownScroll);
        int height = Math.max(DIM_ROW_H, visibleRows * DIM_ROW_H);

        graphics.fill(x - 1, y - 1, x + LIST_W + 1, y + height + 1, 0xFF000000);
        graphics.fill(x, y, x + LIST_W, y + height, COLOR_LIST_BG);

        if (cachedDimensions.isEmpty()) {
            graphics.drawString(font, "(no dimensions)", x + 3, y + 2, COLOR_TEXT_MUTED, false);
            return;
        }

        for (int i = 0; i < visibleRows; i++) {
            ResourceKey<Level> dim = cachedDimensions.get(dimDropdownScroll + i);
            int rowY = y + i * DIM_ROW_H;
            boolean hovered = mouseX >= x && mouseX <= x + LIST_W && mouseY >= rowY && mouseY <= rowY + DIM_ROW_H;
            boolean isSelected = dim.equals(selectedDimension);
            int color = isSelected ? COLOR_ROW_SELECTED : hovered ? COLOR_ROW_HOVER : COLOR_ROW;
            graphics.fill(x, rowY, x + LIST_W, rowY + DIM_ROW_H - 1, color);
            graphics.drawString(font, trimToWidth(shortDimensionName(dim), LIST_W - 6), x + 3, rowY + 2, COLOR_TEXT, false);
        }
    }

    private static String shortDimensionName(ResourceKey<Level> dim) {
        net.minecraft.resources.ResourceLocation loc = dim.location();
        return loc.getNamespace().equals("minecraft") ? loc.getPath() : loc.toString();
    }

    private String trimToWidth(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        while (!text.isEmpty() && font.width(text + "..") > maxWidth) {
            text = text.substring(0, text.length() - 1);
        }
        return text + "..";
    }

    private boolean isOverList(double mouseX, double mouseY) {
        return mouseX >= leftPos + LIST_X && mouseX <= leftPos + LIST_X + LIST_W
                && mouseY >= topPos + LIST_Y && mouseY <= topPos + LIST_Y + LIST_H;
    }

    private boolean isOverDimDropdown(double mouseX, double mouseY) {
        if (!dimDropdownOpen) return false;
        int x = leftPos + 10;
        int y = topPos + DIM_BTN_Y + DIM_BTN_H + 2;
        int visibleRows = Math.min(DIM_VISIBLE_ROWS, cachedDimensions.size() - dimDropdownScroll);
        int height = Math.max(DIM_ROW_H, visibleRows * DIM_ROW_H);
        return mouseX >= x && mouseX <= x + LIST_W && mouseY >= y && mouseY <= y + height;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        renderDimDropdown(graphics, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // While the dropdown is open, it eats every click: a hit on one of its rows selects that
        // dimension, anything else just closes it again without acting on whatever is underneath
        // (the dim button itself re-closes/re-opens it through its own normal Button handling,
        // which still runs via super.mouseClicked below once dimDropdownOpen is false).
        if (dimDropdownOpen) {
            if (isOverDimDropdown(mouseX, mouseY)) {
                int x = leftPos + 10;
                int y = topPos + DIM_BTN_Y + DIM_BTN_H + 2;
                int visibleRows = Math.min(DIM_VISIBLE_ROWS, cachedDimensions.size() - dimDropdownScroll);
                int row = (int) ((mouseY - y) / DIM_ROW_H);
                if (row >= 0 && row < visibleRows) {
                    selectDimension(cachedDimensions.get(dimDropdownScroll + row));
                }
                return true;
            }
            dimDropdownOpen = false;
            if (!(mouseX >= dimButton.getX() && mouseX <= dimButton.getX() + dimButton.getWidth()
                    && mouseY >= dimButton.getY() && mouseY <= dimButton.getY() + dimButton.getHeight())) {
                return true;
            }
            // else: fall through so the button's own click toggles it back open normally.
        }

        int visibleRows = Math.min(LIST_ROWS, cachedPoints.size() - listScrollOffset);
        for (int i = 0; i < visibleRows; i++) {
            int rowY = topPos + LIST_Y + i * ROW_H;
            if (mouseX >= leftPos + LIST_X && mouseX <= leftPos + LIST_X + LIST_W
                    && mouseY >= rowY && mouseY <= rowY + ROW_H - 1) {
                selectSavedRow(cachedPoints.get(listScrollOffset + i));
                return true;
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (isOverDimDropdown(mouseX, mouseY) && cachedDimensions.size() > DIM_VISIBLE_ROWS) {
            dimDropdownScroll -= (int) Math.signum(scrollY);
            clampDimScroll();
            return true;
        }
        if (isOverList(mouseX, mouseY) && cachedPoints.size() > LIST_ROWS) {
            listScrollOffset -= (int) Math.signum(scrollY);
            clampListScroll();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, COLOR_TEXT_MUTED, false);
    }
}
