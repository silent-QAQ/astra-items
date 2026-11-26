package dev.astra.items.storage;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;

/**
 * 记录“上一次实际使用的存储后端”，用于切换配置后自动迁移。
 * 文件：plugins/AstraItems/storage-state.yml
 */
public final class StorageState {
    private static final String FILE_NAME = "storage-state.yml";

    private final Plugin plugin;

    public StorageState(Plugin plugin) {
        this.plugin = plugin;
    }

    private File file() {
        return new File(plugin.getDataFolder(), FILE_NAME);
    }

    /** 上次使用的后端；从未记录时返回 null。 */
    public String readActive() {
        File file = file();
        if (!file.isFile()) {
            return null;
        }
        String value = YamlConfiguration.loadConfiguration(file).getString("active");
        return value == null || value.isBlank() ? null : StorageFactory.normalize(value);
    }

    public long readConvertedAt() {
        File file = file();
        if (!file.isFile()) {
            return 0L;
        }
        return YamlConfiguration.loadConfiguration(file).getLong("converted-at", 0L);
    }

    public void write(String active, boolean converted) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("active", StorageFactory.normalize(active));
        yaml.set("converted-at", converted ? System.currentTimeMillis() / 1000L : readConvertedAt());
        try {
            File file = file();
            if (!file.getParentFile().exists() && !file.getParentFile().mkdirs()) {
                plugin.getLogger().warning("无法创建插件数据目录: " + file.getParentFile().getAbsolutePath());
            }
            yaml.save(file);
        } catch (Exception error) {
            plugin.getLogger().warning("写入 storage-state.yml 失败: " + error);
        }
    }
}
