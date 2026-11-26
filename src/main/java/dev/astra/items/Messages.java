package dev.astra.items;

import dev.astra.items.util.Colors;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/** messages.yml 读取与发送。 */
public final class Messages {
    private final Plugin plugin;
    /** 读取频繁且可能被 /ait reload 替换，使用不可变快照避免并发读到半成品。 */
    private volatile Map<String, String> values = Map.of();

    public Messages(Plugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        Map<String, String> loaded = new LinkedHashMap<>();
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        FileConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (String key : yaml.getKeys(true)) {
            if (yaml.isString(key)) {
                loaded.put(key, yaml.getString(key));
            }
        }
        mergeDefaults(loaded);
        values = Map.copyOf(loaded);
    }

    /** 用 jar 内置 messages.yml 补齐用户文件缺失的键（升级后新增提示不会显示成原始 key）。 */
    private void mergeDefaults(Map<String, String> loaded) {
        try (java.io.InputStream stream = plugin.getResource("messages.yml")) {
            if (stream == null) {
                return;
            }
            YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8));
            int added = 0;
            for (String key : defaults.getKeys(true)) {
                if (defaults.isString(key) && !loaded.containsKey(key)) {
                    loaded.put(key, defaults.getString(key));
                    added++;
                }
            }
            if (added > 0) {
                plugin.getLogger().info("messages.yml 已自动补齐 " + added + " 个新增提示键（仅内存生效，可按需同步到文件）");
            }
        } catch (Exception error) {
            plugin.getLogger().warning("读取内置 messages.yml 默认值失败: " + error);
        }
    }

    public String raw(String key) {
        return values.getOrDefault(key, key);
    }

    public String format(String key, Map<String, String> placeholders) {
        String text = raw(key);
        Map<String, String> merged = new LinkedHashMap<>();
        merged.put("prefix", raw("prefix"));
        if (placeholders != null) {
            merged.putAll(placeholders);
        }
        return Colors.color(Colors.fill(text, merged));
    }

    public void send(CommandSender sender, String key, Map<String, String> placeholders) {
        if (sender == null) {
            return;
        }
        String text = format(key, placeholders);
        if (!text.isEmpty()) {
            sender.sendMessage(text);
        }
    }

    public void send(CommandSender sender, String key) {
        send(sender, key, Map.of());
    }
}
