package xyz.stark.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.level.Level;
import org.lwjgl.glfw.GLFW;

/** FPS, ping and CPS boxes, plus the shared color helpers. */
public final class TextHud {
    private static final ArrayDeque<Long> LEFT = new ArrayDeque<>();
    private static final ArrayDeque<Long> RIGHT = new ArrayDeque<>();
    private static boolean leftDown;
    private static boolean rightDown;

    /** Runs every frame: a press is counted when a button goes from up to down. */
    public static void pollClicks() {
        Minecraft mc = Minecraft.getInstance();
        long window = mc.getWindow().handle();
        boolean left = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        boolean right = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        long now = System.currentTimeMillis();
        if (mc.screen == null) {
            if (left && !leftDown) LEFT.add(now);
            if (right && !rightDown) RIGHT.add(now);
        }
        leftDown = left;
        rightDown = right;
        expire(LEFT, now);
        expire(RIGHT, now);
    }

    private static void expire(ArrayDeque<Long> clicks, long now) {
        while (!clicks.isEmpty() && now - clicks.peekFirst() > 1000) clicks.pollFirst();
    }

    public static String text(HudItem item, Minecraft mc) {
        boolean label = !item.state.noLabel;
        switch (item.key) {
            case "zoom":
                return (label ? "Zoom: " : "") + String.format(java.util.Locale.ROOT, "%.1fx", Zoom.level());
            case "sprint":
                return (label ? "Sprint: " : "") + (item.state.sprintOn ? "ON" : "OFF");
            case "coords":
                return coordinates(item.state, mc);
            case "fps":
                return (label ? "FPS: " : "") + mc.getFps();
            case "ping": {
                int ping = 0;
                if (mc.getConnection() != null && mc.player != null) {
                    PlayerInfo info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
                    if (info != null) ping = info.getLatency();
                }
                return (label ? "Ping: " : "") + ping + "ms";
            }
            default:
                return (label ? "CPS: " : "") + LEFT.size() + " | " + RIGHT.size();
        }
    }

    private static String coordinates(HudItem.State s, Minecraft mc) {
        if (mc.player == null || mc.level == null) return "XYZ";
        boolean label = !s.noLabel;
        double x = mc.player.getX();
        double y = mc.player.getY();
        double z = mc.player.getZ();
        List<String> parts = new ArrayList<>();
        if (s.coordsLines) {
            parts.add((label ? "X: " : "") + number(s, x));
            parts.add((label ? "Y: " : "") + number(s, y));
            parts.add((label ? "Z: " : "") + number(s, z));
        } else {
            parts.add((label ? "XYZ: " : "") + number(s, x) + " " + number(s, y) + " " + number(s, z));
        }
        if (!s.coordsNoDirection) {
            String direction = switch (mc.player.getDirection()) {
                case NORTH -> "North (-Z)";
                case SOUTH -> "South (+Z)";
                case WEST -> "West (-X)";
                default -> "East (+X)";
            };
            parts.add((label ? "Facing: " : "") + direction);
        }
        if (s.coordsBiome) {
            String biome = mc.level.getBiome(mc.player.blockPosition()).unwrapKey()
                    .map(key -> key.identifier().getPath().replace('_', ' ')).orElse("?");
            parts.add((label ? "Biome: " : "") + biome);
        }
        if (s.coordsNether) {
            // One block in the Nether is eight in the Overworld.
            if (mc.level.dimension() == Level.NETHER) {
                parts.add("Overworld: " + number(s, x * 8) + " " + number(s, z * 8));
            } else if (mc.level.dimension() == Level.OVERWORLD) {
                parts.add("Nether: " + number(s, x / 8) + " " + number(s, z / 8));
            }
        }
        return String.join("\n", parts);
    }

    private static String number(HudItem.State s, double value) {
        return s.coordsDecimals ? String.format(Locale.ROOT, "%.1f", value) : Integer.toString((int) Math.floor(value));
    }

    public static int textColor(HudItem.State s) {
        if (s.rainbow) {
            float hue = (System.currentTimeMillis() % 4000) / 4000f;
            return 0xFF000000 | java.awt.Color.HSBtoRGB(hue, 0.8f, 1f);
        }
        return 0xFF000000 | s.textColor;
    }

    /** Background and optional border, shared by the text boxes and the inventory HUD. */
    public static void box(GuiGraphics g, HudItem.State s, int x, int y, int w, int h) {
        if (!s.noBackground) g.fill(x, y, x + w, y + h, (s.bgAlpha * 255 / 100) << 24 | s.bgColor);
        if (s.border) {
            int c = textColor(s);
            g.fill(x, y, x + w, y + 1, c);
            g.fill(x, y + h - 1, x + w, y + h, c);
            g.fill(x, y, x + 1, y + h, c);
            g.fill(x + w - 1, y, x + w, y + h, c);
        }
    }

    public static void draw(GuiGraphics g, HudItem item) {
        Minecraft mc = Minecraft.getInstance();
        HudItem.Box b = item.base(mc);
        int x = (int) b.x();
        int y = (int) b.y();
        box(g, item.state, x, y, (int) b.w(), (int) b.h());
        String[] lines = text(item, mc).split("\n");
        for (int i = 0; i < lines.length; i++) {
            g.drawString(mc.font, lines[i], x + 4, y + 3 + i * 10, textColor(item.state), !item.state.noShadow);
        }
    }

    private TextHud() {}
}
