package com.worive.colorpicker.client.gui;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.item.ItemStack;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import com.worive.colorpicker.client.color.BlockColors;
import com.worive.colorpicker.client.color.Gradient;

public final class GradientScreen extends ToolScreen {

    private static final int SLOT_STEP = (INNER_WIDTH - SLOT) / (Gradient.SLOTS - 1);
    private static final int ROW_WIDTH = (Gradient.SLOTS - 1) * SLOT_STEP + SLOT;
    private static final int ROW_X = (WIDTH - ROW_WIDTH) / 2;
    private static final int ANCHOR_CLEAR_Y = FIRST_SECTION_TOP + SECTION_PADDING;
    private static final int ANCHOR_CLEAR_W = 43, ANCHOR_CLEAR_H = 15;
    private static final int ANCHOR_CLEAR_X = WIDTH - INNER_X - ANCHOR_CLEAR_W;
    private static final int INPUT_Y = ANCHOR_CLEAR_Y + ANCHOR_CLEAR_H + SECTION_GAP;
    private static final int SLOT_LABEL_OFFSET = SLOT + 2, SLOT_LABEL_H = 10;
    private static final int TEXTURE_TYPE_Y = INPUT_Y + SLOT_LABEL_OFFSET + SLOT_LABEL_H + SECTION_GAP + 14;
    private static final int FILTER_TOP = TEXTURE_TYPE_Y + TEXTURE_BUTTON_H + SECTION_PADDING + SECTION_GAP;
    private static final int OUTPUT_H = 2 * SECTION_PADDING + SLOT_LABEL_OFFSET + SLOT_LABEL_H;
    private static final int ALTERNATIVES_OFFSET = 25, EDITOR_H = ALTERNATIVES_OFFSET + SLOT + SECTION_PADDING;
    private static final int APPLY_W = 95, APPLY_H = 20, APPLY_X = WIDTH - INNER_X - APPLY_W;
    private static final int NAV_W = 35, NAV_H = 13;
    private static final int NEXT_X = WIDTH - INNER_X - NAV_W, PREV_X = NEXT_X - NAV_W - 3;
    private static final int PIN_COLOR = 0xff33563c, EDIT_COLOR = 0xff4c587b;

    private final BlockColors colors;
    private final Gradient gradient;
    private int outputLabelY, outputTop, outputY, editorY, alternativesY, navY, applyY;
    private int startX, startY;
    private boolean patternFocused;
    private int pointerX, pointerY;
    private int noticeTicks;
    private int editedSlot = -1;

    public GradientScreen(GuiScreen parent, BlockColors colors, PickerSettings settings, Gradient gradient, int openKey,
        Consumer<Boolean> openTool) {
        super(parent, openKey, openTool, true, settings);
        this.colors = colors;
        this.gradient = gradient;
    }

