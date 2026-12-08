package com.worive.colorpicker.client.gui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import com.worive.colorpicker.client.color.BlockColors;
import com.worive.colorpicker.client.color.TexturePattern;
import com.worive.colorpicker.client.gui.PickerSettings.FilterMode;

import codechicken.nei.NEICPH;
import codechicken.nei.NEIClientConfig;
import codechicken.nei.api.INEIGuiHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Optional;

@Optional.Interface(iface = "codechicken.nei.api.INEIGuiHandler", modid = "NotEnoughItems")
abstract class ToolScreen extends GuiContainer implements INEIGuiHandler {

    static final int WIDTH = 272, PANEL_INSET = 6, SLOT = 18;
    static final int CONTENT_WIDTH = WIDTH - 2 * PANEL_INSET;
    static final int SECTION_PADDING = 6, SECTION_GAP = 5, FIRST_SECTION_TOP = SECTION_GAP;
    static final int INNER_X = PANEL_INSET + SECTION_PADDING, INNER_WIDTH = WIDTH - 2 * INNER_X;
    static final int HOTBAR_X = (WIDTH - 9 * SLOT - SLOT - 6) / 2, TRASH_X = HOTBAR_X + 9 * SLOT + 6;
    private static final int FILTER_BUTTON_W = 98, FILTER_BUTTON_H = 15;
    private static final int CLEAR_W = 54, CLEAR_X = WIDTH - INNER_X - CLEAR_W;
    static final int SLOT_GREY = 0xff8b8b8b;
    static final int LABEL = 0xff404040, MUTED = 0xff505050;
    private static final int SECTION_FILL = 0xffa8a8a8, SECTION_BORDER = 0xff373737;
    private static final List<String> TEXTURE_TYPE_DESCRIPTIONS = Arrays.asList(
        "Any shows all texture patterns",
        "Smooth shows textures like dirt and smooth sandstone",
        "Patterned shows designs like bricks and repeating tiles",
        "Outlined shows a visible border around each block");
    private static final TexturePattern[] TEXTURE_TYPES = TexturePattern.values();
    static final int TEXTURE_BUTTON_H = 12;
    private static final int TEXTURE_BUTTON_GAP = 3;
    private static final int TEXTURE_BUTTON_W = (INNER_WIDTH - (TEXTURE_TYPES.length - 1) * TEXTURE_BUTTON_GAP)
        / TEXTURE_TYPES.length;
    private static final int TEXTURE_BUTTON_STEP = TEXTURE_BUTTON_W + TEXTURE_BUTTON_GAP;
    private static final int TEXTURE_ROW_W = (TEXTURE_TYPES.length - 1) * TEXTURE_BUTTON_STEP + TEXTURE_BUTTON_W;
    private static final int TEXTURE_ROW_X = (WIDTH - TEXTURE_ROW_W) / 2;
    private static final ResourceLocation INVENTORY = new ResourceLocation("textures/gui/container/generic_54.png");
    private static final ResourceLocation WIDGETS = new ResourceLocation("textures/gui/widgets.png");
    static final ResourceLocation CREATIVE_TABS = new ResourceLocation(
        "textures/gui/container/creative_inventory/tabs.png");
    private static final int TAB_HEIGHT = 16, TAB_WIDTH = 104, GRADIENT_TAB_X = TAB_WIDTH + 1;
    private static final String PICKER_TITLE = "Color picker", GRADIENT_TITLE = "Gradient Helper";
    private static final int CHIP_TOP = SECTION_PADDING + FILTER_BUTTON_H + 4;
    private static final int CHIP_COLUMNS = 3, CHIP_COLUMN_GAP = 4, CHIP_ROW_GAP = 3;
    private static final int CHIP_W = (INNER_WIDTH - (CHIP_COLUMNS - 1) * CHIP_COLUMN_GAP) / CHIP_COLUMNS, CHIP_H = 14;
    private static final int POPUP_W = 214, POPUP_X = (WIDTH - POPUP_W) / 2;
    private static final int FILTER_ROW_H = 14, FILTER_LIST_Y = 20;
    private static final int CHOICE_H = 12, CHOICE_X = 90, CHOICE_W = 34, CHOICE_GAP = 2;
    private static final int EXCLUDE_W = 44, POPUP_BUTTON_W = 74, POPUP_BUTTON_H = 14;
    // NEI hides the item browser when guiLeft - 4 is at most 76.
    private static final int NEI_MIN_SIDEBAR_WIDTH = 81;
    private static final FilterMode[] FILTER_MODES = FilterMode.values();
    private static final Filter[] FILTERS = { new Filter(BlockColors.FULL, "Full cubes", false),
        new Filter(BlockColors.SOLID, "Collidable", false), new Filter(BlockColors.OPAQUE, "Transparent", true),
        new Filter(BlockColors.LOW_CONTRAST, "Low contrast", false),
        new Filter(BlockColors.SAME_TEXTURE, "Same texture", false),
        new Filter(BlockColors.NO_TILE_ENTITIES, "Tile entities", true),
        new Filter(BlockColors.NO_FALLING, "Falling blocks", "Falling", true),
        new Filter(BlockColors.HAS_RECIPE, "Has recipe", false) };
    private static final int POPUP_FOOTER_Y = FILTER_LIST_Y + FILTER_ROW_H * FILTERS.length + 3;
    private static final int POPUP_H = POPUP_FOOTER_Y + POPUP_BUTTON_H + 8;
    private static final int RESET_CONTROL = FILTERS.length * FILTER_MODES.length;
    private static final int DONE_CONTROL = RESET_CONTROL + 1;

