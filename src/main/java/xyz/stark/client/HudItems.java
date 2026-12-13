package xyz.stark.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.Scoreboard;

public final class HudItems {
    public static final List<HudItem> ALL = new ArrayList<>();
    public static final HudItem INVENTORY;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final HudItem ZOOM;
    public static final HudItem SPRINT;
    public static final HudItem COORDS;
    public static final HudItem FPS;
    public static final HudItem PING;
    public static final HudItem CPS;

    static {
        ZOOM = textItem("zoom", "Zoom", 112);
        SPRINT = textItem("sprint", "Toggle Sprint", 128);
        COORDS = textItem("coords", "Coordinates", 144);
        FPS = textItem("fps", "FPS", 64);
        PING = textItem("ping", "Ping", 80);
        CPS = textItem("cps", "CPS", 96);
        add("hotbar", "Hotbar", VanillaHudElements.HOTBAR, (w, h) -> box(w / 2 - 91, h - 22, 182, 22));
        add("health", "Health", VanillaHudElements.HEALTH_BAR, (w, h) -> box(w / 2 - 91, h - 39, 81, 9));
        add("armor", "Armor", VanillaHudElements.ARMOR_BAR, (w, h) -> box(w / 2 - 91, h - 49, 81, 9));
        add("food", "Food", VanillaHudElements.FOOD_BAR, (w, h) -> box(w / 2 + 10, h - 39, 81, 9));
        add("air", "Air bubbles", VanillaHudElements.AIR_BAR, (w, h) -> box(w / 2 + 10, h - 49, 81, 9));
        add("mount", "Mount health", VanillaHudElements.MOUNT_HEALTH, (w, h) -> box(w / 2 + 10, h - 39, 81, 9));
        add("xpbar", "XP / jump bar", VanillaHudElements.INFO_BAR, (w, h) -> box(w / 2 - 91, h - 29, 182, 5));
        add("xplevel", "XP level", VanillaHudElements.EXPERIENCE_LEVEL, (w, h) -> box(w / 2 - 10, h - 36, 20, 8));
        add("itemname", "Held item name", VanillaHudElements.HELD_ITEM_TOOLTIP, (w, h) -> box(w / 2 - 60, h - 61, 120, 11));
        add("actionbar", "Action bar", VanillaHudElements.OVERLAY_MESSAGE, (w, h) -> box(w / 2 - 90, h - 74, 180, 12));
        ALL.add(new HudItem("scoreboard", "Scoreboard", VanillaHudElements.SCOREBOARD, HudItems::scoreboardBox));
        add("bossbar", "Boss bar", VanillaHudElements.BOSS_BAR, (w, h) -> box(w / 2 - 91, 2, 182, 16));
        add("effects", "Potion effects", VanillaHudElements.STATUS_EFFECTS, (w, h) -> box(w - 101, 1, 100, 52));
        add("chat", "Chat", VanillaHudElements.CHAT, (w, h) -> box(0, h - 130, 330, 90));
        add("title", "Title / subtitle", VanillaHudElements.TITLE_AND_SUBTITLE, (w, h) -> box(w / 2 - 80, h / 2 - 45, 160, 60));
        add("crosshair", "Crosshair", VanillaHudElements.CROSSHAIR, (w, h) -> box(w / 2 - 8, h / 2 - 8, 16, 16));
        add("tablist", "Player list (Tab)", VanillaHudElements.PLAYER_LIST, (w, h) -> box(w / 2 - 100, 10, 200, 80));
        add("subtitles", "Sound subtitles", VanillaHudElements.SUBTITLES, (w, h) -> box(w - 122, h - 95, 120, 55));
        // Our own element: the 27 inventory slots shown on screen.
        INVENTORY = new HudItem("inventory", "Inventory HUD", null,
                mc -> box(4, 4, 9 * 18 + 2, 3 * 18 + 2));
        ALL.add(INVENTORY);
    }

    private static HudItem textItem(String key, String name, int y) {
        HudItem item = new HudItem(key, name, null, null) {
            @Override
            public Box base(Minecraft mc) {
                String[] lines = TextHud.text(this, mc).split("\n");
                int widest = 0;
                for (String line : lines) widest = Math.max(widest, mc.font.width(line));
                return new Box(4, y, widest + 8, lines.length * 10 + 3);
            }
        };
        ALL.add(item);
        return item;
    }

    private interface ScreenBox {
        HudItem.Box at(int width, int height);
    }

    private static HudItem.Box box(int x, int y, int w, int h) {
        return new HudItem.Box(x, y, w, h);
    }

    private static void add(String key, String name, Identifier id, ScreenBox box) {
        Function<Minecraft, HudItem.Box> f =
                mc -> box.at(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        ALL.add(new HudItem(key, name, id, f));
    }

    /** Follows the real sidebar size so the outline matches what is drawn. */
    private static HudItem.Box scoreboardBox(Minecraft mc) {
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        int lines = 5;
        int width = 80;
        if (mc.level != null) {
            Scoreboard board = mc.level.getScoreboard();
            Objective objective = board.getDisplayObjective(DisplaySlot.SIDEBAR);
            if (objective != null) {
                lines = 0;
                width = mc.font.width(objective.getDisplayName());
                for (PlayerScoreEntry entry : board.listPlayerScores(objective)) {
                    if (entry.isHidden() || lines >= 15) continue;
                    lines++;
                    width = Math.max(width, mc.font.width(entry.ownerName()) + 20);
                }
            }
        }
        int bottom = h / 2 + lines * 9 / 3;
        int top = bottom - lines * 9 - 10;
        return box(w - width - 5, top, width + 4, bottom - top);
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("starkclient-hud.json");
    }

    public static void load() {
        INVENTORY.state.hidden = false;
        if (!Files.exists(file())) return;
        try {
            Map<String, HudItem.State> saved = GSON.fromJson(Files.readString(file()),
                    new TypeToken<Map<String, HudItem.State>>() {}.getType());
            if (saved == null) return;
            for (HudItem item : ALL) {
                HudItem.State s = saved.get(item.key);
                if (s == null) continue;
                if (s.scale <= 0) s.scale = 1f;
                item.state = s;
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[StarkClient] Could not read HUD config: " + e);
        }
    }

    public static void save() {
        Map<String, HudItem.State> out = new HashMap<>();
        for (HudItem item : ALL) out.put(item.key, item.state);
        try {
            Files.writeString(file(), GSON.toJson(out));
        } catch (IOException e) {
            System.err.println("[StarkClient] Could not save HUD config: " + e);
        }
    }

    private HudItems() {}
}
