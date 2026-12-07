package xyz.stark.uhc;

import org.bukkit.Bukkit;
import org.bukkit.inventory.Inventory;

import java.util.ArrayList;
import java.util.List;

final class Team {
    final int number;
    final List<Participant> members = new ArrayList<>();
    private Inventory backpack;

    Team(int number) {
        this.number = number;
    }

    void add(Participant p) {
        members.add(p);
        p.team = this;
    }

    boolean alive() {
        return members.stream().anyMatch(m -> m.alive);
    }

    int kills() {
        return members.stream().mapToInt(m -> m.kills).sum();
    }

    String names() {
        return String.join(", ", members.stream().map(m -> m.name).toList());
    }

    Inventory backpack() {
        if (backpack == null) {
            backpack = Bukkit.createInventory(null, 27, Text.mm("<dark_gray>Team Backpack #" + number));
        }
        return backpack;
    }

    Inventory backpackIfAny() {
        return backpack;
    }
}
