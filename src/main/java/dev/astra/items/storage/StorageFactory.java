package dev.astra.items.storage;

import dev.astra.items.Config;
import org.bukkit.plugin.Plugin;

import java.io.File;

/** 根据 config.yml 创建存储实现（yaml / sqlite / mysql）。 */
public final class StorageFactory {
    private StorageFactory() {
    }

    public static final String YAML = "yaml";
    public static final String SQLITE = "sqlite";
    public static final String MYSQL = "mysql";

    /** 统一小写并回退到默认值 yaml。 */
    public static String normalize(String type) {
        if (type == null || type.isBlank()) {
            return YAML;
        }
        String cleaned = type.toLowerCase(java.util.Locale.ROOT).trim();
        return switch (cleaned) {
            case YAML, SQLITE, MYSQL -> cleaned;
            default -> YAML;
        };
    }

    public static File yamlFolder(Plugin plugin, Config config) {
        String folder = config.yamlFolder() == null || config.yamlFolder().isBlank()
                ? "libraries" : config.yamlFolder();
        return new File(plugin.getDataFolder(), folder);
    }

    public static File sqliteFile(Plugin plugin, Config config) {
        return new File(plugin.getDataFolder(), config.sqliteFile());
    }

    /** 目标后端是否“可能已有数据”（用于自动迁移探测，不建立连接）。 */
    public static boolean exists(Plugin plugin, Config config, String type) {
        String cleaned = normalize(type);
        return switch (cleaned) {
            case YAML -> new File(yamlFolder(plugin, config), "items.yml").isFile()
                    || new File(yamlFolder(plugin, config), "libraries.yml").isFile();
            case SQLITE -> sqliteFile(plugin, config).isFile();
            case MYSQL -> true; // 需要实际连接后才能判断
            default -> false;
        };
    }

    public static Storage create(Plugin plugin, Config config, String type) {
        String cleaned = normalize(type);
        return switch (cleaned) {
            case MYSQL -> {
                try {
                    Class.forName("com.mysql.cj.jdbc.Driver");
                } catch (ClassNotFoundException error) {
                    plugin.getLogger().warning("未找到 MySQL 驱动，若连接失败请检查 jar 内是否包含 com.mysql");
                }
                String url = "jdbc:mysql://" + config.mysqlHost() + ":" + config.mysqlPort() + "/"
                        + config.mysqlDatabase() + "?" + config.mysqlParameters();
                plugin.getLogger().info("使用 MySQL 存储: " + config.mysqlHost() + ":" + config.mysqlPort()
                        + "/" + config.mysqlDatabase());
                yield new JdbcStorage(plugin, true, url, config.mysqlUsername(), config.mysqlPassword(),
                        config.tablePrefix());
            }
            case SQLITE -> {
                try {
                    Class.forName("org.sqlite.JDBC");
                } catch (ClassNotFoundException error) {
                    plugin.getLogger().severe("未找到 SQLite 驱动，无法使用 sqlite 存储: " + error.getMessage());
                }
                File file = sqliteFile(plugin, config);
                plugin.getLogger().info("使用 SQLite 存储: " + file.getAbsolutePath());
                yield new JdbcStorage(plugin, false, "jdbc:sqlite:" + file.getAbsolutePath(), null, null,
                        config.tablePrefix());
            }
            default -> {
                File folder = yamlFolder(plugin, config);
                plugin.getLogger().info("使用 YAML 存储: " + folder.getAbsolutePath());
                yield new YamlStorage(plugin.getLogger(), folder);
            }
        };
    }

    /** 人类可读的后端说明，用于状态命令与日志。 */
    public static String describe(Plugin plugin, Config config, String type) {
        return switch (normalize(type)) {
            case SQLITE -> "sqlite（" + sqliteFile(plugin, config).getAbsolutePath() + "）";
            case MYSQL -> "mysql（" + config.mysqlHost() + ":" + config.mysqlPort() + "/"
                    + config.mysqlDatabase() + "）";
            default -> "yaml（" + yamlFolder(plugin, config).getAbsolutePath() + "）";
        };
    }
}
