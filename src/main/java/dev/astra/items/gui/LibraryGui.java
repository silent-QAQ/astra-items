package dev.astra.items.gui;

import dev.astra.items.AstraItems;
import dev.astra.items.model.AitItem;
import dev.astra.items.util.Colors;
import dev.astra.items.util.Pages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 物品库箱子 GUI（6x9 箱子，0~44 为库区，45/49/52/53 为功能按钮）。 */
public final class LibraryGui implements InventoryHolder {
    private final AstraItems plugin;
    private final GuiConfig config;
    private final String library;
    private final Player viewer;
    private final Inventory inventory;
    private int page;
    private int pages = 1;
    private int total;
    private List<AitItem> pageItems = new ArrayList<>();

    public LibraryGui(AstraItems plugin, GuiConfig config, String library, Player viewer, int page) {
        this.plugin = plugin;
        this.config = config;
        this.library = library;
        this.viewer = viewer;
        String title = config.title().replace("%library%", library);
        this.inventory = Bukkit.createInventory(this, 54, Colors.color(title));
        reload(page);
    }

    public void reload(int requestedPage) {
        long now = System.currentTimeMillis() / 1000L;
        List<AitItem> all = new ArrayList<>();
        for (AitItem item : plugin.items().items(library)) {
            if (!plugin.items().isExpired(item, now)) {
                all.add(item);
            }
        }
        total = all.size();
        int perPage = Math.max(1, Math.min(config.contentSlots().size(), plugin.config().perPage()));
        pages = Pages.pageCount(total, perPage);
        page = Pages.clampPage(requestedPage, total, perPage);
        pageItems = new ArrayList<>(Pages.slice(all, page, perPage));
        render();
    }

    public void reload() {
        reload(page);
    }

    public void render() {
        ItemStack air = new ItemStack(Material.AIR);
        for (int index = 0; index < inventory.getSize(); index++) {
            inventory.setItem(index, air);
        }
        List<Integer> content = config.contentSlots();
        for (int index = 0; index < pageItems.size() && index < content.size(); index++) {
            ItemStack stack = plugin.items().display(pageItems.get(index), viewer);
            if (stack != null) {
                inventory.setItem(content.get(index), stack);
            }
        }
        for (GuiSlot def : config.slots().values()) {
            if (!def.container()) {
                inventory.setItem(def.slot(), button(def));
            }
        }
    }

    private ItemStack button(GuiSlot def) {
        Material material = def.material() == null || def.material().isAir() ? Material.STONE : def.material();
        ItemStack stack = new ItemStack(material);
        int displayPage = page + 1;
        int maxPage = Math.max(1, pages);
        int amount = def.amount();
        if (config.prevSlot() >= 0 && def.slot() == config.prevSlot() && config.prevSlot() != config.nextSlot()) {
            amount = Math.max(1, displayPage - 1);
        } else if (config.nextSlot() >= 0 && def.slot() == config.nextSlot() && config.prevSlot() != config.nextSlot()) {
            amount = Math.min(maxPage, displayPage + 1);
        } else if (config.infoSlot() >= 0 && def.slot() == config.infoSlot()) {
            amount = displayPage;
        }
        stack.setAmount(Math.max(1, Math.min(64, amount)));
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            Map<String, String> placeholders = Map.of(
                    "library", library,
                    "page", Integer.toString(displayPage),
                    "pages", Integer.toString(maxPage),
                    "total", Integer.toString(total),
                    "prev", Integer.toString(Math.max(1, displayPage - 1)),
                    "next", Integer.toString(Math.min(maxPage, displayPage + 1))
            );
            if (def.name() != null && !def.name().isEmpty()) {
                meta.setDisplayName(Colors.color(Colors.fill(def.name(), placeholders)));
            }
            if (!def.lore().isEmpty()) {
                List<String> lore = new ArrayList<>(def.lore().size());
                for (String line : def.lore()) {
                    lore.add(Colors.color(Colors.fill(line, placeholders)));
                }
                meta.setLore(lore);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public AitItem itemAt(int slot) {
        int index = config.contentSlots().indexOf(slot);
        if (index < 0 || index >= pageItems.size()) {
            return null;
        }
        return pageItems.get(index);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public GuiConfig config() {
        return config;
    }

    public String library() {
        return library;
    }

    public Player viewer() {
        return viewer;
    }

    public int page() {
        return page;
    }

    public int pages() {
        return Math.max(1, pages);
    }

    public int total() {
        return total;
    }

    public List<AitItem> pageItems() {
        return List.copyOf(pageItems);
    }
}
