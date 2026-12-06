package com.duel.stats;

import com.duel.DuelPlugin;
import com.duel.managers.SettingsManager;
import com.duel.managers.StatsManager;
import com.duel.models.Arena;
import com.duel.tier.TierManager;
import com.duel.tier.TierProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * لوحة /stats ثلاثية الأبعاد (بدون ريسورس باك).
 *
 * اللاعب يركب كيان وهمي (ArmorStand شفاف) عشان تثبت الكاميرا، واللوحة كلها Display entities
 * يشوفها هو بس. الكرسر الأخضر = نقطة تقاطع نظره مع اللوحة.
 *
 * التبويبات:  STATS (إحصائياتك + الأرينات)  |  TOP → PICK (اختيار قسم) → TOP (ترتيب القسم)  |  SETTINGS (إعداداتك).
 *
 * مقاييس اللوحة بالبلوك. المحاور المحلية: x يمين، y فوق، z باتجاه اللاعب.
 */
public final class StatsPanel {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('§').hexColors().useUnusualXRepeatedCharacterHexFormat().build();

    // ───────── التخطيط ─────────
    private static final double W = 5.2, H = 3.2;
    /** كرت الأرينا = مستطيل صغير (صف)، وكروت RANDOM / QUEUE اللي جنب تبقى كبيرة (SIDE_H). */
    private static final double CARD_W = 1.6, CARD_H = 0.42;
    private static final double SIDE_H = 1.1;
    private static final double[] COL_X = {-0.05, 1.65};
    private static final double[] ROW_Y = {0.55, -0.65};
    private static final double[] LIST_Y = {0.89, 0.43, -0.03, -0.49, -0.95};
    private static final double ROW_W = 1.6, ROW_H = 0.42;
    private static final double PROFILE_X = -1.7, PROFILE_Y = -0.05, PROFILE_W = 1.5, PROFILE_H = 2.3;
    private static final double NAV_Y = -1.42, NAV_PREV_X = 0.0, NAV_NEXT_X = 1.6, NAV_MID_X = 0.8;
    private static final double CURSOR_Z = 0.5;
    private static final int PER_PAGE = 10;   // 2 أعمدة × 5 صفوف
    private static final int ROWS_PER_PAGE = 10;
    private static final Material GREEN = Material.LIME_CONCRETE;
    private static final Material GOLD = Material.GOLD_BLOCK;
    /** أحجام الأيقونات (مناسبة لحجم الكروت): أيقونة القسم، وأيقونة البروفايل. */
    private static final float ICON = 0.42f, ICON_HOVER = 0.5f, ICON_BIG = 0.62f;
    /** أيقونة الأرينا داخل الصف الصغير. */
    private static final float ROW_ICON = 0.3f, ROW_ICON_HOVER = 0.36f;

    private final DuelPlugin plugin;
    private final Player player;           // اللي يشوف اللوحة
    private final OfflinePlayer target;    // صاحب الإحصائيات (ممكن يكون نفس اللاعب)
    private final UUID targetId;
    private final String targetName;
    private final boolean self;
    private final Location origin;
    private final World world;

    // كيانات ثابتة (خلفية/هيدر/تنقل/كرسر) وكيانات الواجهة الحالية (تتبدل مع كل تبويب)
    private final List<Entity> entities = new ArrayList<>();
    private final List<Entity> viewEntities = new ArrayList<>();
    private final List<Region> regions = new ArrayList<>();
    private final List<Region> viewRegions = new ArrayList<>();
    private final List<Display> appearDisplays = new ArrayList<>();
    private final List<Transformation> appearTargets = new ArrayList<>();
    private final List<Arena> arenas = new ArrayList<>();
    private Card[] cards = new Card[PER_PAGE];
    private Region[] cardRegions = new Region[PER_PAGE];

    private enum View { PLAY, STATS, PICK, TOP, SETTINGS }
    private View view = View.STATS;
    private Arena topArena;          // null = التوب العام
    private boolean inView;

    private ArmorStand stand;
    private double lift;            // ارتفاع الكرسي الفعلي فوق الأرض
    private boolean seatFixed;      // صححنا ارتفاع الجلوس مرة وحدة
    private Vector center, right, normal;
    private float entYaw;
    private boolean ready, closed;
    private int page, topPage, ticks, lastClick = -100, lastScroll = -100;
    private Region hovered;
    private boolean cursorBig;
    private Vector lastCursor;

    private BlockDisplay curH, curV;
    private TextDisplay pageText, prevText, nextText;
    private BlockDisplay prevBtn, nextBtn;
    private final BlockDisplay[] tabBtn = new BlockDisplay[4];
    private final TextDisplay[] tabTxt = new TextDisplay[4];
    private Region prevRegion, nextRegion;

    private record Row(String name, UUID uuid, String sub) { }

    // ───────── أنواع مساعدة ─────────

    private static final class Region {
        final double cx, cy, w, h;
        boolean enabled = true;
        Consumer<Boolean> hover = b -> { };
        Runnable click = () -> { };

        Region(double cx, double cy, double w, double h) {
            this.cx = cx; this.cy = cy; this.w = w; this.h = h;
        }

        boolean contains(double x, double y) {
            return enabled && Math.abs(x - cx) <= w / 2 && Math.abs(y - cy) <= h / 2;
        }
    }

    private static final class Card {
        double cx, cy;
        BlockDisplay border, bg;
        ItemDisplay icon;
        TextDisplay name, tier, rating, wl;
        Arena arena;
        TierProfile profile;
        boolean queued;
    }

    // ═════════════════════════════════════════════
    //  البداية والنهاية
    // ═════════════════════════════════════════════

    public StatsPanel(DuelPlugin plugin, Player player, OfflinePlayer target) {
        this.plugin = plugin;
        this.player = player;
        this.target = target;
        this.targetId = target.getUniqueId();
        this.self = targetId.equals(player.getUniqueId());
        this.targetName = target.getName() != null ? target.getName() : player.getName();
        this.view = self ? View.PLAY : View.STATS;
        this.origin = player.getLocation().clone();
        this.world = origin.getWorld();
    }

    public Player getPlayer() { return player; }
    public boolean isClosed() { return closed; }

    /** يركّب اللاعب على الكيان الوهمي ويبني اللوحة بعد كم tick. */
    public boolean start() {
        try {
            lift = seatLift();
            Location seat = origin.clone().add(0, lift, 0);
            stand = world.spawn(seat, ArmorStand.class, s -> {
                s.setVisible(false);
                s.setGravity(false);
                s.setMarker(true);
                s.setSmall(true);
                s.setInvulnerable(true);
                s.setSilent(true);
                s.setPersistent(false);
                s.setBasePlate(false);
            });
        } catch (Throwable t) {
            plugin.getLogger().warning("[StatsPanel] failed to spawn seat: " + t.getMessage());
            return false;
        }
        entities.add(stand);
        if (!stand.addPassenger(player)) {
            close(false);
            return false;
        }
        Bukkit.getScheduler().runTaskLater(plugin, this::build, 3L);
        return true;
    }

    public void close(boolean teleportBack) {
        if (closed) return;
        closed = true;
        boolean wasReady = ready;
        removeAll(viewEntities);
        removeAll(entities);
        if (teleportBack && player.isOnline()
                && player.getWorld().equals(origin.getWorld())
                && player.getLocation().distanceSquared(origin.clone().add(0, lift, 0)) < 16.0) {
            Location back = origin.clone();
            Location now = player.getLocation();
            back.setYaw(now.getYaw());
            back.setPitch(now.getPitch());
            player.teleport(back);
            if (wasReady) play(Sound.BLOCK_BEACON_DEACTIVATE, 0.5f, 1.7f);
        }
    }

    private static void removeAll(List<Entity> list) {
        for (Entity e : list) {
            try { if (e.isValid()) e.remove(); } catch (Throwable ignored) { }
        }
        list.clear();
    }

    // ═════════════════════════════════════════════
    //  بناء اللوحة
    // ═════════════════════════════════════════════

