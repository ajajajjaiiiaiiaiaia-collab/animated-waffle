package xyz.stark.kits;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.function.Supplier;

/** Definition of one kit. Add new kits in StarkKits#registerKits(). */
public record Kit(
        String id,
        String name,
        NamedTextColor color,
        Material icon,
        int slot,
        long cooldownSeconds,
        String permission,
        List<String> description,
        Supplier<List<ItemStack>> items) {
}
