package xyz.stark.uhc;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.title.Title;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Bilingual text, MiniMessage helpers, sounds and item building. */
final class Text {
    static boolean arabic = true;

    private static final MiniMessage MM = MiniMessage.miniMessage();

    static String t(String ar, String en) {
        return arabic ? ar : en;
    }

    static Component mm(String s) {
        return MM.deserialize(s);
    }

    /** Parses s, inserting value as plain text wherever {@code <v>} appears. */
    static Component mm(String s, String value) {
        return MM.deserialize(s, Placeholder.unparsed("v", value));
    }

    static String escape(String s) {
        return MM.escapeTags(s);
    }

    static final String PREFIX = "<bold><gradient:#ffd452:#ff7a18>STARK UHC</gradient></bold> <dark_gray>»</dark_gray> <gray>";

    static void send(CommandSender to, String message) {
        to.sendMessage(mm(PREFIX + message));
    }

    static void title(Player p, String title, String subtitle, int stayMillis) {
        p.showTitle(Title.title(mm(title), mm(subtitle),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(stayMillis), Duration.ofMillis(400))));
    }

    static void sound(Player p, String key, float pitch) {
        p.playSound(Sound.sound(Key.key(key), Sound.Source.MASTER, 1f, pitch), Sound.Emitter.self());
    }

    static String clock(int seconds) {
        int s = Math.max(0, seconds);
        if (s >= 3600) {
            return String.format("%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60);
        }
        return String.format("%02d:%02d", s / 60, s % 60);
    }

    static ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        decorate(meta, name, lore);
        stack.setItemMeta(meta);
        return stack;
    }

    static void decorate(ItemMeta meta, String name, String... lore) {
        meta.displayName(mm(name).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        List<Component> lines = new ArrayList<>();
        for (String line : lore) {
            lines.add(mm("<gray>" + line).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        }
        meta.lore(lines);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
    }
}
