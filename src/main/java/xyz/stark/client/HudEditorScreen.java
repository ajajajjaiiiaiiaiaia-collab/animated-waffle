package xyz.stark.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Left drag: move. Wheel: resize. Right click / Delete: hide or show.
 * R: reset selected. Tab: hide the list. Right Shift / Esc: save and close.
 */
public final class HudEditorScreen extends Screen {
    private static final int PANEL_W = 130;
    private static final int ROW = 11;
    private static final float MIN_SCALE = 0.3f;
    private static final float MAX_SCALE = 3f;

    private HudItem selected;
    private boolean dragging;
    private boolean panel = true;
    private int scroll;

    public HudEditorScreen() {
        super(Component.literal("Stark HUD Editor"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** No blur: the game HUD stays visible while editing. */
    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
    }

    private int panelX() {
        return (width - PANEL_W) / 2;
    }

    private int panelY() {
        return 6;
    }

    private int rows() {
        return Math.max(3, Math.min(HudItems.ALL.size(), (height - 90) / ROW));
    }

    private int panelH() {
        return 14 + rows() * ROW + 14;
    }

    private boolean overPanel(double mx, double my) {
        return panel && mx >= panelX() && mx <= panelX() + PANEL_W && my >= panelY() && my <= panelY() + panelH();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        for (HudItem item : HudItems.ALL) {
            HudItem.Box b = item.current(minecraft);
            int color = item == selected ? 0xFF55FF55 : item.state.hidden ? 0x66FF5555 : 0x66FFFFFF;
            outline(graphics, b, color);
        }
        if (selected != null) {
            HudItem.Box b = selected.current(minecraft);
            String label = selected.name + "  " + Math.round(selected.state.scale * 100) + "%"
                    + (selected.state.hidden ? "  (hidden)" : "");
            int x = Math.max(2, Math.min(width - font.width(label) - 2, (int) b.x()));
            int y = b.y() > 12 ? (int) b.y() - 11 : (int) (b.y() + b.h()) + 2;
            graphics.fill(x - 2, y - 1, x + font.width(label) + 2, y + 9, 0xCC000000);
            graphics.drawString(font, label, x, y, 0xFF55FF55);
        }
        if (panel) drawPanel(graphics, mouseX, mouseY);
    }

    private void drawPanel(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = panelX();
        int y = panelY();
        graphics.fill(x, y, x + PANEL_W, y + panelH(), 0xDD101018);
        graphics.drawCenteredString(font, "STARK HUD", x + PANEL_W / 2, y + 3, 0xFF55FFFF);
        for (int i = 0; i < rows(); i++) {
            HudItem item = HudItems.ALL.get(i + scroll);
            int ry = y + 14 + i * ROW;
            if (item == selected) graphics.fill(x + 2, ry - 1, x + PANEL_W - 2, ry + ROW - 1, 0x6655FF55);
            graphics.drawString(font, item.name, x + 5, ry, item.state.hidden ? 0xFF888888 : 0xFFFFFFFF);
            graphics.drawString(font, item.state.hidden ? "OFF" : "ON", x + PANEL_W - 22, ry,
                    item.state.hidden ? 0xFFFF5555 : 0xFF55FF55);
        }
        int by = y + panelH() - 11;
        graphics.drawCenteredString(font, "[ Reset all ]", x + PANEL_W / 2, by, 0xFFFFAA00);
        graphics.drawCenteredString(font, "Drag: move | Wheel: size | Right click: hide", width / 2, y + panelH() + 4, 0xFFFFFFFF);
        graphics.drawCenteredString(font, "R: reset | Tab: hide list | Esc: save", width / 2, y + panelH() + 15, 0xFFAAAAAA);
    }

    private static void outline(GuiGraphics graphics, HudItem.Box b, int color) {
        int x1 = Math.round(b.x());
        int y1 = Math.round(b.y());
        int x2 = Math.round(b.x() + b.w());
        int y2 = Math.round(b.y() + b.h());
        graphics.fill(x1, y1, x2, y1 + 1, color);
        graphics.fill(x1, y2 - 1, x2, y2, color);
        graphics.fill(x1, y1, x1 + 1, y2, color);
        graphics.fill(x2 - 1, y1, x2, y2, color);
    }

    /** Smallest box under the mouse wins, so tiny elements stay clickable. */
    private HudItem itemAt(double mx, double my) {
        if (selected != null && selected.current(minecraft).contains(mx, my)) return selected;
        HudItem best = null;
        float bestArea = Float.MAX_VALUE;
        for (HudItem item : HudItems.ALL) {
            HudItem.Box b = item.current(minecraft);
            if (b.contains(mx, my) && b.w() * b.h() < bestArea) {
                best = item;
                bestArea = b.w() * b.h();
            }
        }
        return best;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x();
        double my = event.y();
        if (overPanel(mx, my)) {
            if (my >= panelY() + panelH() - 13) {
                for (HudItem item : HudItems.ALL) item.state = new HudItem.State();
                return true;
            }
            int row = (int) Math.floor((my - panelY() - 13) / ROW);
            if (row >= 0 && row < rows()) {
                selected = HudItems.ALL.get(row + scroll);
                // The ON/OFF column (or a right click) toggles visibility.
                if (event.button() == 1 || mx >= panelX() + PANEL_W - 28) {
                    selected.state.hidden = !selected.state.hidden;
                }
            }
            return true;
        }
        // Keep the current selection if it is under the mouse, otherwise pick a new one.
        selected = itemAt(mx, my);
        if (selected != null) {
            if (event.button() == 1) selected.state.hidden = !selected.state.hidden;
            else if (event.button() == 0) dragging = true;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (!dragging || selected == null) return false;
        selected.state.dx += (float) dragX;
        selected.state.dy += (float) dragY;
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = false;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (overPanel(mouseX, mouseY)) {
            int max = HudItems.ALL.size() - rows();
            scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(scrollY)));
            return true;
        }
        HudItem target = itemAt(mouseX, mouseY);
        if (target == null) target = selected;
        if (target == null) return false;
        selected = target;
        float next = target.state.scale + (float) Math.signum(scrollY) * 0.05f;
        target.state.scale = Math.round(Math.max(MIN_SCALE, Math.min(MAX_SCALE, next)) * 100) / 100f;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (StarkClient.editorKey.matches(event)) {
            onClose();
            return true;
        }
        if (key == 258) { // Tab
            panel = !panel;
            return true;
        }
        if (selected != null) {
            if (key == 261 || key == 259) { // Delete / Backspace
                selected.state.hidden = !selected.state.hidden;
                return true;
            }
            if (key == 82) { // R
                selected.state = new HudItem.State();
                return true;
            }
            float step = 1f;
            if (key >= 262 && key <= 265) { // arrows
                if (key == 262) selected.state.dx += step;
                if (key == 263) selected.state.dx -= step;
                if (key == 264) selected.state.dy += step;
                if (key == 265) selected.state.dy -= step;
                return true;
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public void removed() {
        HudItems.save();
    }
}