    final GuiScreen parent;
    final int openKey;
    int hotbarY;
    private int panelHeight, filterSectionHeight;
    ItemStack held;
    int heldFrom = -1;
    boolean pickedUpThisClick;
    final PickerSettings settings;
    private final Consumer<Boolean> openTool;
    private final boolean gradient;
    private final RenderItem renderer = new RenderItem();
    private float scale;
    private boolean neiDispatchedDrop;
    private boolean filtersOpen;
    private int filterFocus = -1;

    ToolScreen(GuiScreen parent, int openKey, Consumer<Boolean> openTool, boolean gradient, PickerSettings settings) {
        // NEI uses the GuiContainer for panel bounds, while the tool manages its own slots.
        super(new Container() {

            @Override
            public boolean canInteractWith(EntityPlayer player) {
                return true;
            }
        });
        this.parent = parent;
        this.openKey = openKey;
        this.openTool = openTool;
        this.gradient = gradient;
        this.settings = settings;
    }

    @Override
    public void initGui() {
        layoutPanel(measureFilterSection());
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        int filterHeight = measureFilterSection();
        // Keep popup controls in place while filters are being edited.
        if (!filtersOpen && filterSectionHeight != filterHeight) {
            layoutPanel(filterHeight);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    abstract void layoutBelowFilters(int filterHeight);

    private void layoutPanel(int filterHeight) {
        filterSectionHeight = filterHeight;
        layoutBelowFilters(filterHeight);
        panelHeight = hotbarY + SLOT + SECTION_PADDING;
        boolean hasNei = Loader.isModLoaded("NotEnoughItems");
        int sideMargin = Math.min(hasNei ? NEI_MIN_SIDEBAR_WIDTH : 4, width / 3);
        int verticalMargin = Math.min(hasNei ? 44 : 10, height / 4);
        float widthScale = (width - 2f * sideMargin) / WIDTH;
        float heightScale = (height - verticalMargin) / (float) (panelHeight + TAB_HEIGHT);
        scale = Math.min(1, Math.min(widthScale, heightScale));
        xSize = Math.round(WIDTH * scale);
        ySize = Math.round((panelHeight + TAB_HEIGHT) * scale);
        guiLeft = (width - xSize) / 2;
        guiTop = (height - ySize) / 2;
    }

    @Override
    public void onGuiClosed() {
        // A client-side tool must not close or drop the cursor of the player's real container.
    }

    final void beginPanel() {
        GL11.glPushMatrix();
        GL11.glTranslatef(guiLeft, guiTop, 0);
        GL11.glScalef(scale, scale, scale);
        GL11.glTranslatef(0, TAB_HEIGHT, 0);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        if (gradient) {
            drawTab(0, PICKER_TITLE, false);
        } else if (canOpenGradient()) {
            drawTab(GRADIENT_TAB_X, GRADIENT_TITLE, false);
        }
        drawInventoryPanel(0, 0, WIDTH, panelHeight);
        drawTab(gradient ? GRADIENT_TAB_X : 0, gradient ? GRADIENT_TITLE : PICKER_TITLE, true);
        GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
    }

    private void drawTab(int x, String label, boolean active) {
        mc.getTextureManager()
            .bindTexture(CREATIVE_TABS);
        GL11.glColor4f(1, 1, 1, 1);
        int spriteHeight = 32;
        int u = x == 0 ? 0 : 28, v = active ? spriteHeight : 0;
        int top = TAB_HEIGHT / 2, bottom = TAB_HEIGHT - top + 4;
        // Crop the middle of the sprite, keeping the top bevel and the overlap with the panel.
        drawTabStrip(x, -TAB_HEIGHT, u, v, top);
        drawTabStrip(x, -TAB_HEIGHT + top, u, v + spriteHeight - bottom, bottom);
        int labelOffset = active ? 3 : 4;
        drawControlLabel(label, x, -TAB_HEIGHT + labelOffset, TAB_WIDTH, TAB_HEIGHT, LABEL, false, 6);
    }

    private void drawTabStrip(int x, int y, int u, int v, int height) {
        int spriteWidth = 28, edge = 7;
        drawTexturedModalRect(x, y, u, v, edge, height);
        func_152125_a(x + edge, y, u + edge, v, spriteWidth - 2 * edge, height, TAB_WIDTH - 2 * edge, height, 256, 256);
        drawTexturedModalRect(x + TAB_WIDTH - edge, y, u + spriteWidth - edge, v, edge, height);
    }

    private void drawInventoryPanel(int x, int y, int width, int height) {
        mc.getTextureManager()
            .bindTexture(INVENTORY);
        GL11.glColor4f(1, 1, 1, 1);
        int edge = 7, right = x + width - edge, bottom = y + height - edge;
        int textureRight = 176 - edge, textureBottom = 222 - edge;
        drawTexturedModalRect(x, y, 0, 0, edge, edge);
        drawTexturedModalRect(right, y, textureRight, 0, edge, edge);
        drawTexturedModalRect(x, bottom, 0, textureBottom, edge, edge);
        drawTexturedModalRect(right, bottom, textureRight, textureBottom, edge, edge);
        func_152125_a(x + edge, y, edge, 0, 1, edge, width - 2 * edge, edge, 256, 256);
        func_152125_a(x + edge, bottom, edge, textureBottom, 1, edge, width - 2 * edge, edge, 256, 256);
        func_152125_a(x, y + edge, 0, 8, edge, 1, edge, height - 2 * edge, 256, 256);
        func_152125_a(right, y + edge, textureRight, 8, edge, 1, edge, height - 2 * edge, 256, 256);
        func_152125_a(x + edge, y + edge, 8, 8, 1, 1, width - 2 * edge, height - 2 * edge, 256, 256);
    }

    final void drawSection(int top, int height) {
        outline(PANEL_INSET, top, CONTENT_WIDTH, height, SECTION_FILL, SECTION_BORDER);
    }

    final void drawInventorySlot(int x, int y) {
        mc.getTextureManager()
            .bindTexture(INVENTORY);
        GL11.glColor4f(1, 1, 1, 1);
        drawTexturedModalRect(x, y, 7, 17, SLOT, SLOT);
    }

    final void endPanel() {
        GL11.glPopMatrix();
    }

    @Override
    protected void drawHoveringText(List<String> lines, int x, int y, FontRenderer font) {
        int limit = Math.min(172, width - 10);
        List<String> wrapped = new ArrayList<>();
        int textWidth = 0;
        for (String line : lines) {
            if (font.getStringWidth(line) <= limit) {
                wrapped.add(line);
            } else {
                wrapped.addAll(font.listFormattedStringToWidth(line, limit));
            }
        }
        for (String line : wrapped) {
            textWidth = Math.max(textWidth, font.getStringWidth(line));
        }
        int left = x + 12 + textWidth <= width - 5 ? x + 12 : x - textWidth - 16;
        left = Math.max(5, Math.min(width - textWidth - 5, left));
        super.drawHoveringText(wrapped, left - 12, Math.max(16, y), font);
    }

    @Override
    protected final void mouseClicked(int mouseX, int mouseY, int button) {
        int x = localX(mouseX), y = localY(mouseY);
        if (filtersOpen) {
            if (button == 0) {
                clickFilterPopup(x, y);
            }
            return;
        }
        if (button == 0 && trashOutside(mouseX, mouseY)) {
            return;
        }
        neiDispatchedDrop = false;
        // NEI can dispatch a ghost drop inside GuiContainer.mouseClicked.
        super.mouseClicked(mouseX, mouseY, button);
        if (!neiDispatchedDrop && mc.currentScreen == this) {
            int tabX = gradient ? 0 : GRADIENT_TAB_X;
            if (button == 0 && canOpenGradient() && inside(x, y, tabX, -TAB_HEIGHT, TAB_WIDTH, TAB_HEIGHT)) {
                openTool.accept(!gradient);
            } else {
                clickPanel(x, y, button);
            }
        }
    }

    abstract void clickPanel(int x, int y, int button);

    abstract ItemStack hoveredStack(int x, int y);

    @Override
    public final boolean handleDragNDrop(GuiContainer gui, int mouseX, int mouseY, ItemStack stack, int button) {
        if (gui != this || filtersOpen) {
            return false;
        }
        neiDispatchedDrop = true;
        int x = localX(mouseX), y = localY(mouseY);
        if (dropGhostStack(x, y, stack) || (inventoryCheats() && inside(x, y, TRASH_X, hotbarY, SLOT, SLOT))) {
            stack.stackSize = 0;
            return true;
        }
        int slot = hotbarAt(x, y);
        if (slot < 0 || !canPlacePreview(stack)) {
            return false;
        }

        // Match NEI's slot drops: left-click places the stack and right-click places one.
        ItemStack existing = hotbar(slot);
        int count = sameStackType(stack, existing) ? existing.stackSize : 0;
        int limit = Math.min(stack.getMaxStackSize(), mc.thePlayer.inventory.getInventoryStackLimit());
        int added = Math.min(button == 0 ? stack.stackSize : 1, limit - count);
        if (added > 0) {
            ItemStack placed = stack.copy();
            placed.stackSize = count + added;
            putInventory(slot, placed);
            stack.stackSize -= added;
            clearHeld();
        }
        return true;
    }

    abstract boolean dropGhostStack(int x, int y, ItemStack stack);

    @Override
    protected final void handleMouseClick(Slot slot, int slotId, int clickedButton, int clickType) {
        // Vanilla click packets target real inventory slots. Tool slots are handled by clickPanel.
    }

    final void drawStack(ItemStack stack, int x, int y, boolean count) {
        ItemPreviews.draw(mc, renderer, stack, x, y, count);
    }

    final void drawCursor(ItemStack stack, int x, int y) {
        renderer.zLevel = 200;
        drawStack(stack, x - 8, y - 8, true);
        renderer.zLevel = 0;
    }

    final boolean filtersOpen() {
        return filtersOpen;
    }

    private boolean hasBlockFilters() {
        return settings.activeFilterCount() > 0;
    }

    private int measureFilterSection() {
        int rows = (settings.activeFilterCount() + CHIP_COLUMNS - 1) / CHIP_COLUMNS;
        return rows == 0 ? 2 * SECTION_PADDING + FILTER_BUTTON_H
            : CHIP_TOP + rows * CHIP_H + (rows - 1) * CHIP_ROW_GAP + SECTION_PADDING;
    }

    final void drawBlockFilters(int top, int mouseX, int mouseY) {
        drawSection(top, filterSectionHeight);
        int y = top + SECTION_PADDING;
        drawAction(
            "Block filters (" + settings.activeFilterCount() + ")",
            INNER_X,
            y,
            FILTER_BUTTON_W,
            FILTER_BUTTON_H,
            mouseX,
            mouseY,
            true);
        drawAction("Clear", CLEAR_X, y, CLEAR_W, FILTER_BUTTON_H, mouseX, mouseY, hasBlockFilters());
        drawFilterChips(top + CHIP_TOP, top + filterSectionHeight - SECTION_PADDING, mouseX, mouseY);
    }

    final boolean clickBlockFilters(int top, int x, int y) {
        int buttonY = top + SECTION_PADDING;
        if (inside(x, y, INNER_X, buttonY, FILTER_BUTTON_W, FILTER_BUTTON_H)) {
            filtersOpen = true;
            filterFocus = -1;
        } else if (inside(x, y, CLEAR_X, buttonY, CLEAR_W, FILTER_BUTTON_H)) {
            settings.clearBlockFilters();
        } else {
            Filter filter = filterChipAt(x, y, top);
            if (filter == null) {
                return false;
            }
            filter.setMode(settings, FilterMode.ANY);
        }
        return true;
    }

    private void drawFilterChips(int top, int bottom, int mouseX, int mouseY) {
        int position = 0;
        for (Filter filter : FILTERS) {
            FilterMode mode = filter.mode(settings);
            if (mode == FilterMode.ANY) {
                continue;
            }
            int x = chipX(position), y = chipY(top, position++);
            if (y + CHIP_H > bottom) {
                break;
            }
            boolean hovered = inside(mouseX, mouseY, x, y, CHIP_W, CHIP_H);
            drawTag(filter.chipName, x, y, CHIP_W, CHIP_H, mode, hovered);
        }
    }

    private void drawTag(String label, int x, int y, int w, int h, FilterMode mode, boolean hovered) {
        int fill = mode == FilterMode.ONLY ? (hovered ? 0xff3d6347 : 0xff33563c) : (hovered ? 0xffb52b2b : 0xffa21d1d);
        drawRect(x, y, x + w, y + h, fill);
        drawControlLabel(label, x, y, w, h, 0xffffff, true, 1);
    }

    final void drawControlLabel(String label, int x, int y, int w, int h, int color, boolean shadow, int padding) {
        int textWidth = fontRendererObj.getStringWidth(label);
        float textScale = padding == 0 ? 1f : Math.min(1f, (w - 2f * padding) / (textWidth + (shadow ? 1 : 0)));
        // Glyphs can occupy eight rows, with a ninth for the shadow.
        float top = y + (h - (fontRendererObj.FONT_HEIGHT - (shadow ? 0 : 1)) * textScale) / 2f;
        if (textScale == 1f) {
            fontRendererObj.drawString(label, x + (w - textWidth) / 2, Math.round(top), color, shadow);
            return;
        }
        GL11.glPushMatrix();
        GL11.glTranslatef(x + (w - textWidth * textScale) / 2f, top, 0);
        GL11.glScalef(textScale, textScale, 1);
        fontRendererObj.drawString(label, 0, 0, color, shadow);
        GL11.glPopMatrix();
    }

    private static int chipX(int position) {
        return INNER_X + position % CHIP_COLUMNS * (CHIP_W + CHIP_COLUMN_GAP);
    }

    private static int chipY(int top, int position) {
        return top + position / CHIP_COLUMNS * (CHIP_H + CHIP_ROW_GAP);
    }

    final Filter filterChipAt(int x, int y, int top) {
        int position = 0;
        for (Filter filter : FILTERS) {
            if (filter.mode(settings) != FilterMode.ANY) {
                if (inside(x, y, chipX(position), chipY(top + CHIP_TOP, position), CHIP_W, CHIP_H)) {
                    return filter;
                }
                position++;
            }
        }
        return null;
    }

    final List<String> filterChipTooltip(Filter filter) {
        return Arrays.asList(filter.name + " (" + filter.mode(settings).label + ")", "Click to remove");
    }

    final void drawFilterPopup(int mouseX, int mouseY) {
        if (!filtersOpen) {
            return;
        }
        int top = popupTop();
        drawRect(0, 0, WIDTH, panelHeight, 0x50000000);
        drawInventoryPanel(POPUP_X, top, POPUP_W, POPUP_H);
        fontRendererObj.drawString("Block filters", POPUP_X + 8, top + 8, LABEL);
        for (int row = 0; row < FILTERS.length; row++) {
            Filter filter = FILTERS[row];
            int y = popupFilterY(row);
            fontRendererObj.drawString(filter.name, POPUP_X + 8, y + 2, LABEL);
            FilterMode currentMode = filter.mode(settings);
            for (int col = 0; col < FILTER_MODES.length; col++) {
                FilterMode mode = FILTER_MODES[col];
                int x = popupChoiceX(col), w = popupChoiceWidth(col);
                boolean selected = currentMode == mode;
                boolean hovered = inside(mouseX, mouseY, x, y, w, CHOICE_H);
                if (filterFocus == row * FILTER_MODES.length + col) {
                    drawButtonFocus(x, y, w, CHOICE_H);
                }
                if (selected && mode != FilterMode.ANY) {
                    drawTag(mode.label, x, y, w, CHOICE_H, mode, hovered);
                } else {
                    drawCompactAction(mode.label, x, y, w, CHOICE_H, hovered, selected);
                }
            }
        }
        int footer = top + POPUP_FOOTER_Y;
        drawPopupAction("Reset filters", popupButtonX(false), footer, RESET_CONTROL, mouseX, mouseY, hasBlockFilters());
        drawPopupAction("Done", popupButtonX(true), footer, DONE_CONTROL, mouseX, mouseY, true);
    }

    private void drawPopupAction(String label, int x, int y, int index, int mouseX, int mouseY, boolean enabled) {
        if (filterFocus == index) {
            drawButtonFocus(x, y, POPUP_BUTTON_W, POPUP_BUTTON_H);
        }
        drawAction(label, x, y, POPUP_BUTTON_W, POPUP_BUTTON_H, mouseX, mouseY, enabled);
    }

    private int popupTop() {
        return panelHeight - POPUP_H - 8;
    }

    private int popupFilterY(int row) {
        return popupTop() + FILTER_LIST_Y + row * FILTER_ROW_H;
    }

    private static int popupChoiceX(int col) {
        return POPUP_X + CHOICE_X + col * (CHOICE_W + CHOICE_GAP);
    }

    private static int popupChoiceWidth(int col) {
        return col == FilterMode.EXCLUDE.ordinal() ? EXCLUDE_W : CHOICE_W;
    }

    private static int popupButtonX(boolean done) {
        return done ? POPUP_X + POPUP_W - 9 - POPUP_BUTTON_W : POPUP_X + 9;
    }

    private void clickFilterPopup(int x, int y) {
        int top = popupTop(), footer = top + POPUP_FOOTER_Y;
        int offset = y - top - FILTER_LIST_Y;
        if (offset >= 0 && offset < FILTERS.length * FILTER_ROW_H && offset % FILTER_ROW_H < CHOICE_H) {
            int row = offset / FILTER_ROW_H;
            for (int col = 0; col < FILTER_MODES.length; col++) {
                if (inside(x, y, popupChoiceX(col), popupFilterY(row), popupChoiceWidth(col), CHOICE_H)) {
                    activateFilterControl(row * FILTER_MODES.length + col);
                    return;
                }
            }
        }
        if (inside(x, y, popupButtonX(false), footer, POPUP_BUTTON_W, POPUP_BUTTON_H)) {
            activateFilterControl(RESET_CONTROL);
        } else if (inside(x, y, popupButtonX(true), footer, POPUP_BUTTON_W, POPUP_BUTTON_H)
            || !inside(x, y, POPUP_X, top, POPUP_W, POPUP_H)) {
                activateFilterControl(DONE_CONTROL);
            }
    }

    final boolean handleFilterPopupKey(int key) {
        if (!filtersOpen) {
            return false;
        }
        if (key == Keyboard.KEY_ESCAPE || key == openKey || key == mc.gameSettings.keyBindInventory.getKeyCode()) {
            filtersOpen = false;
        } else if (key == Keyboard.KEY_TAB) {
            int direction = isShiftKeyDown() ? -1 : 1;
            int start = filterFocus < 0 && direction < 0 ? 0 : filterFocus;
            filterFocus = Math.floorMod(start + direction, DONE_CONTROL + 1);
        } else if (filterFocus >= 0
            && (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER || key == Keyboard.KEY_SPACE)) {
                activateFilterControl(filterFocus);
            }
        return true;
    }

    private void activateFilterControl(int index) {
        if (index < RESET_CONTROL) {
            Filter filter = FILTERS[index / FILTER_MODES.length];
            filter.setMode(settings, FILTER_MODES[index % FILTER_MODES.length]);
        } else if (index == RESET_CONTROL) {
            settings.clearBlockFilters();
        } else {
            filtersOpen = false;
        }
    }

    final void drawSlider(SteppedSlider slider, String label, String value, int step, boolean focused,
        boolean highlighted, int fill, boolean showTicks) {
        int labelY = slider.y - SteppedSlider.LABEL_OFFSET;
        fontRendererObj.drawString(label, slider.x, labelY, LABEL);
        fontRendererObj
            .drawString(value, slider.x + slider.width - fontRendererObj.getStringWidth(value), labelY, LABEL);
        if (focused) {
            drawButtonFocus(slider.x, slider.y, slider.width, SteppedSlider.HEIGHT);
        }
        frame(slider.x, slider.y, slider.width, SteppedSlider.HEIGHT, SLOT_GREY, true);
        int selected = slider.stepX(step);
        drawRect(slider.x + 1, slider.y + 1, selected, slider.y + SteppedSlider.HEIGHT - 1, fill);
        if (showTicks) {
            for (int i = 0; i <= slider.lastStep; i++) {
                int tick = slider.stepX(i);
                int ink = tick < selected ? 0xffffffff : LABEL;
                drawRect(tick, slider.y + 3, tick + 1, slider.y + SteppedSlider.HEIGHT - 3, ink);
            }
        }
        drawSliderThumb(selected - 3, slider.y, SteppedSlider.HEIGHT, highlighted);
    }

    static void drawButtonFocus(int x, int y, int width, int height) {
        drawRect(x - 1, y - 1, x + width + 1, y + height + 1, LABEL);
    }

    final void drawTextureTypeButtons(int top, TexturePattern selected, int mouseX, int mouseY, boolean focused) {
        drawRect(INNER_X, top - 14, WIDTH - INNER_X, top - 13, SECTION_BORDER);
        fontRendererObj.drawString("Texture type", INNER_X, top - 11, LABEL);
        int hovered = textureTypeAt(mouseX, mouseY, top);
        for (int i = 0; i < TEXTURE_TYPES.length; i++) {
            int x = TEXTURE_ROW_X + i * TEXTURE_BUTTON_STEP;
            boolean active = TEXTURE_TYPES[i] == selected;
            boolean highlighted = !active && hovered == i;
            if (focused && active) {
                drawButtonFocus(x, top, TEXTURE_BUTTON_W, TEXTURE_BUTTON_H);
            }
            drawChoiceTexture(x, top, TEXTURE_BUTTON_W, TEXTURE_BUTTON_H, highlighted, active);
            drawControlLabel(
                TEXTURE_TYPES[i].label,
                x,
                top,
                TEXTURE_BUTTON_W,
                TEXTURE_BUTTON_H,
                highlighted ? 0xff202020 : 0xffffff,
                false,
                2);
        }
    }

    static int textureTypeAt(int x, int y, int top) {
        int offset = x - TEXTURE_ROW_X;
        return inside(x, y, TEXTURE_ROW_X, top, TEXTURE_ROW_W, TEXTURE_BUTTON_H)
            && offset % TEXTURE_BUTTON_STEP < TEXTURE_BUTTON_W ? offset / TEXTURE_BUTTON_STEP : -1;
    }

    static List<String> textureTypeTooltip(int step) {
        return Collections.singletonList(TEXTURE_TYPE_DESCRIPTIONS.get(step));
    }

    static int textureTypeKeyStep(TexturePattern selected, int key) {
        return orderedChoiceKeyStep(selected.ordinal(), TEXTURE_TYPES.length - 1, key);
    }

    private static int orderedChoiceKeyStep(int step, int lastStep, int key) {
        switch (key) {
            case Keyboard.KEY_LEFT:
                return Math.max(0, step - 1);
            case Keyboard.KEY_RIGHT:
                return Math.min(lastStep, step + 1);
            case Keyboard.KEY_HOME:
                return 0;
            case Keyboard.KEY_END:
                return lastStep;
            default:
                return -1;
        }
    }

    static final class SteppedSlider {

        static final int HEIGHT = 11, LABEL_OFFSET = 11;
        private static final int INSET = 4;
        private final int x, y, width, range, lastStep;

        SteppedSlider(int x, int y, int width, int steps) {
            this.x = x;
            this.y = y;
            this.width = width;
            range = width - 2 * INSET - 1;
            lastStep = steps - 1;
        }

        boolean contains(int pointerX, int pointerY) {
            return inside(pointerX, pointerY, x, y, width, HEIGHT);
        }

        int mouseStep(int pointerX) {
            return clamp(Math.round((pointerX - x - INSET) * lastStep / (float) range));
        }

        int keyStep(int step, int key) {
            return orderedChoiceKeyStep(step, lastStep, key);
        }

        private int clamp(int step) {
            return Math.max(0, Math.min(lastStep, step));
        }

        private int stepX(int step) {
            return x + INSET + Math.round(step * range / (float) lastStep);
        }
    }

    final void drawAction(String label, int x, int y, int w, int h, int mouseX, int mouseY, boolean enabled) {
        boolean hovered = enabled && inside(mouseX, mouseY, x, y, w, h);
        drawButtonTexture(x, y, w, h, enabled, hovered);
        drawControlLabel(label, x, y, w, h, enabled ? (hovered ? 0xffffa0 : 0xe0e0e0) : 0xa0a0a0, true, 0);
    }

    private void drawButtonTexture(int x, int y, int w, int h, boolean enabled, boolean highlighted) {
        drawButtonTexture(x, y, w, h, enabled ? (highlighted ? 86 : 66) : 46, false);
    }

    final void drawChoiceTexture(int x, int y, int w, int h, boolean highlighted, boolean selected) {
        drawButtonTexture(x, y, w, h, highlighted ? 86 : 66, selected);
    }

    private void drawButtonTexture(int x, int y, int w, int h, int v, boolean selected) {
        mc.getTextureManager()
            .bindTexture(WIDGETS);
        GL11.glColor4f(selected ? 0.35f : 1f, selected ? 0.65f : 1f, selected ? 0.26f : 1f, 1f);
        int left = w / 2, right = w - left;
        // Crop from the middle to keep the vanilla bevel intact on shorter buttons.
        int top = h / 2, bottom = h - top;
        drawTexturedModalRect(x, y, 0, v, left, top);
        drawTexturedModalRect(x + left, y, 200 - right, v, right, top);
        drawTexturedModalRect(x, y + top, 0, v + 20 - bottom, left, bottom);
        drawTexturedModalRect(x + left, y + top, 200 - right, v + 20 - bottom, right, bottom);
        GL11.glColor4f(1, 1, 1, 1);
    }

    private void drawCompactAction(String label, int x, int y, int w, int h, boolean hovered, boolean selected) {
        int fill = selected ? 0xffa4a4a4 : hovered ? 0xffececec : 0xffd0d0d0;
        outline(x, y, w, h, fill, selected ? 0xff535353 : 0xff8a8a8a);
        drawControlLabel(label, x, y, w, h, LABEL, false, 0);
    }

    static void drawSliderThumb(int x, int y, int h, boolean highlighted) {
        outline(x, y, 7, h, highlighted ? 0xfff0f0f0 : 0xffcccccc, 0xff474747);
    }

    static void outline(int x, int y, int w, int h, int fill, int edge) {
        drawRect(x, y, x + w, y + h, edge);
        drawRect(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    static final class Filter {

        private final int bit;
        private final String name, chipName;
        private final boolean inverted;

        Filter(int bit, String name, boolean inverted) {
            this(bit, name, name, inverted);
        }

        Filter(int bit, String name, String chipName, boolean inverted) {
            this.bit = bit;
            this.name = name;
            this.chipName = chipName;
            this.inverted = inverted;
        }

        FilterMode mode(PickerSettings settings) {
            FilterMode mode = settings.filterMode(bit);
            return inverted ? mode.inverted() : mode;
        }

        void setMode(PickerSettings settings, FilterMode mode) {
            settings.setFilterMode(bit, inverted ? mode.inverted() : mode);
        }
    }

    final void drawTrash(int x, int y, boolean enabled) {
        drawInventorySlot(x, y);
        int ink = enabled ? LABEL : 0xff767676;
        for (int i = 0; i < 12; i++) {
            drawRect(x + 3 + i, y + 3 + i, x + 4 + i, y + 4 + i, ink);
            drawRect(x + 14 - i, y + 3 + i, x + 15 - i, y + 4 + i, ink);
        }
    }

    static void highlight(int x, int y, int mouseX, int mouseY) {
        if (inside(mouseX, mouseY, x, y, SLOT, SLOT)) {
            drawRect(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, 0x50ffffff);
        }
    }

    final boolean creative() {
        return mc.playerController != null && mc.playerController.isInCreativeMode();
    }

    final boolean inventoryCheats() {
        return creative() || (Loader.isModLoaded("NotEnoughItems") && NEIClientConfig.hasSMPCounterPart()
            && NEIClientConfig.canPerformAction("item")
            && NEIClientConfig.canPerformAction("delete"));
    }

    final boolean canPlacePreview(ItemStack stack) {
        return creative() || (inventoryCheats() && NEIClientConfig.canCheatItem(stack));
    }

    final boolean canOpenGradient() {
        return mc.isSingleplayer() || inventoryCheats();
    }

    final void putInventory(int slot, ItemStack stack) {
        if (creative()) {
            mc.thePlayer.inventory.setInventorySlotContents(slot, stack);
            mc.playerController.sendSlotPacket(stack, slot < 9 ? 36 + slot : slot);
        } else if (inventoryCheats()) {
            // NEI addresses the player's inventory directly and publishes the change from the server.
            NEICPH.sendSetSlot(slot, stack, false);
        }
    }

    final int hotbarAt(int x, int y) {
        return inside(x, y, HOTBAR_X, hotbarY, 9 * SLOT, SLOT) ? (x - HOTBAR_X) / SLOT : -1;
    }

    final ItemStack hotbar(int slot) {
        return mc.thePlayer.inventory.getStackInSlot(slot);
    }

    final void placeHeld(int slot) {
        if (heldFrom >= 0) {
            if (inventoryCheats() && slot != heldFrom && ItemStack.areItemStacksEqual(held, hotbar(heldFrom))) {
                ItemStack target = hotbar(slot);
                if (sameStackType(held, target)) {
                    int limit = Math.min(held.getMaxStackSize(), mc.thePlayer.inventory.getInventoryStackLimit());
                    int moved = Math.min(held.stackSize, limit - target.stackSize);
                    if (moved > 0) {
                        ItemStack combined = target.copy();
                        combined.stackSize += moved;
                        ItemStack remainder = held.copy();
                        remainder.stackSize -= moved;
                        putInventory(heldFrom, remainder.stackSize > 0 ? remainder : null);
                        putInventory(slot, combined);
                    }
                } else {
                    putInventory(heldFrom, target);
                    putInventory(slot, held);
                }
            }
        } else if (canPlacePreview(held)) {
            putInventory(slot, held);
        }
        clearHeld();
    }

    private static boolean sameStackType(ItemStack stack, ItemStack other) {
        return other != null && stack.isItemEqual(other) && ItemStack.areItemStackTagsEqual(stack, other);
    }

    final boolean trashOutside(int mouseX, int mouseY) {
        if (held == null || !inventoryCheats() || inside(mouseX, mouseY, guiLeft, guiTop, xSize, ySize)) {
            return false;
        }
        discardHeld();
        return true;
    }

    final void discardHeld() {
        if (heldFrom >= 0 && inventoryCheats() && ItemStack.areItemStacksEqual(held, hotbar(heldFrom))) {
            putInventory(heldFrom, null);
        }
        clearHeld();
    }

    final void clearHeld() {
        held = null;
        heldFrom = -1;
        pickedUpThisClick = false;
    }

    final int localX(int x) {
        return (int) Math.floor((x - guiLeft) / scale);
    }

    final int localY(int y) {
        return (int) Math.floor((y - guiTop) / scale) - TAB_HEIGHT;
    }

    static boolean inside(int x, int y, int left, int top, int w, int h) {
        return x >= left && x < left + w && y >= top && y < top + h;
    }

    static void frame(int x, int y, int w, int h, int fill, boolean inset) {
        int light = 0xffffffff, dark = 0xff424242;
        drawRect(x, y, x + w, y + h, inset ? dark : light);
        drawRect(x + 1, y + 1, x + w, y + h, inset ? light : dark);
        drawRect(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }
}
