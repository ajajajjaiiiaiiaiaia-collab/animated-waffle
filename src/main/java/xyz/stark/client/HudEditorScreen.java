package xyz.stark.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Three pages: EDIT (drag elements, center button), MENU (cards), SETTINGS (one element).
 * Esc goes back one page, Right Shift saves and closes.
 */
public final class HudEditorScreen extends Screen {
    private enum Page { EDIT, MENU, SETTINGS }

    private static final int GREEN = 0xFF22C55E;
    private static final int GREEN_DIM = 0xFF14532D;
    private static final int BLACK = 0xF20A0C0A;
    private static final int CARD = 0xFF111611;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFF8A948A;
    private static final int RED = 0xFFEF4444;
    private static final int CARD_W = 84;
    private static final int CARD_H = 64;
    private static final int GAP = 6;
    private static final float MIN_SCALE = 0.3f;
    private static final float MAX_SCALE = 3f;

    private Page page = Page.EDIT;
    private HudItem selected;
    private boolean dragging;
    private Row sliding;
    private int scroll;
    private int settingsScroll;
    private KeyMapping capturingKey;

    public HudEditorScreen() {
        super(Component.literal("Stark Client"));
        assignIcons();
    }

    private static void assignIcons() {
        for (HudItem item : HudItems.ALL) {
            item.icon = new ItemStack(switch (item.key) {
                case "zoom" -> Items.SPYGLASS;
                case "coords" -> Items.COMPASS;
                case "sprint" -> Items.LEATHER_BOOTS;
                case "fps" -> Items.CLOCK;
                case "ping" -> Items.REDSTONE;
                case "cps" -> Items.STONE_BUTTON;
                case "hotbar" -> Items.CHEST;
                case "health" -> Items.GOLDEN_APPLE;
                case "armor" -> Items.DIAMOND_CHESTPLATE;
                case "food" -> Items.COOKED_BEEF;
                case "air" -> Items.TURTLE_HELMET;
                case "mount" -> Items.SADDLE;
                case "xpbar" -> Items.EXPERIENCE_BOTTLE;
                case "xplevel" -> Items.EMERALD;
                case "itemname" -> Items.NAME_TAG;
                case "actionbar" -> Items.OAK_SIGN;
                case "scoreboard" -> Items.PAPER;
                case "bossbar" -> Items.DRAGON_HEAD;
                case "effects" -> Items.POTION;
                case "chat" -> Items.WRITABLE_BOOK;
                case "title" -> Items.PAINTING;
                case "crosshair" -> Items.TARGET;
                case "tablist" -> Items.PLAYER_HEAD;
                case "subtitles" -> Items.NOTE_BLOCK;
                default -> Items.ENDER_CHEST;
            });
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** No blur: the game HUD stays visible while editing. */
    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
    }

    // ---- layout ----

    private record Rect(int x, int y, int w, int h) {
        boolean has(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private Rect openButton() {
        return new Rect(width / 2 - 60, height / 2 - 13, 120, 26);
    }

    private Rect panel() {
        int w = Math.min(width - 20, 466);
        int h = Math.min(height - 20, 270);
        return new Rect((width - w) / 2, (height - h) / 2, w, h);
    }

    private Rect closeButton() {
        Rect p = panel();
        return new Rect(p.x + p.w - 22, p.y + 6, 16, 16);
    }

    private Rect cardArea() {
        Rect p = panel();
        return new Rect(p.x + 8, p.y + 34, p.w - 16, p.h - 42);
    }

    private int columns() {
        return Math.max(1, (cardArea().w + GAP) / (CARD_W + GAP));
    }

    private Rect card(int index) {
        Rect a = cardArea();
        int cols = columns();
        int left = a.x + (a.w - (cols * (CARD_W + GAP) - GAP)) / 2;
        return new Rect(left + (index % cols) * (CARD_W + GAP),
                a.y + (index / cols) * (CARD_H + GAP) - scroll, CARD_W, CARD_H);
    }

    private int maxScroll() {
        int rows = (HudItems.ALL.size() + columns() - 1) / columns();
        return Math.max(0, rows * (CARD_H + GAP) - GAP - cardArea().h);
    }

    // ---- settings rows ----

    private static final int[] PALETTE = {
        0xFFFFFF, 0x000000, 0x22C55E, 0x55FFFF, 0x3B82F6, 0xA855F7, 0xEC4899, 0xEF4444, 0xF97316, 0xFACC15
    };

    private enum Kind { TOGGLE, SLIDER, SWATCHES, BUTTON }

    private record Row(Kind kind, String label, int min, int max, int step, String unit,
            IntSupplier get, IntConsumer set) {}

    private static Row toggleRow(String label, BooleanSupplier get, Consumer<Boolean> set) {
        return new Row(Kind.TOGGLE, label, 0, 1, 1, "", () -> get.getAsBoolean() ? 1 : 0, v -> set.accept(v != 0));
    }

    private static Row slider(String label, int min, int max, int step, String unit, IntSupplier get, IntConsumer set) {
        return new Row(Kind.SLIDER, label, min, max, step, unit, get, set);
    }

    private static void colorRows(List<Row> rows, String what, IntSupplier get, IntConsumer set) {
        rows.add(new Row(Kind.SWATCHES, what + " color", 0, 0, 1, "", get, set));
        String[] names = {"red", "green", "blue"};
        for (int i = 0; i < 3; i++) {
            int shift = 16 - i * 8;
            rows.add(slider(what + " " + names[i], 0, 255, 1, "",
                    () -> get.getAsInt() >> shift & 255,
                    v -> set.accept(get.getAsInt() & ~(255 << shift) | v << shift)));
        }
    }

    private Row keyRow(String label, KeyMapping key) {
        String text = capturingKey == key ? "Press a key..."
                : label + ": " + key.getTranslatedKeyMessage().getString() + " (click to change)";
        return new Row(Kind.BUTTON, text, 0, 0, 1, "", () -> 0, v -> capturingKey = key);
    }

    private List<Row> rows() {
        HudItem.State s = selected.state;
        boolean inventory = selected == HudItems.INVENTORY;
        boolean text = selected == HudItems.FPS || selected == HudItems.PING || selected == HudItems.CPS
                || selected == HudItems.ZOOM || selected == HudItems.SPRINT || selected == HudItems.COORDS;
        List<Row> rows = new ArrayList<>();
        rows.add(toggleRow("Enabled", () -> !s.hidden, v -> s.hidden = !v));
        if (selected == HudItems.ZOOM) {
            rows.add(keyRow("Zoom key", Zoom.key));
            rows.add(slider("Zoom level", 15, 200, 5, "x10", () -> s.zoomLevel, v -> s.zoomLevel = v));
            rows.add(toggleRow("Scroll to adjust", () -> !s.zoomNoScroll, v -> s.zoomNoScroll = !v));
            rows.add(toggleRow("Press once (toggle)", () -> s.zoomToggle, v -> s.zoomToggle = v));
            rows.add(toggleRow("Smooth zoom", () -> !s.zoomNoSmooth, v -> s.zoomNoSmooth = !v));
            rows.add(slider("Smooth speed", 1, 10, 1, "", () -> s.zoomSpeed, v -> s.zoomSpeed = v));
            rows.add(toggleRow("Slower mouse", () -> !s.zoomKeepSensitivity, v -> s.zoomKeepSensitivity = !v));
            rows.add(toggleRow("Cinematic camera", () -> s.zoomCinematic, v -> s.zoomCinematic = v));
            rows.add(toggleRow("Show zoom number", () -> !s.noIndicator, v -> s.noIndicator = !v));
        }
        if (selected == HudItems.SPRINT) {
            rows.add(keyRow("Sprint key", Sprint.key));
            rows.add(toggleRow("Sprinting now", () -> s.sprintOn, v -> s.sprintOn = v));
            rows.add(toggleRow("Show on screen", () -> !s.noIndicator, v -> s.noIndicator = !v));
            rows.add(toggleRow("Show when off", () -> s.sprintShowOff, v -> s.sprintShowOff = v));
        }
        if (selected == HudItems.COORDS) {
            rows.add(toggleRow("One line per value", () -> s.coordsLines, v -> s.coordsLines = v));
            rows.add(toggleRow("Decimals", () -> s.coordsDecimals, v -> s.coordsDecimals = v));
            rows.add(toggleRow("Direction", () -> !s.coordsNoDirection, v -> s.coordsNoDirection = !v));
            rows.add(toggleRow("Biome", () -> s.coordsBiome, v -> s.coordsBiome = v));
            rows.add(toggleRow("Nether / Overworld", () -> s.coordsNether, v -> s.coordsNether = v));
        }
        rows.add(slider("Size", 30, 300, 5, "%", () -> Math.round(s.scale * 100), v -> s.scale = v / 100f));
        rows.add(slider("Position X", -width, width, 1, "", () -> Math.round(s.dx), v -> s.dx = v));
        rows.add(slider("Position Y", -height, height, 1, "", () -> Math.round(s.dy), v -> s.dy = v));
        if (text || inventory) {
            if (text) {
                colorRows(rows, "Text", () -> s.textColor, v -> s.textColor = v);
                rows.add(toggleRow("Rainbow", () -> s.rainbow, v -> s.rainbow = v));
                rows.add(toggleRow("Text shadow", () -> !s.noShadow, v -> s.noShadow = !v));
                rows.add(toggleRow("Show label", () -> !s.noLabel, v -> s.noLabel = !v));
            }
            rows.add(toggleRow("Background", () -> !s.noBackground, v -> s.noBackground = !v));
            colorRows(rows, "Background", () -> s.bgColor, v -> s.bgColor = v);
            rows.add(slider("Background opacity", 0, 100, 5, "%", () -> s.bgAlpha, v -> s.bgAlpha = v));
            rows.add(toggleRow("Border", () -> s.border, v -> s.border = v));
        }
        rows.add(new Row(Kind.BUTTON, "Move with mouse", 0, 0, 1, "", () -> 0, v -> page = Page.EDIT));
        rows.add(new Row(Kind.BUTTON, "Reset", 0, 0, 1, "", () -> 0, v -> selected.state = new HudItem.State()));
        return rows;
    }

    private Rect row(int i) {
        Rect a = cardArea();
        return new Rect(a.x + 8, a.y + i * 24 - settingsScroll, a.w - 16, 20);
    }

    private int maxSettingsScroll() {
        return Math.max(0, rows().size() * 24 - 4 - cardArea().h);
    }

    private static Rect sliderBar(Rect r) {
        return new Rect(r.x + 110, r.y + 6, r.w - 156, 8);
    }

    private static Rect swatch(Rect r, int i) {
        return new Rect(r.x + r.w - (PALETTE.length - i) * 18, r.y + 3, 14, 14);
    }

    // ---- drawing ----

    private static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    private void button(GuiGraphics g, Rect r, String text, int textColor, int mx, int my) {
        boolean hover = r.has(mx, my);
        g.fill(r.x, r.y, r.x + r.w, r.y + r.h, hover ? GREEN_DIM : CARD);
        outline(g, r.x, r.y, r.w, r.h, hover ? GREEN : GREEN_DIM);
        g.drawCenteredString(font, text, r.x + r.w / 2, r.y + (r.h - 8) / 2, textColor);
    }

    private void frame(GuiGraphics g, String title, int mx, int my) {
        Rect p = panel();
        g.fill(0, 0, width, height, 0x80000000);
        g.fill(p.x, p.y, p.x + p.w, p.y + p.h, BLACK);
        for (int x = p.x + 20; x < p.x + p.w; x += 20) g.fill(x, p.y, x + 1, p.y + p.h, 0x1422C55E);
        for (int y = p.y + 20; y < p.y + p.h; y += 20) g.fill(p.x, y, p.x + p.w, y + 1, 0x1422C55E);
        outline(g, p.x, p.y, p.w, p.h, GREEN);
        g.fill(p.x + 8, p.y + 27, p.x + p.w - 8, p.y + 28, GREEN);
        g.drawString(font, title, p.x + 10, p.y + 11, GREEN);
        button(g, closeButton(), page == Page.SETTINGS ? "<" : "x", WHITE, mx, my);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        switch (page) {
            case EDIT -> drawEdit(graphics, mouseX, mouseY);
            case MENU -> drawMenu(graphics, mouseX, mouseY);
            case SETTINGS -> drawSettings(graphics, mouseX, mouseY);
        }
    }

    private void drawEdit(GuiGraphics g, int mx, int my) {
        for (HudItem item : HudItems.ALL) {
            HudItem.Box b = item.current(minecraft);
            int color = item == selected ? GREEN : item.state.hidden ? 0x66EF4444 : 0x55FFFFFF;
            outline(g, Math.round(b.x()), Math.round(b.y()), Math.round(b.w()), Math.round(b.h()), color);
        }
        if (selected != null) {
            HudItem.Box b = selected.current(minecraft);
            String label = selected.name + "  " + Math.round(selected.state.scale * 100) + "%"
                    + (selected.state.hidden ? "  (OFF)" : "");
            int x = Math.max(2, Math.min(width - font.width(label) - 2, (int) b.x()));
            int y = b.y() > 12 ? (int) b.y() - 11 : (int) (b.y() + b.h()) + 2;
            g.fill(x - 2, y - 1, x + font.width(label) + 2, y + 9, 0xCC000000);
            g.drawString(font, label, x, y, GREEN);
        }
        button(g, openButton(), "STARK MODS", GREEN, mx, my);
    }

    private void drawMenu(GuiGraphics g, int mx, int my) {
        frame(g, "STARK CLIENT", mx, my);
        scroll = Math.min(scroll, maxScroll());
        Rect a = cardArea();
        g.enableScissor(a.x, a.y, a.x + a.w, a.y + a.h);
        for (int i = 0; i < HudItems.ALL.size(); i++) {
            HudItem item = HudItems.ALL.get(i);
            Rect c = card(i);
            boolean on = !item.state.hidden;
            boolean hover = a.has(mx, my) && c.has(mx, my);
            g.fill(c.x, c.y, c.x + c.w, c.y + c.h, hover ? 0xFF1A241A : CARD);
            outline(g, c.x, c.y, c.w, c.h, on ? GREEN : GREEN_DIM);

            g.pose().pushMatrix();
            g.pose().translate(c.x + c.w / 2f - 12, c.y + 5);
            g.pose().scale(1.5f, 1.5f);
            g.renderItem(item.icon, 0, 0);
            g.pose().popMatrix();

            String name = font.plainSubstrByWidth(item.name, c.w - 4);
            g.drawCenteredString(font, name, c.x + c.w / 2, c.y + 33, on ? WHITE : GRAY);
            g.fill(c.x + 4, c.y + c.h - 17, c.x + c.w - 4, c.y + c.h - 4, on ? GREEN : 0xFF2A2F2A);
            g.drawCenteredString(font, on ? "ON" : "OFF", c.x + c.w / 2, c.y + c.h - 14, on ? 0xFF000000 : RED);
        }
        g.disableScissor();
    }


    private void drawSettings(GuiGraphics g, int mx, int my) {
        frame(g, "", mx, my);
        Rect p = panel();
        g.renderItem(selected.icon, p.x + 9, p.y + 6);
        g.drawString(font, selected.name, p.x + 30, p.y + 11, GREEN);

        settingsScroll = Math.min(settingsScroll, maxSettingsScroll());
        Rect a = cardArea();
        g.enableScissor(a.x, a.y, a.x + a.w, a.y + a.h);
        List<Row> rows = rows();
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            Rect r = row(i);
            if (row.kind() == Kind.BUTTON) {
                button(g, r, row.label(), row.label().equals("Reset") ? RED : GREEN, mx, my);
                continue;
            }
            g.fill(r.x, r.y, r.x + r.w, r.y + r.h, CARD);
            g.fill(r.x, r.y, r.x + 2, r.y + r.h, GREEN);
            g.drawString(font, row.label(), r.x + 8, r.y + 6, WHITE);
            int value = row.get().getAsInt();
            switch (row.kind()) {
                case TOGGLE -> drawSwitch(g, new Rect(r.x + r.w - 50, r.y + 2, 44, 16), value != 0);
                case SWATCHES -> {
                    for (int c = 0; c < PALETTE.length; c++) {
                        Rect sw = swatch(r, c);
                        g.fill(sw.x, sw.y, sw.x + sw.w, sw.y + sw.h, 0xFF000000 | PALETTE[c]);
                        outline(g, sw.x, sw.y, sw.w, sw.h, value == PALETTE[c] ? GREEN : 0xFF555555);
                    }
                }
                default -> {
                    Rect bar = sliderBar(r);
                    float t = Math.max(0, Math.min(1, (value - row.min()) / (float) (row.max() - row.min())));
                    int knob = bar.x + Math.round(t * bar.w);
                    g.fill(bar.x, bar.y + 2, bar.x + bar.w, bar.y + 6, 0xFF2A2F2A);
                    g.fill(bar.x, bar.y + 2, knob, bar.y + 6, GREEN);
                    g.fill(knob - 2, bar.y - 1, knob + 3, bar.y + 9, WHITE);
                    String shown = row.unit().equals("x10") ? value / 10f + "x" : value + row.unit();
                    g.drawString(font, shown, bar.x + bar.w + 8, r.y + 6, GREEN);
                }
            }
        }
        g.disableScissor();
    }

    private void drawSwitch(GuiGraphics g, Rect r, boolean on) {
        g.fill(r.x, r.y, r.x + r.w, r.y + r.h, on ? GREEN : 0xFF2A2F2A);
        g.drawCenteredString(font, on ? "ON" : "OFF", r.x + r.w / 2, r.y + 4, on ? 0xFF000000 : RED);
    }

    // ---- input ----

    private void slide(double mx) {
        int index = 0;
        List<Row> rows = rows();
        while (index < rows.size() && !rows.get(index).label().equals(sliding.label())) index++;
        if (index == rows.size()) return;
        Row row = rows.get(index);
        Rect bar = sliderBar(row(index));
        double t = Math.max(0, Math.min(1, (mx - bar.x) / bar.w));
        int value = row.min() + (int) Math.round(t * (row.max() - row.min()) / row.step()) * row.step();
        row.set().accept(value);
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
        int mouse = event.button();
        if (page == Page.EDIT) {
            if (openButton().has(mx, my)) {
                page = Page.MENU;
                return true;
            }
            selected = itemAt(mx, my);
            if (selected != null) {
                if (mouse == 1) {
                    settingsScroll = 0;
                    page = Page.SETTINGS;
                }
                else if (mouse == 0) dragging = true;
            }
            return true;
        }
        if (closeButton().has(mx, my)) {
            back();
            return true;
        }
        if (page == Page.MENU) {
            if (!cardArea().has(mx, my)) return true;
            for (int i = 0; i < HudItems.ALL.size(); i++) {
                Rect c = card(i);
                if (!c.has(mx, my)) continue;
                HudItem item = HudItems.ALL.get(i);
                // Bottom strip toggles, the rest of the card opens its settings.
                if (my >= c.y + c.h - 17) {
                    item.state.hidden = !item.state.hidden;
                } else {
                    selected = item;
                    settingsScroll = 0;
                    page = Page.SETTINGS;
                }
                break;
            }
            return true;
        }
        if (!cardArea().has(mx, my)) return true;
        List<Row> rows = rows();
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            Rect r = row(i);
            if (!r.has(mx, my)) continue;
            switch (row.kind()) {
                case TOGGLE -> row.set().accept(row.get().getAsInt() == 0 ? 1 : 0);
                case BUTTON -> row.set().accept(0);
                case SWATCHES -> {
                    for (int c = 0; c < PALETTE.length; c++) {
                        if (swatch(r, c).has(mx, my)) row.set().accept(PALETTE[c]);
                    }
                }
                case SLIDER -> {
                    Rect bar = sliderBar(r);
                    if (mx >= bar.x - 4 && mx <= bar.x + bar.w + 4) {
                        sliding = row;
                        slide(mx);
                    }
                }
            }
            break;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (sliding != null && page == Page.SETTINGS) {
            slide(event.x());
            return true;
        }
        if (!dragging || page != Page.EDIT || selected == null) return false;
        selected.state.dx += (float) dragX;
        selected.state.dy += (float) dragY;
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = false;
        sliding = null;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (page == Page.MENU) {
            scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) (scrollY * 24)));
            return true;
        }
        if (page == Page.SETTINGS) {
            settingsScroll = Math.max(0, Math.min(maxSettingsScroll(), settingsScroll - (int) (scrollY * 24)));
            return true;
        }
        if (page == Page.EDIT) {
            HudItem target = itemAt(mouseX, mouseY);
            if (target == null) target = selected;
            if (target == null) return false;
            selected = target;
        }
        float next = selected.state.scale + (float) Math.signum(scrollY) * 0.05f;
        selected.state.scale = Math.round(Math.max(MIN_SCALE, Math.min(MAX_SCALE, next)) * 100) / 100f;
        return true;
    }

    private void back() {
        capturingKey = null;
        dragging = false;
        sliding = null;
        if (page == Page.SETTINGS) page = Page.MENU;
        else if (page == Page.MENU) page = Page.EDIT;
        else onClose();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (capturingKey != null) {
            // Esc cancels; Right Shift stays reserved for this menu.
            if (key != 256 && !StarkClient.editorKey.matches(event)) {
                capturingKey.setKey(InputConstants.getKey(event));
                KeyMapping.resetMapping();
                minecraft.options.save();
            }
            capturingKey = null;
            return true;
        }
        if (StarkClient.editorKey.matches(event)) {
            onClose();
            return true;
        }
        if (key == 256) { // Esc
            back();
            return true;
        }
        if (page == Page.EDIT && selected != null) {
            if (key == 261 || key == 259) { // Delete / Backspace
                selected.state.hidden = !selected.state.hidden;
                return true;
            }
            if (key == 82) { // R
                selected.state = new HudItem.State();
                return true;
            }
            if (key >= 262 && key <= 265) { // arrows
                if (key == 262) selected.state.dx += 1;
                if (key == 263) selected.state.dx -= 1;
                if (key == 264) selected.state.dy += 1;
                if (key == 265) selected.state.dy -= 1;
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
