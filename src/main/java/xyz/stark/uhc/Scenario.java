package xyz.stark.uhc;

import org.bukkit.Material;

enum Scenario {
    CUTCLEAN("CutClean", Material.IRON_INGOT, "المعادن واللحم تنزل مطبوخة جاهزة", "Ores and food drop already smelted"),
    HASTEY_BOYS("Hastey Boys", Material.GOLDEN_PICKAXE, "الأدوات المصنوعة تأتي بسرعة III", "Crafted tools get Efficiency III"),
    TIMBER("Timber", Material.OAK_LOG, "كسر جذع واحد يسقط الشجرة كلها", "Breaking one log fells the tree"),
    FIRELESS("Fireless", Material.MAGMA_CREAM, "لا ضرر من النار أو اللافا", "No fire or lava damage"),
    NO_FALL("No Fall", Material.FEATHER, "لا ضرر من السقوط", "No fall damage"),
    BLOOD_DIAMONDS("Blood Diamonds", Material.REDSTONE, "كل ألماسة تكلفك نصف قلب", "Each diamond ore costs half a heart"),
    DIAMOND_LIMIT("Diamond Limit", Material.DIAMOND, "حد أقصى لخامات الألماس", "Limited diamond ore per player"),
    DOUBLE_ORES("Double Ores", Material.RAW_GOLD, "المعادن مضاعفة", "Ore drops are doubled"),
    TIMEBOMB("Timebomb", Material.TNT, "أغراض الميت في صندوق ينفجر بعد 30 ثانية", "Loot goes in a chest that explodes after 30s"),
    LUCKY_LEAVES("Lucky Leaves", Material.APPLE, "فرصة تفاح أعلى من أوراق الشجر", "Leaves drop far more apples"),
    NO_CLEAN("No Clean", Material.SHIELD, "حماية 20 ثانية بعد كل قتلة", "20s protection after a kill"),
    SWITCHEROO("Switcheroo", Material.ARROW, "إصابة السهم تبدل مكانك مع الخصم", "Arrow hits swap positions"),
    BACKPACK("Backpack", Material.CHEST, "حقيبة مشتركة للفريق /bp", "Shared team backpack /bp");

    final String title;
    final Material icon;
    private final String ar;
    private final String en;

    Scenario(String title, Material icon, String ar, String en) {
        this.title = title;
        this.icon = icon;
        this.ar = ar;
        this.en = en;
    }

    /** Its name in scenarios.yml, e.g. HASTEY_BOYS -> hastey-boys. */
    String key() {
        return name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
    }

    String description() {
        return Text.t(ar, en);
    }
}