    /** ارتفاع الكرسي عن الأرض (بلوك واحد افتراضياً)، ينقص تلقائياً لو فيه سقف فوق اللاعب. */
    private double seatLift() {
        double lift = Math.max(0.0, plugin.getConfig().getDouble("stats-panel.seat-height", 1.0));
        if (lift <= 0) return 0;
        try {
            Location head = origin.clone().add(0, 1.8, 0);
            RayTraceResult r = world.rayTraceBlocks(head, new Vector(0, 1, 0), lift + 0.2,
                    FluidCollisionMode.NEVER, true);
            if (r != null) {
                double allowed = r.getHitPosition().getY() - head.getY() - 0.1;
                lift = clamp(allowed, 0.0, lift);
            }
        } catch (Throwable ignored) { }
        return lift;
    }

    /**
     * أعلى سطح أرض تحت حافة اللوحة السفلية. يفحص 5 نقاط على عرض اللوحة، وكل نقطة يمشي عليها
     * بلوك بلوك من فوق لتحت ويقرأ شكل التصادم الحقيقي (نص بلوك، سجاد، درج...).
     */
    private double groundY(Vector c) {
        double limit = origin.getY() + 1.0;   // أي سطح أعلى من هذا نعتبره جدار مو أرض
        double best = Double.NEGATIVE_INFINITY;
        double[] offs = {-W / 2, -W / 4, 0, W / 4, W / 2};
        for (double off : offs) {
            int bx = (int) Math.floor(c.getX() + right.getX() * off);
            int bz = (int) Math.floor(c.getZ() + right.getZ() * off);
            int top = (int) Math.floor(limit);
            int bottom = (int) Math.floor(origin.getY()) - 3;
            for (int by = top; by >= bottom; by--) {
                double t = blockTop(bx, by, bz, limit);
                if (!Double.isNaN(t)) { best = Math.max(best, t); break; }
            }
        }
        return best == Double.NEGATIVE_INFINITY ? origin.getY() : best;
    }

    /** أعلى نقطة تصادم داخل البلوك (≤ limit) أو NaN لو ما فيه. */
    private double blockTop(int x, int y, int z, double limit) {
        try {
            org.bukkit.block.Block b = world.getBlockAt(x, y, z);
            if (b.isPassable() || b.isLiquid()) return Double.NaN;
            double best = Double.NaN;
            for (org.bukkit.util.BoundingBox bb : b.getCollisionShape().getBoundingBoxes()) {
                double t = y + bb.getMaxY();
                if (t <= limit + 1.0e-6 && (Double.isNaN(best) || t > best)) best = t;
            }
            return best;
        } catch (Throwable ex) {
            return Double.NaN;
        }
    }

    /** يلوّن النص بتدرج من لون إلى لون (hex بدون #) وبخط عريض. */
    private static String gradient(String text, String fromHex, String toHex) {
        int c1, c2;
        try {
            c1 = Integer.parseInt(fromHex.replace("#", ""), 16);
            c2 = Integer.parseInt(toHex.replace("#", ""), 16);
        } catch (NumberFormatException ex) { c1 = 0x00FF87; c2 = 0x60EFFF; }
        StringBuilder sb = new StringBuilder();
        int n = text.length();
        for (int i = 0; i < n; i++) {
            double t = n <= 1 ? 0 : i / (double) (n - 1);
            int r = (int) Math.round(((c1 >> 16) & 255) * (1 - t) + ((c2 >> 16) & 255) * t);
            int g = (int) Math.round(((c1 >> 8) & 255) * (1 - t) + ((c2 >> 8) & 255) * t);
            int b = (int) Math.round((c1 & 255) * (1 - t) + (c2 & 255) * t);
            sb.append(String.format("&#%02X%02X%02X&l%c", r, g, b, text.charAt(i)));
        }
        return sb.toString();
    }

    private void build() {
        if (closed) return;
        if (player.getVehicle() != stand) return; // الـ tick راح يقفلها

        // ── تصحيح ارتفاع الجلوس: رجلين اللاعب لازم تكون على (الأرض + lift) بالضبط ──
        // الراكب ينزل تحت نقطة الكرسي بمسافة ثابتة تقريباً، فنقيس الفرق الفعلي ونعدل الكرسي مرة وحدة.
        // هذا يمنع إنك "تجلس داخل البلوك" وتنزل اللوحة تحت الأرض.
        double want = origin.getY() + lift;
        double have = player.getLocation().getY();
        if (plugin.getConfig().getBoolean("stats-panel.debug", false)) {
            plugin.getLogger().info("[StatsPanel] origin.y=" + origin.getY() + " lift=" + lift
                    + " want.y=" + want + " have.y=" + have + " seatFixed=" + seatFixed);
        }
        if (!seatFixed && Math.abs(want - have) > 0.06) {
            seatFixed = true;
            Location fixed = stand.getLocation().add(0, want - have, 0);
            stand.removePassenger(player);
            stand.teleport(fixed);
            stand.addPassenger(player);
            Bukkit.getScheduler().runTaskLater(plugin, this::build, 3L);
            return;
        }

        Location eye = player.getEyeLocation();
        double yawRad = Math.toRadians(eye.getYaw());
        Vector fwd = new Vector(-Math.sin(yawRad), 0, Math.cos(yawRad));
        right = new Vector(-Math.cos(yawRad), 0, -Math.sin(yawRad));
        normal = fwd.clone().multiply(-1);

        double dist = plugin.getConfig().getDouble("stats-panel.distance", 3.4);
        double yOff = plugin.getConfig().getDouble("stats-panel.y-offset", -0.1);
        center = eye.toVector().add(fwd.clone().multiply(dist)).add(new Vector(0, yOff, 0));
        if (plugin.getConfig().getBoolean("stats-panel.ground-snap", true)) {
            // الحافة السفلية للإطار تلمس الأرض (فوقها بـ gap صغير) وما تدخل تحتها
            double gap = plugin.getConfig().getDouble("stats-panel.ground-gap", 0.04);
            // الأرض اللي واقف عليها اللاعب = حد أدنى (اللوحة ما تنزل تحت رجلينه حتى لو الأرض قدامه أوطى)
            double gy = Math.max(groundY(center), origin.getY());
            center.setY(gy + (H + 0.24) / 2.0 + gap);
            if (plugin.getConfig().getBoolean("stats-panel.debug", false)) {
                plugin.getLogger().info("[StatsPanel] ground.y=" + gy + " center.y=" + center.getY());
            }
        }
        entYaw = eye.getYaw() + 180f + (float) plugin.getConfig().getDouble("stats-panel.rotation-offset", 0.0);
        try { player.setRotation(eye.getYaw(), 0f); } catch (Throwable ignored) { }

        arenas.clear();
        arenas.addAll(plugin.getArenaManager().getAllArenas());
        arenas.sort(Comparator
                .comparingInt((Arena a) -> a.getMenuSlot() < 0 ? 9999 : a.getMenuSlot())
                .thenComparing(a -> a.getId().toLowerCase()));

        buildBackground();
        buildHeader();
        buildNav();
        buildCursor();

        inView = true;
        buildView(view);
        inView = false;
        renderNav();
        styleTabs();
        scheduleAppear();

        Bukkit.getScheduler().runTaskLater(plugin, () -> ready = true, 8L);

        play(Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.8f, 1.5f);
        play(Sound.ITEM_BOOK_PAGE_TURN, 0.7f, 1.1f);
        play(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.4f, 1.7f);
    }

    // ── خلفية متحركة: موجة ألوان خضراء متداخلة ──
    private static final Material[] FLOW = {
            Material.GREEN_TERRACOTTA, Material.GREEN_CONCRETE, Material.MOSS_BLOCK,
            Material.EMERALD_BLOCK, Material.LIME_CONCRETE, Material.LIME_WOOL
    };
    private BlockDisplay bgFrame, bgLine;
    private final List<BlockDisplay> bgBands = new ArrayList<>();
    private int[] bgLast;