    @Override
    void layoutBelowFilters(int filterHeight) {
        outputLabelY = FILTER_TOP + filterHeight + SECTION_GAP;
        outputTop = outputLabelY + 12;
        outputY = outputTop + SECTION_PADDING;
        editorY = outputTop + OUTPUT_H + SECTION_GAP;
        alternativesY = editorY + ALTERNATIVES_OFFSET;
        navY = editorY + SECTION_PADDING;
        applyY = editorY + EDITOR_H + SECTION_GAP;
        hotbarY = applyY + APPLY_H + 10 + SECTION_GAP;
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (noticeTicks > 0) {
            noticeTicks--;
        }
        if (!canOpenGradient()) {
            mc.displayGuiScreen(parent);
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        super.drawScreen(mouseX, mouseY, partialTicks);
        if (!filtersOpen() && held == null) {
            drawDetails(mouseX, mouseY, pointerX, pointerY);
        }
        GL11.glEnable(GL11.GL_DEPTH_TEST);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        updateGradient();
        int x = localX(mouseX), y = localY(mouseY);
        pointerX = x;
        pointerY = y;
        beginPanel();
        drawSection(FIRST_SECTION_TOP, FILTER_TOP - FIRST_SECTION_TOP - SECTION_GAP);
        drawSection(outputTop, OUTPUT_H);
        int anchorLabelY = ANCHOR_CLEAR_Y + 4;
        fontRendererObj.drawString("Anchor Blocks", INNER_X, anchorLabelY, LABEL);
        if (noticeTicks > 0) {
            fontRendererObj.drawString("Use a block", 93, anchorLabelY, LABEL);
        }
        drawAction("Clear", ANCHOR_CLEAR_X, ANCHOR_CLEAR_Y, ANCHOR_CLEAR_W, ANCHOR_CLEAR_H, x, y, hasOutput());
        fontRendererObj.drawString(
            colors.isIndexed() ? "Generated Gradient" : "Generating Gradient",
            INNER_X,
            outputLabelY,
            LABEL);
        drawBlockFilters(FILTER_TOP, x, y);
        fontRendererObj.drawString("Hotbar", HOTBAR_X, hotbarY - 10, LABEL);

        int anchors = 0, steps = 0;
        for (int i = 0; i < Gradient.SLOTS; i++) {
            int sx = ROW_X + i * SLOT_STEP;
            ItemStack input = gradient.input(i), output = gradient.output(i);
            drawSlot(input, sx, INPUT_Y, x, y, false);
            drawSlot(output, sx, outputY, x, y, false);
            drawSlot(heldFrom == i ? null : hotbar(i), HOTBAR_X + i * SLOT, hotbarY, x, y, true);
            if (input != null) {
                drawSlotBadge("PIN", sx, outputY, PIN_COLOR);
                anchors++;
            } else {
                drawSlotNumber(i + 1, sx, INPUT_Y);
                if (output != null) {
                    steps++;
                    if (i == editedSlot) {
                        drawSlotFocus(sx, outputY);
                        drawSlotBadge("EDIT", sx, outputY, EDIT_COLOR);
                    } else {
                        drawAlternativeRank(i, sx);
                    }
                }
            }
        }
        drawEditor(x, y, anchors, steps);
        drawTrash(TRASH_X, hotbarY, inventoryCheats());
        highlight(TRASH_X, hotbarY, x, y);
        drawTextureTypeButtons(TEXTURE_TYPE_Y, settings.pattern(), x, y, patternFocused);
        drawAction("Apply to hotbar", APPLY_X, applyY, APPLY_W, APPLY_H, x, y, creative() && hasOutput());
        drawCursor(held, x, y);
        drawFilterPopup(x, y);
        endPanel();
    }

    private void drawSlot(ItemStack stack, int sx, int sy, int x, int y, boolean count) {
        drawInventorySlot(sx, sy);
        drawStack(stack, sx + 1, sy + 1, count);
        highlight(sx, sy, x, y);
    }

    private void updateGradient() {
        gradient.update(colors, settings.filters());
        if (editedSlot >= 0 && gradient.alternativeCount(editedSlot) == 0) {
            editedSlot = -1;
        }
    }

    private void drawSlotBadge(String label, int x, int row, int color) {
        int y = row + SLOT_LABEL_OFFSET;
        drawRect(x, y, x + SLOT, y + SLOT_LABEL_H, color);
        drawControlLabel(label, x, y, SLOT, SLOT_LABEL_H, 0xffffff, true, 1);
    }

    private void drawSlotNumber(int number, int x, int row) {
        drawControlLabel(Integer.toString(number), x, row + SLOT_LABEL_OFFSET, SLOT, SLOT_LABEL_H, MUTED, false, 0);
    }

    private void drawAlternativeRank(int slot, int x) {
        String label = (gradient.rank(slot) + 1) + "/" + gradient.alternativeCount(slot);
        drawControlLabel(label, x, outputY + SLOT_LABEL_OFFSET, SLOT, SLOT_LABEL_H, LABEL, false, 1);
    }

    private static void drawSlotFocus(int x, int y) {
        int edge = 0xff212121;
        drawRect(x - 1, y - 1, x + SLOT + 1, y, edge);
        drawRect(x - 1, y + SLOT, x + SLOT + 1, y + SLOT + 1, edge);
        drawRect(x - 1, y, x, y + SLOT, edge);
        drawRect(x + SLOT, y, x + SLOT + 1, y + SLOT, edge);
    }

    private void drawEditor(int x, int y, int anchors, int steps) {
        drawSection(editorY, EDITOR_H);
        if (editedSlot < 0) {
            fontRendererObj.drawString("Slot alternatives", INNER_X, editorY + SECTION_PADDING, LABEL);
            String hint = anchors < 2 ? "Add two anchors with a gap"
                : steps == 0 ? "No generated steps" : "Scroll over a result to edit it";
            fontRendererObj.drawString(hint, INNER_X, editorY + 21, MUTED);
            return;
        }

        int rank = gradient.rank(editedSlot), count = gradient.alternativeCount(editedSlot);
        String title = "Slot " + (editedSlot + 1)
            + " - "
            + gradient.output(editedSlot)
                .getDisplayName();
        fontRendererObj.drawString(
            fontRendererObj.trimStringToWidth(title, PREV_X - INNER_X - 4),
            INNER_X,
            editorY + SECTION_PADDING,
            LABEL);
        fontRendererObj.drawString("Alt " + (rank + 1) + " of " + count, INNER_X, editorY + 16, MUTED);
        drawAction("< Prev", PREV_X, navY, NAV_W, NAV_H, x, y, rank > 0);
        drawAction("Next >", NEXT_X, navY, NAV_W, NAV_H, x, y, rank + 1 < count);
        int first = firstVisibleAlternative();
        for (int i = first; i < Math.min(first + Gradient.SLOTS, count); i++) {
            int sx = ROW_X + (i - first) * SLOT_STEP;
            drawSlot(gradient.alternative(editedSlot, i), sx, alternativesY, x, y, false);
            if (i == rank) {
                drawSlotFocus(sx, alternativesY);
            }
        }
    }

    private int firstVisibleAlternative() {
        return Math.max(
            0,
            Math.min(
                gradient.rank(editedSlot) - Gradient.SLOTS / 2,
                gradient.alternativeCount(editedSlot) - Gradient.SLOTS));
    }

    private int alternativeAt(int x, int y) {
        int slot = slotAt(x, y, alternativesY);
        if (editedSlot < 0 || slot < 0) {
            return -1;
        }
        int rank = firstVisibleAlternative() + slot;
        return rank < gradient.alternativeCount(editedSlot) ? rank : -1;
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0 || mc.currentScreen != this || filtersOpen() || held != null || !canOpenGradient()) {
            return;
        }
        int x = localX(Mouse.getEventX() * width / mc.displayWidth);
        int y = localY(height - Mouse.getEventY() * height / mc.displayHeight - 1);
        updateGradient();
        int slot = slotAt(x, y, outputY);
        if (slot >= 0 && gradient.alternativeCount(slot) > 0) {
            editedSlot = slot;
            patternFocused = false;
            gradient.cycle(slot, -Integer.signum(wheel));
        } else if (alternativeAt(x, y) >= 0) {
            gradient.cycle(editedSlot, -Integer.signum(wheel));
        }
    }

