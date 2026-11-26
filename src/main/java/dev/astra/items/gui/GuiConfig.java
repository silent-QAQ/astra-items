package dev.astra.items.gui;

import dev.astra.items.AstraItems;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * gui.yml 读取。字段与需求一致：界面标题 / 布局类型 / 动态槽组 / 槽位（container:N）。
 * 未知字段忽略，便于后续扩展。
 */
public final class GuiConfig {
    private final String title;
    private final Map<Integer, GuiSlot> slots;
    private final List<Integer> contentSlots;
    private final int clearSlot;
    private final int prevSlot;
    private final int infoSlot;
    private final int nextSlot;

    private GuiConfig(String title, Map<Integer, GuiSlot> slots) {
        this.title = title;
        Map<Integer, GuiSlot> sorted = new LinkedHashMap<>();
        slots.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> sorted.put(entry.getKey(), entry.getValue()));
        this.slots = sorted;
        List<Integer> containers = new ArrayList<>();
        for (GuiSlot slot : sorted.values()) {
            if (slot.container()) {
                containers.add(slot.slot());
            }
        }
        containers.sort(Comparator.naturalOrder());
        this.contentSlots = List.copyOf(containers);
        this.clearSlot = pickButtonSlot(52, 45, 53);
        this.prevSlot = isButton(45) ? 45 : firstButton(-1);
        this.nextSlot = isButton(53) ? 53 : firstButton(+1);
        this.infoSlot = isButton(49) ? 49 : -1;
    }

    private boolean isButton(int slot) {
        GuiSlot def = slots.get(slot);
        return def != null && !def.container();
    }

    private int pickButtonSlot(int preferred, int a, int b) {
        if (isButton(preferred)) {
            return preferred;
        }
        return isButton(a) ? a : (isButton(b) ? b : -1);
    }

    private int firstButton(int direction) {
        List<Integer> buttons = new ArrayList<>();
        for (GuiSlot def : slots.values()) {
            if (!def.container()) {
                buttons.add(def.slot());
            }
        }
        if (buttons.isEmpty()) {
            return -1;
        }
        buttons.sort(Comparator.naturalOrder());
        return direction < 0 ? buttons.get(0) : buttons.get(buttons.size() - 1);
    }

    public static GuiConfig load(Plugin plugin) {
        return load(plugin, "&8%library%");
    }

    /** @param fallbackTitle config.yml 的 gui.title，仅在 gui.yml 未写 界面标题 时生效 */
    public static GuiConfig load(Plugin plugin, String fallbackTitle) {
        File file = new File(plugin.getDataFolder(), "gui.yml");
        if (!file.exists()) {
            plugin.saveResource("gui.yml", false);
        }
        FileConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        String title = yaml.getString("界面标题", fallbackTitle == null || fallbackTitle.isBlank()
                ? "&8%library%" : fallbackTitle);
        Map<Integer, GuiSlot> slots = new LinkedHashMap<>();
        ConfigurationSection section = yaml.getConfigurationSection("槽位");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                int slot = parseSlot(key);
                if (slot < 0 || slot > 53) {
                    plugin.getLogger().warning("gui.yml 槽位下标非法，已忽略: " + key);
                    continue;
                }
                ConfigurationSection entry = section.getConfigurationSection(key);
                if (entry == null) {
                    continue;
                }
                Material material = match(entry.getString("材质", "AIR"));
                int amount = clamp(entry.getInt("数量", 1));
                String name = entry.getString("名称", "");
                List<String> lore = entry.getStringList("描述");
                boolean container = entry.getBoolean("容器槽", false);
                boolean allowPut = entry.getBoolean("允许玩家放入", container);
                boolean replaceDisplay = entry.getBoolean("放入后替换展示物品", container);
                String note = entry.getString("开发备注", "");
                slots.put(slot, new GuiSlot(slot, material, amount, name, lore, container, allowPut, replaceDisplay, note));
            }
        }
        if (slots.isEmpty()) {
            plugin.getLogger().warning("gui.yml 未读到任何槽位，使用内置默认布局");
            slots.putAll(defaults());
        }
        if (slots.values().stream().noneMatch(GuiSlot::container)) {
            for (int slot = 0; slot < 45; slot++) {
                slots.put(slot, new GuiSlot(slot, Material.AIR, 1, "", List.of(), true, true, true, ""));
            }
        }
        return new GuiConfig(title, slots);
    }

    public static Map<Integer, GuiSlot> defaults() {
        Map<Integer, GuiSlot> slots = new LinkedHashMap<>();
        for (int slot = 0; slot < 45; slot++) {
            slots.put(slot, new GuiSlot(slot, Material.AIR, 1, "", List.of(), true, true, true, ""));
        }
        slots.put(45, new GuiSlot(45, Material.ARROW, 1, "上一页", List.of("&7当前第 &e%page%&7/&e%pages% &7页"), false, false, false, "数量为上一页页码"));
        slots.put(49, new GuiSlot(49, Material.IRON_CHESTPLATE, 1, "&f%library%",
                List.of("&7当前页码：&e%page%&7/&e%pages%", "&7物品总数：&e%total%"), false, false, false, "数量为当前页码"));
        slots.put(52, new GuiSlot(52, Material.GLASS_BOTTLE, 1, "清空",
                List.of("&7连续点击 3 次清空本页模板"), false, false, false, "清空此页仓库，需要连续点3下"));
        slots.put(53, new GuiSlot(53, Material.ARROW, 2, "下一页", List.of("&7当前第 &e%page%&7/&e%pages% &7页"), false, false, false, "数量为下一页页码"));
        return slots;
    }

    private static int parseSlot(String key) {
        String text = key;
        int colon = key.indexOf(':');
        if (colon >= 0) {
            text = key.substring(colon + 1);
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    private static Material match(String text) {
        if (text == null || text.isBlank()) {
            return Material.AIR;
        }
        String value = text.trim();
        if (value.contains(":")) {
            value = value.substring(value.indexOf(':') + 1);
        }
        Material material = Material.matchMaterial(value);
        return material == null ? Material.AIR : material;
    }

    private static int clamp(int amount) {
        return Math.max(1, Math.min(64, amount));
    }

    public String title() {
        return title;
    }

    public GuiSlot slot(int slot) {
        return slots.get(slot);
    }

    public List<Integer> contentSlots() {
        return contentSlots;
    }

    public int clearSlot() {
        return clearSlot;
    }

    public int prevSlot() {
        return prevSlot;
    }

    public int infoSlot() {
        return infoSlot;
    }

    public int nextSlot() {
        return nextSlot;
    }

    public Map<Integer, GuiSlot> slots() {
        return slots;
    }
}