    /** تُستدعى من tick(): كل 3 ticks تحرك موجتين خضراء عبر الخلفية والإطار. */
    private void animateBackground() {
        if (!ready || ticks % 3 != 0) return;
        if (!plugin.getConfig().getBoolean("stats-panel.animated-background", true)) return;
        double speed = plugin.getConfig().getDouble("stats-panel.animation-speed", 1.0);
        if (bgLast == null) {
            bgLast = new int[bgBands.size() + 2];
            java.util.Arrays.fill(bgLast, -1);
        }
        double time = ticks * 0.06 * speed;
        int n = FLOW.length;
        for (int i = 0; i < bgBands.size(); i++) {
            // موجتان بسرعتين مختلفتين = مزيج ألوان متداخل
            double v = (Math.sin(time + i * 0.5) * 0.6 + Math.sin(time * 0.57 - i * 0.9) * 0.4 + 1.0) / 2.0;
            setFlow(bgBands.get(i), i, v, n);
        }
        double vf = (Math.sin(time * 1.3) + 1.0) / 2.0;
        setFlow(bgFrame, bgBands.size(), vf, n);
        setFlow(bgLine, bgBands.size() + 1, 1.0 - vf, n);
    }

    private void setFlow(BlockDisplay d, int slot, double v, int n) {
        if (d == null || !d.isValid()) return;
        int idx = (int) Math.round(clamp(v, 0.0, 1.0) * (n - 1));
        if (idx == bgLast[slot]) return;
        bgLast[slot] = idx;
        d.setBlock(FLOW[idx].createBlockData());
    }