    @Override
    ItemStack hoveredStack(int x, int y) {
        if (held != null || filtersOpen()) {
            return null;
        }
        int input = slotAt(x, y, INPUT_Y);
        if (input >= 0) {
            return gradient.input(input);
        }
        int output = slotAt(x, y, outputY);
        if (output >= 0) {
            return gradient.output(output);
        }
        int alternative = alternativeAt(x, y);
        if (alternative >= 0) {
            return gradient.alternative(editedSlot, alternative);
        }
        int hotbar = hotbarAt(x, y);
        return hotbar >= 0 ? hotbar(hotbar) : null;
    }

    private void drawDetails(int mouseX, int mouseY, int x, int y) {
        Filter filter = filterChipAt(x, y, FILTER_TOP);
        int input = slotAt(x, y, INPUT_Y), output = slotAt(x, y, outputY);
        int hotbar = hotbarAt(x, y);
        List<String> lines = null;
        int textureType = textureTypeAt(x, y, TEXTURE_TYPE_Y);
        int rankLabel = rowSlotAt(x, y, outputY + SLOT_LABEL_OFFSET, SLOT_LABEL_H);
        int alternative = alternativeAt(x, y);
        if (rankLabel >= 0 && gradient.alternativeCount(rankLabel) > 0) {
            lines = Arrays.asList("Slot " + (rankLabel + 1), "Click or scroll over the block to edit alternatives");
        } else if (alternative >= 0) {
            renderToolTip(gradient.alternative(editedSlot, alternative), mouseX, mouseY);
        } else if (filter != null) {
            lines = filterChipTooltip(filter);
        } else if (textureType >= 0) {
            lines = textureTypeTooltip(textureType);
        } else if (inside(x, y, APPLY_X, applyY, APPLY_W, APPLY_H)) {
            if (!creative()) {
                lines = Arrays.asList("Available in Creative or Creative+");
            } else {
                lines = Arrays.asList(hasOutput() ? "Clears hotbar slots with no output" : "Add an input block first");
            }
        } else if (inside(x, y, TRASH_X, hotbarY, SLOT, SLOT)) {
            lines = inventoryCheats() ? Arrays.asList("Destroy Item", "Shift-click to clear the hotbar")
                : Arrays.asList("Available in Creative or NEI Cheat Mode");
        } else if (input >= 0) {
            ItemStack stack = gradient.input(input);
            lines = stack == null ? Arrays.asList("Input", "Drop a block here")
                : Arrays.asList(stack.getDisplayName(), "Right-click to remove this input");
        } else if (output >= 0 && gradient.output(output) != null) {
            renderToolTip(gradient.output(output), mouseX, mouseY);
        } else if (hotbar >= 0 && hotbar(hotbar) != null) {
            renderToolTip(hotbar(hotbar), mouseX, mouseY);
        }
        if (lines != null) {
            drawHoveringText(lines, mouseX, mouseY, fontRendererObj);
        }
    }

