package dev.astra.items.hook;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * 读取 MythicMobs 怪物/掉落表配置，解析 AIT 引用：
 * <pre>
 * Equipment:
 * - ait:1001 HEAD
 * - ait:normal:king_sword CHEST
 * - KingsCrown HEAD   # 若该 MM 物品已导入为 AIT 模板，则替换为带 aid 的 AIT 物品
 * Drops:
 * - ait{id=1001;amount=1} 1-2 0.5
 * </pre>
 */
public final class MythicMobLinks {
    public record EquipRef(String slot, long aid) {
    }

    private final Map<String, List<EquipRef>> equipment = new LinkedHashMap<>();
    private final Map<String, List<String>> dropLines = new LinkedHashMap<>();
    private int mobCount;
    private int tableCount;

    public List<EquipRef> equipment(String mobId) {
        if (mobId == null) {
            return List.of();
        }
        return equipment.getOrDefault(mobId.toLowerCase(Locale.ROOT), List.of());
    }

    public Map<String, List<EquipRef>> equipment() {
        return Map.copyOf(equipment);
    }

    public Map<String, List<String>> dropLines() {
        return Map.copyOf(dropLines);
    }

    public int mobCount() {
        return mobCount;
    }

    public int tableCount() {
        return tableCount;
    }

    /**
     * @param mythicDir MythicMobs 数据目录
     * @param resolveAit ait 前缀后的 token（aid / 库:物品名 / 物品名）解析为 aid，失败返回 0
     * @param mmIndex   MM 物品内部名（小写） → AIT aid，用于穿搭替换
     */
    public void load(File mythicDir, Function<String, Long> resolveAit, Map<String, Long> mmIndex) {
        equipment.clear();
        dropLines.clear();
        mobCount = 0;
        tableCount = 0;
        File mobsDir = new File(mythicDir, "mobs");
        if (mobsDir.isDirectory()) {
            for (File file : ymlFiles(mobsDir)) {
                YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
                for (String mobId : yaml.getKeys(false)) {
                    ConfigurationSection section = yaml.getConfigurationSection(mobId);
                    if (section == null) {
                        continue;
                    }
                    mobCount++;
                    List<EquipRef> refs = parseEquipment(section.getStringList("Equipment"), resolveAit, mmIndex);
                    if (!refs.isEmpty()) {
                        equipment.put(mobId.toLowerCase(Locale.ROOT), refs);
                    }
                    List<String> aitDrops = parseAitDrops(section.getStringList("Drops"));
                    if (!aitDrops.isEmpty()) {
                        dropLines.put(mobId.toLowerCase(Locale.ROOT), aitDrops);
                    }
                }
            }
        }
        File tablesDir = new File(mythicDir, "droptables");
        if (tablesDir.isDirectory()) {
            for (File file : ymlFiles(tablesDir)) {
                YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
                for (String tableId : yaml.getKeys(false)) {
                    ConfigurationSection section = yaml.getConfigurationSection(tableId);
                    if (section == null) {
                        continue;
                    }
                    tableCount++;
                    List<String> aitDrops = parseAitDrops(section.getStringList("Drops"));
                    if (!aitDrops.isEmpty()) {
                        dropLines.put(tableId.toLowerCase(Locale.ROOT), aitDrops);
                    }
                }
            }
        }
    }

    private List<EquipRef> parseEquipment(List<String> lines, Function<String, Long> resolveAit,
                                          Map<String, Long> mmIndex) {
        List<EquipRef> refs = new ArrayList<>();
        for (String raw : lines) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String[] parts = raw.trim().split("\\s+");
            String itemToken = parts[0];
            String slot = parts.length > 1 ? normalizeSlot(parts[parts.length - 1]) : "HAND";
            if (slot == null) {
                slot = "HAND";
            }
            String lower = itemToken.toLowerCase(Locale.ROOT);
            long aid = 0L;
            if (lower.startsWith("ait:") || lower.startsWith("astraitems:") || lower.startsWith("ai:")) {
                int colon = itemToken.indexOf(':');
                aid = resolveAit.apply(itemToken.substring(colon + 1));
            } else if (mmIndex != null) {
                Long mapped = mmIndex.get(lower);
                if (mapped != null) {
                    aid = mapped;
                }
            }
            if (aid > 0L) {
                refs.add(new EquipRef(slot, aid));
            }
        }
        return refs;
    }

    private List<String> parseAitDrops(List<String> lines) {
        List<String> out = new ArrayList<>();
        for (String raw : lines) {
            if (raw == null) {
                continue;
            }
            String trimmed = raw.trim();
            if (trimmed.toLowerCase(Locale.ROOT).startsWith("ait")) {
                out.add(trimmed);
            }
        }
        return out;
    }

    private String normalizeSlot(String raw) {
        return switch (raw.toUpperCase(Locale.ROOT)) {
            case "HEAD", "HELMET", "HAT" -> "HEAD";
            case "CHEST", "CHESTPLATE", "BODY" -> "CHEST";
            case "LEGS", "LEGGINGS", "PANTS" -> "LEGS";
            case "FEET", "BOOTS", "SHOES" -> "FEET";
            case "HAND", "MAINHAND", "WEAPON" -> "HAND";
            case "OFFHAND", "OFF_HAND", "SHIELD" -> "OFFHAND";
            default -> null;
        };
    }

    private List<File> ymlFiles(File dir) {
        File[] files = dir.listFiles((d, name) -> name.toLowerCase(Locale.ROOT).endsWith(".yml"));
        return files == null ? List.of() : List.of(files);
    }
}