    private void buildBackground() {
        // إطار أخضر مضيء خلف اللوحة
        slab(GOLD, 0, 0, -0.05, W + 0.24, H + 0.24, 15);                 // إطار ذهبي خارجي
        bgFrame = slab(GREEN, 0, 0, -0.03, W + 0.14, H + 0.14, 15);
        // خلفية بتدرج أخضر (فاتح فوق → غامق تحت) بتغيير الإضاءة
        int bands = 12;
        double bh = H / bands;
        for (int i = 0; i < bands; i++) {
            double t = i / (double) (bands - 1);
            int light = (int) Math.round(13 - t * 9);
            double y = H / 2 - bh * (i + 0.5);
            bgBands.add(slab(GREEN, 0, y, 0, W, bh + 0.004, light));
        }
        // زخارف ذهبية في الزوايا الأربع
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sy = -1; sy <= 1; sy += 2) {
                slab(GOLD, sx * (W / 2 - 0.06), sy * (H / 2 - 0.06), 0.04, 0.16, 0.16, 15);
            }
        }
    }

    private void buildHeader() {
        TierManager tm = plugin.getTierManager();
        slab(GREEN, 0, 1.4, 0.01, W, 0.4, 3);
        bgLine = slab(GREEN, 0, 1.2, 0.015, W, 0.03, 15);
        slab(GOLD, 0, 1.17, 0.016, W, 0.012, 15);
        // ── العنوان: أيقونة سيف + اسم بتدرج لوني + عنوان فرعي + شريط جانبي مضيء ──
        String title = plugin.getConfig().getString("stats-panel.title", "STARK");
        String subtitle = plugin.getConfig().getString("stats-panel.subtitle", "&7P R A C T I C E");
        if (title != null && !title.isBlank()) {
            slab(GREEN, -2.52, 1.4, 0.02, 0.05, 0.3, 15);          // شريط جانبي مضيء
            item(new ItemStack(Material.NETHERITE_SWORD), -2.27, 1.4, 0.12, 0.5f);
            String shown = (title.indexOf('&') >= 0 || title.indexOf('§') >= 0)
                    ? title
                    : gradient(title,
                        plugin.getConfig().getString("stats-panel.title-from", "00FF87"),
                        plugin.getConfig().getString("stats-panel.title-to", "60EFFF"));
            boolean hasSub = subtitle != null && !subtitle.isBlank();
            double ty = hasSub ? 1.46 : 1.4;
            text(shown, -1.3, ty, 0.05, fit(title, 1.7, 1.15f));
            if (hasSub) text(subtitle, -1.3, 1.27, 0.05, fit(subtitle, 1.7, 0.5f));
        }

        // التبويبات: PLAY | STATS | TOP | SETTINGS
        final double[] xs = {-0.12, 0.53, 1.13, 1.80};
        final double[] ws = {0.56, 0.62, 0.46, 0.76};
        final View[] targets = {View.PLAY, View.STATS, View.PICK, View.SETTINGS};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            tabBtn[i] = slab(GREEN, xs[i], 1.4, 0.02, ws[i], 0.28, 6);
            tabTxt[i] = text("&f&l" + TAB_NAMES[i], xs[i], 1.4, 0.06, 0.5f);
            Region r = new Region(xs[i], 1.4, ws[i] + 0.02, 0.34);
            r.hover = on -> styleTabs();
            r.click = () -> {
                if (activeTab() == idx && view != View.TOP) return;
                play(Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 1.5f);
                openView(targets[idx]);
            };
            r.enabled = self || (idx != 0 && idx != 3);   // الكيو والإعدادات للاعب نفسه فقط
            regions.add(r);
            tabRegions[i] = r;
        }

        // زر الإغلاق
        BlockDisplay xBtn = slab(Material.RED_CONCRETE, 2.38, 1.4, 0.02, 0.32, 0.28, 7);
        TextDisplay xTxt = text("&f&lX", 2.38, 1.4, 0.06, 1.0f);
        Region close = new Region(2.38, 1.4, 0.4, 0.34);
        close.hover = on -> {
            xBtn.setBrightness(bright(on ? 15 : 7));
            xTxt.text(comp(on ? "&e&lX" : "&f&lX"));
        };
        close.click = () -> {
            play(Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 0.9f);
            plugin.getStatsPanelManager().close(player);
        };
        regions.add(close);

        text("&8Sneak to close", -1.6, NAV_Y, 0.06, 0.6f);
        text("&7SEASON &a&l" + tm.getSeason(), 2.2, NAV_Y, 0.06, 0.55f);
    }

    private static final String[] TAB_NAMES = {"PLAY", "STATS", "TOP", "SETTINGS"};
    private final Region[] tabRegions = new Region[4];

    private int activeTab() {
        return switch (view) {
            case PLAY -> 0;
            case STATS -> 1;
            case PICK, TOP -> 2;
            case SETTINGS -> 3;
        };
    }

    private void styleTabs() {
        if (tabBtn[0] == null) return;
        int act = activeTab();
        for (int i = 0; i < 4; i++) {
            if (!tabRegions[i].enabled) {
                tabBtn[i].setBrightness(bright(2));
                tabTxt[i].text(comp("&8&l" + TAB_NAMES[i]));
                continue;
            }
            boolean active = i == act;
            boolean hov = hovered == tabRegions[i];
            tabBtn[i].setBrightness(bright(active ? 13 : hov ? 10 : 5));
            tabTxt[i].text(comp((active ? "&0&l" : "&f&l") + TAB_NAMES[i]));
        }
    }

    private void buildNav() {
        prevBtn = slab(GREEN, NAV_PREV_X, NAV_Y, 0.02, 0.5, 0.3, 6);
        prevText = text("&f&l«", NAV_PREV_X, NAV_Y, 0.06, 1.3f);
        nextBtn = slab(GREEN, NAV_NEXT_X, NAV_Y, 0.02, 0.5, 0.3, 6);
        nextText = text("&f&l»", NAV_NEXT_X, NAV_Y, 0.06, 1.3f);
        pageText = text("", NAV_MID_X, NAV_Y, 0.06, 0.9f);

        prevRegion = new Region(NAV_PREV_X, NAV_Y, 0.6, 0.4);
        prevRegion.hover = on -> styleButton(prevBtn, prevText, "«", prevRegion.enabled, on);
        prevRegion.click = () -> navTurn(-1);
        regions.add(prevRegion);

        nextRegion = new Region(NAV_NEXT_X, NAV_Y, 0.6, 0.4);
        nextRegion.hover = on -> styleButton(nextBtn, nextText, "»", nextRegion.enabled, on);
        nextRegion.click = () -> navTurn(1);
        regions.add(nextRegion);
    }

    private void buildCursor() {
        curH = cursorSlab(0.2, 0.04);
        curV = cursorSlab(0.04, 0.2);
    }

    private BlockDisplay cursorSlab(double w, double h) {
        Transformation fin = slabTf(w, h, 0.012, 0, 1);
        BlockDisplay e = world.spawn(at(0, 0, CURSOR_Z), BlockDisplay.class, b -> {
            prep(b);
            b.setBlock(Material.LIME_CONCRETE.createBlockData());
            b.setBrightness(bright(15));
            b.setTransformation(slabTf(w, h, 0.012, 0, 0.02));
            b.setTeleportDuration(2);
            b.setGlowing(true);
            b.setGlowColorOverride(Color.fromRGB(90, 255, 90));
        });
        reg(e, fin);
        return e;
    }

    // ═════════════════════════════════════════════
    //  الواجهات (Views)
    // ═════════════════════════════════════════════

    private void clearView() {
        removeAll(viewEntities);
        viewRegions.clear();
        hovered = null;
        cards = new Card[PER_PAGE];
        cardRegions = new Region[PER_PAGE];
        if (cursorBig) {
            cursorBig = false;
            applyCursorSize(false);
        }
    }

    private void openView(View v) {
        if (closed || !ready) return;
        view = v;
        clearView();
        inView = true;
        buildView(v);
        inView = false;
        renderNav();
        styleTabs();
        scheduleAppear();
    }

    private void buildView(View v) {
        switch (v) {
            case PLAY -> buildPlayView();
            case STATS -> buildStatsView();
            case PICK -> buildPickView();
            case TOP -> buildTopView();
            case SETTINGS -> buildSettingsView();
        }
    }

    // ───────── STATS ─────────

    private void buildStatsView() {
        TierManager tm = plugin.getTierManager();
        StatsManager sm = plugin.getStatsManager();
        UUID uuid = targetId;

        slab(GREEN, PROFILE_X, PROFILE_Y, 0.01, PROFILE_W + 0.06, PROFILE_H + 0.06, 9);
        slab(GREEN, PROFILE_X, PROFILE_Y, 0.02, PROFILE_W, PROFILE_H, 4);

        slab(GOLD, PROFILE_X, 0.62, 0.03, 0.9, 0.9, 15);                  // إطار ذهبي للرأس
        slab(Material.BLACK_CONCRETE, PROFILE_X, 0.62, 0.035, 0.84, 0.84, 5);
        headItem(headOf(target), PROFILE_X, 0.62, 0.12, 0.8f);
        text("&f&l" + targetName, PROFILE_X, -0.08, 0.06, fit(targetName, 1.3, 1.0f));
        slab(GOLD, PROFILE_X, -0.21, 0.03, 1.1, 0.012, 15);

        int pts = tm.overallPoints(uuid);
        int rank = tm.overallRank(uuid);
        StatsManager.PlayerStats ps = sm.getPlayerStats(uuid);
        int w = ps == null ? 0 : ps.wins();
        int l = ps == null ? 0 : ps.losses();

        text("&7Points &a&l" + pts, PROFILE_X, -0.40, 0.06, 0.75f);
        text("&7Rank &e&l" + (rank > 0 ? "#" + rank : "-"), PROFILE_X, -0.64, 0.06, 0.75f);
        text("&7Best " + tm.displayBest(uuid), PROFILE_X, -0.88, 0.06, 0.75f);
        text("&a" + w + "W &8· &c" + l + "L", PROFILE_X, -1.07, 0.06, 0.7f);

        for (int i = 0; i < PER_PAGE; i++) cards[i] = buildCard(i);
        renderCards(false);
    }

    // ───────── PICK (اختيار القسم) ─────────

    private void buildPickView() {
        TierManager tm = plugin.getTierManager();

        // كرت التوب العام على اليسار
        BlockDisplay border = slab(GREEN, PROFILE_X, PROFILE_Y, 0.01, PROFILE_W + 0.06, PROFILE_H + 0.06, 9);
        BlockDisplay bg = slab(GREEN, PROFILE_X, PROFILE_Y, 0.02, PROFILE_W, PROFILE_H, 4);
        ItemDisplay star = item(new ItemStack(Material.NETHER_STAR), PROFILE_X, 0.55, 0.12, ICON_BIG);
        text("&6&lOVERALL", PROFILE_X, -0.1, 0.06, 1.0f);
        text("&7Total tier points", PROFILE_X, -0.38, 0.06, 0.6f);
        int rank = tm.overallRank(targetId);
        text("&7" + (self ? "Your" : targetName + "'s") + " rank &e&l" + (rank > 0 ? "#" + rank : "-"),
                PROFILE_X, -0.65, 0.06, fit("Your rank #00", 1.3, 0.65f));
        text("&aClick to open", PROFILE_X, -1.0, 0.06, 0.6f);

        Region r = new Region(PROFILE_X, PROFILE_Y, PROFILE_W, PROFILE_H);
        r.hover = on -> {
            border.setBrightness(bright(on ? 15 : 9));
            bg.setBrightness(bright(on ? 9 : 4));
            animate(star, scaleTf(on ? ICON_BIG * 1.15f : ICON_BIG), 4);
        };
        r.click = () -> {
            play(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.5f);
            play(Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, 1.6f);
            topArena = null;
            topPage = 0;
            openView(View.TOP);
        };
        addRegion(r);

        for (int i = 0; i < PER_PAGE; i++) cards[i] = buildCard(i);
        renderCards(false);
    }

    // ───────── TOP (ترتيب قسم) ─────────

    private List<Row> topRows() {
        TierManager tm = plugin.getTierManager();
        List<Row> out = new ArrayList<>();
        if (topArena != null) {
            for (TierManager.TopEntry e : tm.getTop(topArena.getId())) {
                out.add(new Row(String.valueOf(e.name()), e.uuid(), e.tier().colored() + " &8· &7" + e.rating()));
            }
        } else {
            int n = 0;
            for (TierManager.OverallEntry e : tm.getOverall()) {
                if (n++ >= 50) break;
                String best = e.kits().isEmpty() ? "" : e.kits().get(0).tier().colored() + " &8· ";
                out.add(new Row(String.valueOf(e.name()), e.uuid(), best + "&a" + e.points() + " &7pts"));
            }
        }
        return out;
    }

    private int topPageCount() {
        return Math.max(1, (int) Math.ceil(topRows().size() / (double) ROWS_PER_PAGE));
    }

    private void buildTopView() {
        List<Row> rows = topRows();
        int pagesCount = Math.max(1, (int) Math.ceil(rows.size() / (double) ROWS_PER_PAGE));
        topPage = Math.max(0, Math.min(topPage, pagesCount - 1));

        // ── العمود الأيسر: معلومات القسم + رجوع ──
        slab(GREEN, PROFILE_X, PROFILE_Y, 0.01, PROFILE_W + 0.06, PROFILE_H + 0.06, 9);
        slab(GREEN, PROFILE_X, PROFILE_Y, 0.02, PROFILE_W, PROFILE_H, 4);

        ItemStack icon;
        String title;
        if (topArena == null) {
            icon = new ItemStack(Material.NETHER_STAR);
            title = "&6&lOVERALL";
        } else {
            ItemStack it = topArena.getDisplayItem();
            icon = (it == null || it.getType().isAir()) ? new ItemStack(Material.DIAMOND_SWORD) : it.clone();
            icon.setAmount(1);
            title = "&a&l" + topArena.getId();
        }
        item(icon, PROFILE_X, 0.68, 0.12, ICON_BIG);
        text(title, PROFILE_X, 0.05, 0.06, fit(plain(title), 1.3, 1.0f));
        text("&7TOP PLAYERS", PROFILE_X, -0.2, 0.06, 0.6f);

        int myPos = -1;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).uuid().equals(player.getUniqueId())) { myPos = i + 1; break; }
        }
        text("&7You &e&l" + (myPos > 0 ? "#" + myPos : "-"), PROFILE_X, -0.45, 0.06, 0.75f);

        BlockDisplay backBtn = slab(GREEN, PROFILE_X, -0.95, 0.03, 1.2, 0.32, 6);
        TextDisplay backTxt = text("&f&l« BACK", PROFILE_X, -0.95, 0.07, 0.8f);
        Region back = new Region(PROFILE_X, -0.95, 1.3, 0.4);
        back.hover = on -> {
            backBtn.setBrightness(bright(on ? 14 : 6));
            backTxt.text(comp(on ? "&e&l« BACK" : "&f&l« BACK"));
        };
        back.click = () -> {
            play(Sound.ITEM_BOOK_PAGE_TURN, 0.9f, 1.0f);
            play(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.2f);
            openView(View.PICK);
        };
        addRegion(back);

        // ── الصفوف: 2 أعمدة × 5 ──
        if (rows.isEmpty()) {
            text("&7No ranked players yet", 0.8, 0.1, 0.06, 0.95f);
            return;
        }
        for (int i = 0; i < ROWS_PER_PAGE; i++) {
            int idx = topPage * ROWS_PER_PAGE + i;
            if (idx >= rows.size()) break;
            Row row = rows.get(idx);
            double rx = COL_X[i / 5];
            double ry = LIST_Y[i % 5];
            boolean mine = row.uuid().equals(player.getUniqueId());
            int rankNo = idx + 1;

            slab(GREEN, rx, ry, 0.02, ROW_W, ROW_H, mine ? 9 : 4);
            if (mine) slab(GREEN, rx, ry, 0.015, ROW_W + 0.05, ROW_H + 0.05, 15);

            String rankColor = switch (rankNo) {
                case 1 -> "&6&l";
                case 2 -> "&#C0C0C0&l";
                case 3 -> "&#CD7F32&l";
                default -> "&7&l";
            };
            text(rankColor + "#" + rankNo, rx - 0.66, ry, 0.06, 0.8f);
            headItem(headOf(Bukkit.getOfflinePlayer(row.uuid())), rx - 0.36, ry, 0.1, 0.34f);
            text("&f&l" + row.name(), rx + 0.28, ry + 0.085, 0.06, fit(row.name(), 1.0, 0.7f));
            text(row.sub(), rx + 0.28, ry - 0.095, 0.06, 0.5f);
        }
    }

    // ───────── PLAY (كيو) ─────────

    private BlockDisplay randBorder, randBg, leaveBorder, leaveBg;
    private ItemDisplay randIcon, leaveIcon;
    private TextDisplay randState, leaveTitle, leaveSub;
    private Region randRegion, leaveRegion;

    private void buildPlayView() {
        final double rcy = ROW_Y[0];
        final double lcy = ROW_Y[1];

        // ── كرت الكيو العشوائي ──
        randBorder = slab(GREEN, PROFILE_X, rcy, 0.01, PROFILE_W + 0.06, SIDE_H + 0.06, 7);
        randBg = slab(GREEN, PROFILE_X, rcy, 0.02, PROFILE_W, SIDE_H, 4);
        slab(GOLD, PROFILE_X, rcy + SIDE_H / 2 - 0.02, 0.025, PROFILE_W - 0.12, 0.014, 15);   // خط ذهبي علوي
        randIcon = item(new ItemStack(Material.SPECTRAL_ARROW), PROFILE_X, rcy + 0.2, 0.12, ICON);
        text("&f&lRANDOM", PROFILE_X, rcy - 0.18, 0.06, 0.8f);
        randState = text("", PROFILE_X, rcy - 0.40, 0.06, 0.62f);

        randRegion = new Region(PROFILE_X, rcy, PROFILE_W, SIDE_H);
        randRegion.hover = on -> {
            boolean q = plugin.getQueueManager().isQueuedRandom(player);
            randBorder.setBrightness(bright(on ? 15 : q ? 12 : 7));
            randBg.setBrightness(bright(on ? 9 : q ? 6 : 4));
            animate(randIcon, scaleTf(on ? ICON_HOVER : ICON), 4);
        };
        randRegion.click = () -> {
            play(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.5f);
            plugin.getInventoryListener().panelRandomToggle(player);
            if (!closed) refreshPlay();
        };
        addRegion(randRegion);

        // ── كرت الخروج من كل الكيوهات ──
        leaveBorder = slab(Material.RED_CONCRETE, PROFILE_X, lcy, 0.01, PROFILE_W + 0.06, SIDE_H + 0.06, 5);
        leaveBg = slab(GREEN, PROFILE_X, lcy, 0.02, PROFILE_W, SIDE_H, 4);
        slab(GOLD, PROFILE_X, lcy + SIDE_H / 2 - 0.02, 0.025, PROFILE_W - 0.12, 0.014, 15);   // خط ذهبي علوي
        leaveIcon = item(new ItemStack(Material.RED_BED), PROFILE_X, lcy + 0.2, 0.12, ICON);
        leaveTitle = text("", PROFILE_X, lcy - 0.18, 0.06, 0.8f);
        leaveSub = text("", PROFILE_X, lcy - 0.40, 0.06, 0.6f);

        leaveRegion = new Region(PROFILE_X, lcy, PROFILE_W, SIDE_H);
        leaveRegion.hover = on -> {
            boolean q = plugin.getQueueManager().isQueued(player);
            leaveBorder.setBrightness(bright(on && q ? 15 : q ? 9 : 3));
            leaveBg.setBrightness(bright(on && q ? 8 : 4));
            animate(leaveIcon, scaleTf(on && q ? ICON_HOVER : ICON), 4);
        };
        leaveRegion.click = () -> {
            play(Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, 0.9f);
            plugin.getInventoryListener().panelLeaveAll(player);
            if (!closed) refreshPlay();
        };
        addRegion(leaveRegion);

        // ── كروت الأرينات ──
        for (int i = 0; i < PER_PAGE; i++) cards[i] = buildCard(i);
        renderCards(false);
        refreshPlayLeft();
    }

    /** يحدّث أعداد الكيو وحالتك كل ثانية وبعد أي كلك. */
    private void refreshPlay() {
        if (view != View.PLAY || closed) return;
        renderCards(false);
        refreshPlayLeft();
    }

    private void refreshPlayLeft() {
        if (randState == null) return;
        var qm = plugin.getQueueManager();
        boolean rq = qm.isQueuedRandom(player);
        randState.text(comp(rq ? "&a&lQUEUED &7· click to leave"
                               : "&e" + qm.getRandomQueueSize() + " &7waiting"));
        randState.setTransformation(scaleTf(fit(rq ? "QUEUED · click to leave" : "00 waiting", 1.4, 0.62f)));
        randBorder.setBrightness(bright(hovered == randRegion ? 15 : rq ? 12 : 7));
        randBg.setBrightness(bright(hovered == randRegion ? 9 : rq ? 6 : 4));

        boolean queued = qm.isQueued(player);
        leaveRegion.enabled = queued;
        if (queued) {
            leaveTitle.text(comp("&c&lLEAVE QUEUE"));
            List<String> list = qm.getQueuedArenas(player);
            String names = list.isEmpty() ? (rq ? "random" : "") : String.join(", ", list);
            leaveSub.text(comp("&7" + names));
            leaveSub.setTransformation(scaleTf(fit(names, 1.4, 0.6f)));
        } else {
            leaveTitle.text(comp("&8&lQUEUE"));
            leaveSub.text(comp("&8not in a queue"));
            leaveSub.setTransformation(scaleTf(0.6f));
        }
        leaveBorder.setBrightness(bright(hovered == leaveRegion && queued ? 15 : queued ? 9 : 3));
    }

    // ───────── SETTINGS ─────────

    private static final class Opt {
        final SettingsManager.Setting setting; final Material icon; final String label; final String desc;
        Opt(SettingsManager.Setting s, Material icon, String label, String desc) {
            this.setting = s; this.icon = icon; this.label = label; this.desc = desc;
        }
    }

    private static final Opt[] OPTS = {
        new Opt(SettingsManager.Setting.HIDE_CHAT, Material.OAK_SIGN, "Hide Chat", "Hides all player chat messages from your screen."),
        new Opt(SettingsManager.Setting.HIDE_SCOREBOARD, Material.PAINTING, "Hide Scoreboard", "Removes the scoreboard from your screen."),
        new Opt(SettingsManager.Setting.HIDE_PLAYERS, Material.PLAYER_HEAD, "Hide Players", "Makes all other players invisible to you."),
        new Opt(SettingsManager.Setting.BLOCK_DUEL_REQUESTS, Material.SHIELD, "Block Duel Requests", "Prevents other players from challenging you."),
        new Opt(SettingsManager.Setting.MUTE_SOUNDS, Material.NOTE_BLOCK, "Mute Duel Sounds", "Disables all duel-related sounds for you."),
        new Opt(SettingsManager.Setting.HIDE_ACTIONBAR, Material.CLOCK, "Hide Queue Actionbar", "Hides the queue status bar above your hotbar."),
        new Opt(SettingsManager.Setting.HIDE_DEATH_MESSAGES, Material.SKELETON_SKULL, "Hide Death Messages", "Hides death messages from your chat."),
        new Opt(SettingsManager.Setting.HIDE_JOIN_QUIT_MESSAGES, Material.OAK_DOOR, "Hide Join/Quit", "Hides join and quit messages from your chat."),
        new Opt(SettingsManager.Setting.HIDE_RANKUP_TITLE, Material.GOLDEN_HELMET, "Hide Rankup Title", "Turns off the rankup title and sounds."),
        new Opt(SettingsManager.Setting.AURA_GG, Material.FIREWORK_ROCKET, "Auto GG", "Says \"gg\" in chat when you win a duel."),
    };

    private static final double SET_W = 2.4;
    private static final double[] SET_X = {-1.2, 1.25};

    private void buildSettingsView() {
        SettingsManager sm = plugin.getSettingsManager();
        for (int i = 0; i < OPTS.length; i++) {
            final Opt o = OPTS[i];
            double rx = SET_X[i / 5];
            double ry = LIST_Y[i % 5];

            BlockDisplay bg = slab(GREEN, rx, ry, 0.02, SET_W, ROW_H, 4);
            item(new ItemStack(o.icon), rx - 1.0, ry, 0.1, 0.34f);
            text("&f&l" + o.label, rx - 0.12, ry, 0.06, fit(o.label, 1.35, 0.72f));
            BlockDisplay pill = slab(GREEN, rx + 0.88, ry, 0.04, 0.5, 0.24, 6);
            TextDisplay state = text("", rx + 0.88, ry, 0.08, 0.6f);
            styleToggle(pill, state, sm.isEnabled(player.getUniqueId(), o.setting));

            Region r = new Region(rx, ry, SET_W, ROW_H);
            r.hover = on -> {
                bg.setBrightness(bright(on ? 9 : 4));
                if (on) player.sendActionBar(comp("&7" + o.desc));
            };
            r.click = () -> {
                sm.toggle(player, o.setting);
                boolean now = sm.isEnabled(player.getUniqueId(), o.setting);
                styleToggle(pill, state, now);
                play(Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, now ? 1.7f : 0.9f);
                play(now ? Sound.ENTITY_EXPERIENCE_ORB_PICKUP : Sound.UI_BUTTON_CLICK, 0.5f, now ? 1.6f : 1.0f);
            };
            addRegion(r);
        }
    }

    private void styleToggle(BlockDisplay pill, TextDisplay state, boolean on) {
        pill.setBlock((on ? Material.LIME_CONCRETE : Material.RED_CONCRETE).createBlockData());
        pill.setBrightness(bright(on ? 15 : 7));
        state.text(comp(on ? "&0&lON" : "&f&lOFF"));
    }

    // ───────── الكروت (STATS + PICK) ─────────

    private Card buildCard(int i) {
        Card c = new Card();
        c.cx = COL_X[i / 5];
        c.cy = LIST_Y[i % 5];
        c.border = slab(GREEN, c.cx, c.cy, 0.01, CARD_W + 0.06, CARD_H + 0.06, 7);
        c.bg = slab(GREEN, c.cx, c.cy, 0.02, CARD_W, CARD_H, 4);
        slab(GOLD, c.cx - CARD_W / 2 + 0.03, c.cy, 0.025, 0.014, CARD_H - 0.1, 15);   // خط ذهبي جانبي
        c.icon = item(new ItemStack(Material.DIAMOND_SWORD), c.cx - 0.62, c.cy, 0.12, ROW_ICON);
        c.name = text("", c.cx - 0.04, c.cy + 0.085, 0.06, 0.7f);
        c.tier = text("", c.cx - 0.04, c.cy - 0.095, 0.06, 0.5f);
        c.rating = text("", c.cx + 0.58, c.cy + 0.085, 0.06, 0.5f);
        c.wl = text("", c.cx + 0.58, c.cy - 0.095, 0.06, 0.5f);

        Region r = new Region(c.cx, c.cy, CARD_W, CARD_H);
        r.hover = on -> hoverCard(c, on);
        r.click = () -> clickCard(c);
        addRegion(r);
        cardRegions[i] = r;
        return c;
    }

    /** يحط حجم النص، ولو الكيان لسا ما ظهر (أنميشن الظهور) يعدّل هدف الأنميشن عشان ما يرجّع الحجم القديم. */
    private void setScale(TextDisplay t, float s) {
        Transformation tf = scaleTf(s);
        t.setTransformation(tf);
        int i = appearDisplays.indexOf(t);
        if (i >= 0) appearTargets.set(i, tf);
    }

    private void setText(TextDisplay t, String legacy, double maxW, float base) {
        t.text(comp(legacy));
        setScale(t, legacy.isEmpty() ? base : fit(legacy, maxW, base));
    }

    private int pages() { return Math.max(1, (int) Math.ceil(arenas.size() / (double) PER_PAGE)); }

    private void renderCards(boolean pop) {
        page = Math.max(0, Math.min(page, pages() - 1));
        for (int i = 0; i < PER_PAGE; i++) {
            Card c = cards[i];
            if (c == null) continue;
            int idx = page * PER_PAGE + i;
            Arena a = idx < arenas.size() ? arenas.get(idx) : null;
            fill(c, a);
            cardRegions[i].enabled = a != null;
            hoverVisual(c, hovered == cardRegions[i] && a != null);
            if (pop && a != null) {
                c.icon.setInterpolationDuration(0);
                c.icon.setInterpolationDelay(0);
                c.icon.setTransformation(scaleTf(0.05f));
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!closed && c.icon.isValid()) animate(c.icon, scaleTf(ROW_ICON), 7);
                }, 2L);
            }
        }
    }

    private void fill(Card c, Arena a) {
        c.arena = a;
        c.queued = false;
        if (a == null) {
            c.profile = null;
            c.icon.setItemStack(null);
            c.name.text(Component.empty());
            c.tier.text(Component.empty());
            c.rating.text(Component.empty());
            c.wl.text(Component.empty());
            c.bg.setBrightness(bright(2));
            c.border.setBrightness(bright(4));
            return;
        }
        TierManager tm = plugin.getTierManager();

        ItemStack it = a.getDisplayItem();
        it = (it == null || it.getType().isAir()) ? new ItemStack(Material.DIAMOND_SWORD) : it.clone();
        it.setAmount(1);
        c.icon.setItemStack(it);

        String id = a.getId();
        // مساحات النص داخل الصف: اليسار (الاسم/التفاصيل) 0.8 بلوك، واليمين (معلومات صغيرة) 0.42 بلوك
        final double LEFT_W = 0.8, RIGHT_W = 0.42;

        if (view == View.PLAY) {
            c.profile = null;
            int playing = plugin.getDuelManager().getActiveCountForArena(id);
            int waiting = plugin.getQueueManager().getQueueSize(a);
            c.queued = plugin.getQueueManager().isQueuedFor(player, a);
            setText(c.name, (c.queued ? "&a&l" : "&f&l") + id, LEFT_W, 0.7f);
            setText(c.tier, "&a" + playing + " &7playing", LEFT_W, 0.5f);
            setText(c.wl, "&e" + waiting + " &7wait", RIGHT_W, 0.5f);
            setText(c.rating, c.queued ? "&a&lQUEUED" : "", RIGHT_W, 0.5f);
            return;
        }

        setText(c.name, "&f&l" + id, LEFT_W, 0.7f);

        if (view == View.PICK) {
            // بطل القسم (#1)
            c.profile = null;
            List<TierManager.TopEntry> top = tm.getTop(id);
            if (top.isEmpty()) {
                setText(c.tier, "&8No players", LEFT_W, 0.55f);
                setText(c.rating, "", RIGHT_W, 0.5f);
            } else {
                TierManager.TopEntry first = top.get(0);
                setText(c.tier, "&6#1 &f" + first.name(), LEFT_W, 0.6f);
                setText(c.rating, first.tier().colored(), RIGHT_W, 0.5f);
            }
            setText(c.wl, "&aTOP 10", RIGHT_W, 0.5f);
            return;
        }

        TierProfile p = self ? tm.getFresh(targetId, targetName, a.getId())
                             : tm.get(targetId, targetName, a.getId());
        c.profile = p;

        setText(c.tier, tm.label(p), LEFT_W, 0.8f);
        setText(c.rating, p.placed ? "&7" + p.rating : "", RIGHT_W, 0.55f);
        int games = p.wins + p.losses;
        setText(c.wl, games > 0 ? "&a" + p.wins + "&7W &c" + p.losses + "&7L" : "&8no games", RIGHT_W, 0.5f);
    }

    // ═════════════════════════════════════════════
    //  الهوفر والكلك والتنقل
    // ═════════════════════════════════════════════

    private void hoverCard(Card c, boolean on) {
        if (c.arena == null) return;
        hoverVisual(c, on);
    }

    private void hoverVisual(Card c, boolean on) {
        if (c.arena == null) return;
        c.border.setBrightness(bright(on ? 15 : c.queued ? 12 : 7));
        c.bg.setBrightness(bright(on ? 9 : c.queued ? 6 : 4));
        animate(c.bg, slabTf(CARD_W, CARD_H, 0.01, on ? 0.06 : 0, on ? 1.04 : 1), 4);
        animate(c.border, slabTf(CARD_W + 0.06, CARD_H + 0.06, 0.01, on ? 0.05 : 0, on ? 1.04 : 1), 4);
        animate(c.icon, scaleTf(on ? ROW_ICON_HOVER : ROW_ICON), 4);
    }

    private void clickCard(Card c) {
        if (c.arena == null) return;
        play(Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.6f, 1.5f);
        play(Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, 1.6f);

        if (view == View.PLAY) {
            plugin.getInventoryListener().panelQueueToggle(player, c.arena);
            if (!closed) refreshPlay();
            return;
        }
        if (view == View.PICK) {
            topArena = c.arena;
            topPage = 0;
            openView(View.TOP);
            return;
        }
        if (c.profile == null) return;
        TierProfile p = c.profile;
        TierManager tm = plugin.getTierManager();
        player.sendActionBar(comp("&a&l" + c.arena.getId() + " &8» " + tm.label(p)
                + " &8| &7Rating &f" + p.rating
                + " &8| &7Peak " + p.peakTier.colored()
                + " &8| &a" + p.wins + "W &c" + p.losses + "L"));
    }

    private void styleButton(BlockDisplay btn, TextDisplay txt, String glyph, boolean enabled, boolean hover) {
        btn.setBrightness(bright(!enabled ? 3 : hover ? 14 : 6));
        txt.text(comp(!enabled ? "&8" + glyph : (hover ? "&e&l" : "&f&l") + glyph));
    }

    private int navPages() { return view == View.TOP ? topPageCount() : view == View.SETTINGS ? 1 : pages(); }
    private int navPage() { return view == View.TOP ? topPage : view == View.SETTINGS ? 0 : page; }

    private void renderNav() {
        pageText.text(comp("&f&l" + (navPage() + 1) + " &7/ &f&l" + navPages()));
        prevRegion.enabled = navPage() > 0;
        nextRegion.enabled = navPage() < navPages() - 1;
        styleButton(prevBtn, prevText, "«", prevRegion.enabled, hovered == prevRegion);
        styleButton(nextBtn, nextText, "»", nextRegion.enabled, hovered == nextRegion);
    }

    private void navTurn(int dir) {
        int np = navPage() + dir;
        if (np < 0 || np >= navPages()) {
            play(Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.7f);
            return;
        }
        if (view == View.TOP) {
            topPage = np;
            openView(View.TOP);
        } else {
            page = np;
            renderCards(true);
            renderNav();
        }
        play(Sound.ITEM_BOOK_PAGE_TURN, 0.9f, 1.0f);
        play(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, dir > 0 ? 1.4f : 1.2f);
    }

    /** سكرول الماوس. */
    public void scroll(int dir) {
        if (!ready || closed) return;
        if (ticks - lastScroll < 3) return;
        lastScroll = ticks;
        navTurn(dir);
    }

    /** كلك (يسار أو يمين). */
    public void click() {
        if (!ready || closed) return;
        if (ticks - lastClick < 4) return;
        lastClick = ticks;
        Region r = hovered;
        if (r == null || !r.enabled) return;
        r.click.run();
        pulseCursor();
    }

    private void pulseCursor() {
        if (closed || curH == null) return;
        animate(curH, slabTf(0.2, 0.04, 0.012, 0, 0.6), 2);
        animate(curV, slabTf(0.04, 0.2, 0.012, 0, 0.6), 2);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!closed) applyCursorSize(cursorBig);
        }, 3L);
    }

    private void applyCursorSize(boolean big) {
        double k = big ? 1.4 : 1.0;
        animate(curH, slabTf(0.2, 0.04, 0.012, 0, k), 4);
        animate(curV, slabTf(0.04, 0.2, 0.012, 0, k), 4);
    }

    // ═════════════════════════════════════════════
    //  Tick: الكرسر + الهوفر
    // ═════════════════════════════════════════════

    /** @return false لو اللوحة لازم تنقفل. */
    public boolean tick() {
        if (closed) return false;
        ticks++;
        if (!player.isOnline() || !player.isValid()) return false;
        if (stand == null || !stand.isValid() || player.getVehicle() != stand) return false;
        if (!player.getWorld().equals(world)) return false;
        if (center == null) return true;
        animateBackground();
        if (view == View.PLAY && ready && ticks % 20 == 0) refreshPlay();

        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection();
        Vector eyeV = eye.toVector();
        double dn = dir.dot(normal);
        if (dn > -0.02) return true; // يطالع بعيد عن اللوحة

        double dist = eyeV.clone().subtract(center).dot(normal);
        if (dist <= 0.1) return true;
        double t = -dist / dn;
        Vector hit = eyeV.clone().add(dir.clone().multiply(t));
        Vector rel = hit.clone().subtract(center);
        double hx = rel.dot(right);
        double hy = rel.getY();

        boolean inside = Math.abs(hx) <= W / 2 && Math.abs(hy) <= H / 2;
        double cx = clamp(hx, -W / 2 + 0.1, W / 2 - 0.1);
        double cy = clamp(hy, -H / 2 + 0.1, H / 2 - 0.1);

        // الكرسر يترسم قدام اللوحة على نفس خط النظر
        Vector onPlane = center.clone().add(right.clone().multiply(cx)).add(new Vector(0, cy, 0));
        double k = (dist - CURSOR_Z) / dist;
        Vector draw = eyeV.clone().add(onPlane.subtract(eyeV).multiply(k));
        moveCursor(draw);

        Region now = null;
        if (inside && ready) {
            for (Region r : viewRegions) {
                if (r.contains(hx, hy)) { now = r; break; }
            }
            if (now == null) {
                for (Region r : regions) {
                    if (r.contains(hx, hy)) { now = r; break; }
                }
            }
        }
        if (now != hovered) {
            Region old = hovered;
            hovered = now;
            if (old != null) old.hover.accept(false);
            if (now != null) {
                now.hover.accept(true);
                play(Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.35f, 1.9f);
            }
            boolean big = now != null;
            if (big != cursorBig) {
                cursorBig = big;
                applyCursorSize(big);
            }
        }
        return true;
    }

    private void moveCursor(Vector p) {
        if (curH == null || curV == null) return;
        if (lastCursor != null && lastCursor.distanceSquared(p) < 1.0e-6) return;
        lastCursor = p;
        Location l = new Location(world, p.getX(), p.getY(), p.getZ(), entYaw, 0f);
        curH.teleport(l);
        curV.teleport(l);
    }

    // ═════════════════════════════════════════════
    //  أدوات إنشاء الكيانات
    // ═════════════════════════════════════════════

    private Location at(double lx, double ly, double lz) {
        return new Location(world,
                center.getX() + right.getX() * lx + normal.getX() * lz,
                center.getY() + ly,
                center.getZ() + right.getZ() * lx + normal.getZ() * lz,
                entYaw, 0f);
    }

    private void prep(Display d) {
        d.setVisibleByDefault(false);
        d.setPersistent(false);
        d.setInvulnerable(true);
        d.setInterpolationDuration(6);
        d.setViewRange(1.5f);
    }

    private void reg(Display d, Transformation fin) {
        (inView ? viewEntities : entities).add(d);
        player.showEntity(plugin, d);
        appearDisplays.add(d);
        appearTargets.add(fin);
    }

    private void addRegion(Region r) {
        (inView ? viewRegions : regions).add(r);
    }

    /** يشغّل أنميشن الظهور لكل الكيانات الجديدة. */
    private void scheduleAppear() {
        final List<Display> ds = new ArrayList<>(appearDisplays);
        final List<Transformation> ts = new ArrayList<>(appearTargets);
        appearDisplays.clear();
        appearTargets.clear();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (closed) return;
            for (int i = 0; i < ds.size(); i++) {
                if (ds.get(i).isValid()) animate(ds.get(i), ts.get(i), 7);
            }
        }, 2L);
    }

    private BlockDisplay slab(Material m, double cx, double cy, double z, double w, double h, int light) {
        final double d = 0.01;
        Transformation fin = slabTf(w, h, d, 0, 1);
        BlockDisplay e = world.spawn(at(cx, cy, z), BlockDisplay.class, b -> {
            prep(b);
            b.setBlock(m.createBlockData());
            b.setBrightness(bright(light));
            b.setTransformation(slabTf(w, h, d, 0, 0.02));
        });
        reg(e, fin);
        return e;
    }

    private TextDisplay text(String legacy, double cx, double cy, double z, float scale) {
        TextDisplay t = world.spawn(at(cx, cy, z), TextDisplay.class, e -> {
            prep(e);
            e.text(comp(legacy));
            e.setBillboard(Display.Billboard.FIXED);
            e.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            e.setDefaultBackground(false);
            e.setShadowed(true);
            e.setSeeThrough(false);
            e.setLineWidth(1000);
            e.setAlignment(TextDisplay.TextAlignment.CENTER);
            e.setBrightness(bright(15));
            e.setTransformation(scaleTf(scale * 0.02f));
        });
        reg(t, scaleTf(scale));
        return t;
    }

    private ItemDisplay item(ItemStack stack, double cx, double cy, double z, float scale) {
        ItemDisplay i = world.spawn(at(cx, cy, z), ItemDisplay.class, e -> {
            prep(e);
            e.setItemStack(stack);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GUI);
            e.setBrightness(bright(15));
            e.setTransformation(scaleTf(scale * 0.02f));
        });
        reg(i, scaleTf(scale));
        return i;
    }

    /**
     * رأس لاعب بمواجهة مستقيمة.
     * وضع GUI: عرض الـ GUI يدوّر الرأس (X=30° ثم Y=45°) فنلغيه بالدوران العكسي بنفس الترتيب المعاكس
     * (Y أول ثم X) — الترتيب الغلط هو اللي كان يخلي الرأس مايل.
     * وضع FIXED (إطار العرض): بدون ميلان أصلاً، احتياط لو الـ GUI ما ضبط عندك.
     * الإعدادات في config.yml: stats-panel.head-mode و stats-panel.head-yaw.
     */
    private ItemDisplay headItem(ItemStack stack, double cx, double cy, double z, float scale) {
        final boolean fixed = headFixed();
        ItemDisplay i = world.spawn(at(cx, cy, z), ItemDisplay.class, e -> {
            prep(e);
            e.setItemStack(stack);
            e.setItemDisplayTransform(fixed ? ItemDisplay.ItemDisplayTransform.FIXED
                                            : ItemDisplay.ItemDisplayTransform.GUI);
            e.setBrightness(bright(15));
            e.setTransformation(headTf(scale * 0.02f));
        });
        reg(i, headTf(scale));
        return i;
    }

    private boolean headFixed() {
        return "FIXED".equalsIgnoreCase(plugin.getConfig().getString("stats-panel.head-mode", "GUI"));
    }

    private Transformation headTf(float s) {
        double yaw = plugin.getConfig().getDouble("stats-panel.head-yaw", 0.0);
        Quaternionf cancel = new Quaternionf();
        if (headFixed()) {
            cancel.rotateY((float) Math.toRadians(yaw));
        } else {
            cancel.rotateY((float) Math.toRadians(-45.0 + yaw)).rotateX((float) Math.toRadians(-30.0));
        }
        return new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(s, s, s * 0.25f), cancel);
    }

    private static ItemStack headOf(OfflinePlayer p) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        if (head.getItemMeta() instanceof SkullMeta meta) {
            meta.setOwningPlayer(p);
            head.setItemMeta(meta);
        }
        return head;
    }

    private static void animate(Display d, Transformation t, int duration) {
        d.setInterpolationDuration(duration);
        d.setInterpolationDelay(0);
        d.setTransformation(t);
    }

    private static Display.Brightness bright(int level) {
        int l = Math.max(0, Math.min(15, level));
        return new Display.Brightness(l, l);
    }

    /** شريحة مركزها نقطة الكيان، lift = ارتفاعها باتجاه اللاعب، k = تكبير حول المركز. */
    private static Transformation slabTf(double w, double h, double d, double lift, double k) {
        Vector3f sc = new Vector3f((float) (w * k), (float) (h * k), (float) (d * k));
        Vector3f tr = new Vector3f(-sc.x / 2f, -sc.y / 2f, (float) (-d * k / 2.0 + lift));
        return new Transformation(tr, new AxisAngle4f(), sc, new AxisAngle4f());
    }

    private static Transformation scaleTf(float s) {
        return new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(s, s, s), new AxisAngle4f());
    }

    private static Component comp(String legacy) {
        return LEGACY.deserialize(legacy.replace('&', '§'));
    }

    private static String plain(String legacy) {
        return legacy.replaceAll("(?i)[&§]#[0-9a-f]{6}", "").replaceAll("(?i)[&§][0-9a-fk-orx]", "");
    }

    /** يصغّر النص لو عرضه التقريبي يتعدى maxW بلوك. */
    private static float fit(String text, double maxW, float base) {
        double width = plain(text).length() * 0.16 * base;
        return width <= maxW ? base : (float) (base * maxW / width);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private void play(Sound s, float vol, float pitch) {
        if (!plugin.getConfig().getBoolean("stats-panel.sounds", true)) return;
        if (plugin.getSettingsManager().isEnabled(player.getUniqueId(), SettingsManager.Setting.MUTE_SOUNDS)) return;
        player.playSound(player.getLocation(), s, SoundCategory.MASTER, vol, pitch);
    }
}
