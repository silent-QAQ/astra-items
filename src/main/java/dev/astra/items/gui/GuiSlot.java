package dev.astra.items.gui;

import org.bukkit.Material;

import java.util.List;

/** gui.yml 中的单个槽位定义。 */
public record GuiSlot(int slot, Material material, int amount, String name, List<String> lore,
                      boolean container, boolean allowPut, boolean replaceDisplay, String note) {
    public GuiSlot {
        lore = lore == null ? List.of() : List.copyOf(lore);
    }
}