    @Override
    void clickPanel(int x, int y, int button) {
        if (!canOpenGradient()) {
            return;
        }
        patternFocused = false;
        // Resolve alternative tiles against the ranking that was drawn.
        if (held == null && button == 0 && clickEditor(x, y)) {
            return;
        }
        updateGradient();
        int input = slotAt(x, y, INPUT_Y);
        if (input >= 0) {
            ItemStack stack = gradient.input(input);
            if (button == 1 || isShiftKeyDown()) {
                gradient.setInput(input, null, colors);
            } else if (held != null) {
                placeInput(input);
            } else if (stack != null) {
                startHolding(stack, -1, x, y, button == 2);
                if (button == 0) {
                    gradient.setInput(input, null, colors);
                }
            }
            return;
        }
        int output = slotAt(x, y, outputY);
        if (output >= 0) {
            ItemStack stack = gradient.output(output);
            if (button == 1 && held == null && gradient.alternativeCount(output) > 0) {
                editedSlot = output;
            } else if (stack != null && button != 1) {
                startHolding(stack, -1, x, y, button == 0 && isShiftKeyDown());
            }
            return;
        }
        int hotbar = hotbarAt(x, y);
        if (hotbar >= 0 && button == 0) {
            if (creative() && isShiftKeyDown()) {
                putInventory(hotbar, null);
                clearHeld();
            } else if (held != null) {
                placeHeld(hotbar);
            } else if (hotbar(hotbar) != null) {
                startHolding(hotbar(hotbar), inventoryCheats() ? hotbar : -1, x, y, false);
            }
            return;
        }
        if (button != 0) {
            return;
        }
        if (clickBlockFilters(FILTER_TOP, x, y)) {
            if (filtersOpen()) {
                clearHeld();
            }
            return;
        }
        int textureType = textureTypeAt(x, y, TEXTURE_TYPE_Y);
        if (textureType >= 0) {
            patternFocused = true;
            settings.setPatternStep(textureType);
        } else if (inside(x, y, ANCHOR_CLEAR_X, ANCHOR_CLEAR_Y, ANCHOR_CLEAR_W, ANCHOR_CLEAR_H)) {
            for (int i = 0; i < Gradient.SLOTS; i++) {
                if (gradient.input(i) != null) {
                    gradient.setInput(i, null, colors);
                }
            }
        } else if (inside(x, y, APPLY_X, applyY, APPLY_W, APPLY_H)) {
            if (creative() && hasOutput()) {
                for (int i = 0; i < Gradient.SLOTS; i++) {
                    ItemStack result = gradient.output(i);
                    putInventory(i, result == null ? null : result.copy());
                }
                clearHeld();
            }
        } else if (inside(x, y, TRASH_X, hotbarY, SLOT, SLOT)) {
            if (inventoryCheats() && isShiftKeyDown()) {
                for (int i = 0; i < Gradient.SLOTS; i++) {
                    putInventory(i, null);
                }
            }
            discardHeld();
        } else {
            clearHeld();
        }
    }

    private boolean clickEditor(int x, int y) {
        int slot = rowSlotAt(x, y, outputY + SLOT_LABEL_OFFSET, SLOT_LABEL_H);
        if (slot >= 0 && gradient.alternativeCount(slot) > 0) {
            editedSlot = slot;
            return true;
        }
        if (editedSlot < 0) {
            return false;
        }
        if (inside(x, y, PREV_X, navY, NAV_W, NAV_H)) {
            gradient.cycle(editedSlot, -1);
            return true;
        }
        if (inside(x, y, NEXT_X, navY, NAV_W, NAV_H)) {
            gradient.cycle(editedSlot, 1);
            return true;
        }
        int alternative = alternativeAt(x, y);
        return alternative >= 0 && gradient.selectAlternative(editedSlot, alternative);
    }

    @Override
    protected void mouseMovedOrUp(int mouseX, int mouseY, int button) {
        super.mouseMovedOrUp(mouseX, mouseY, button);
        if (button != 0 || !canOpenGradient() || !pickedUpThisClick || held == null) {
            return;
        }
        pickedUpThisClick = false;
        if (trashOutside(mouseX, mouseY)) {
            return;
        }
        int x = localX(mouseX), y = localY(mouseY);
        if (Math.abs(x - startX) < 3 && Math.abs(y - startY) < 3) {
            return;
        }
        int input = slotAt(x, y, INPUT_Y);
        int hotbar = hotbarAt(x, y);
        if (input >= 0) {
            placeInput(input);
        } else if (hotbar >= 0) {
            placeHeld(hotbar);
        } else if (inside(x, y, TRASH_X, hotbarY, SLOT, SLOT)) {
            discardHeld();
        }
    }

    @Override
    protected void keyTyped(char typed, int key) {
        if (handleFilterPopupKey(key)) {
            return;
        }
        if (key == Keyboard.KEY_ESCAPE || key == openKey || key == mc.gameSettings.keyBindInventory.getKeyCode()) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (!canOpenGradient()) {
            return;
        }
        if (key == Keyboard.KEY_TAB) {
            patternFocused = true;
            return;
        }
        if (patternFocused) {
            int step = textureTypeKeyStep(settings.pattern(), key);
            if (step >= 0) {
                settings.setPatternStep(step);
                return;
            }
        }
        if (!patternFocused && editedSlot >= 0
            && held == null
            && (key == Keyboard.KEY_LEFT || key == Keyboard.KEY_RIGHT)) {
            updateGradient();
            if (editedSlot >= 0) {
                gradient.cycle(editedSlot, key == Keyboard.KEY_LEFT ? -1 : 1);
            }
            return;
        }
        if (!inventoryCheats()) {
            super.keyTyped(typed, key);
            return;
        }
        for (int i = 0; i < Gradient.SLOTS; i++) {
            if (key == mc.gameSettings.keyBindsHotbar[i].getKeyCode()) {
                int input = slotAt(pointerX, pointerY, INPUT_Y);
                int output = slotAt(pointerX, pointerY, outputY);
                ItemStack stack = input >= 0 ? gradient.input(input) : output >= 0 ? gradient.output(output) : null;
                if (held != null) {
                    placeHeld(i);
                } else if (stack != null && canPlacePreview(stack)) {
                    ItemStack copy = stack.copy();
                    copy.stackSize = copy.getMaxStackSize();
                    putInventory(i, copy);
                }
                return;
            }
        }
        super.keyTyped(typed, key);
    }

    private void startHolding(ItemStack stack, int from, int x, int y, boolean fullStack) {
        held = stack.copy();
        if (fullStack) {
            held.stackSize = held.getMaxStackSize();
        }
        heldFrom = from;
        startX = x;
        startY = y;
        pickedUpThisClick = true;
    }

    @Override
    boolean dropGhostStack(int x, int y, ItemStack stack) {
        int slot = slotAt(x, y, INPUT_Y);
        if (slot < 0 || !canOpenGradient()) {
            return false;
        }
        if (!gradient.setInput(slot, stack, colors)) {
            noticeTicks = 50;
            return false;
        }
        clearHeld();
        return true;
    }

    private void placeInput(int slot) {
        ItemStack stack = Gradient.same(held, gradient.input(slot)) ? null : held;
        if (gradient.setInput(slot, stack, colors)) {
            clearHeld();
        } else {
            noticeTicks = 50;
        }
    }

    private boolean hasOutput() {
        for (int i = 0; i < Gradient.SLOTS; i++) {
            if (gradient.output(i) != null) {
                return true;
            }
        }
        return false;
    }

    private static int slotAt(int x, int y, int row) {
        return rowSlotAt(x, y, row, SLOT);
    }

    private static int rowSlotAt(int x, int y, int row, int height) {
        return inside(x, y, ROW_X, row, ROW_WIDTH, height) && (x - ROW_X) % SLOT_STEP < SLOT ? (x - ROW_X) / SLOT_STEP
            : -1;
    }
}
