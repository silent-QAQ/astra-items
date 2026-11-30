package dev.astra.items.storage;

import java.util.List;

/**
 * SQL 方言与建表语句。SQLite / MySQL 同构，字段类型按方言切换。
 * 物品名 item_key 全局唯一（aid 全局唯一，跨库共享同一模板）。
 */
public final class Schema {
    private Schema() {
    }

    public static List<String> statements(boolean mysql, String prefix) {
        String p = prefix;
        if (mysql) {
            return List.of(
                    "CREATE TABLE IF NOT EXISTS " + p + "meta (k VARCHAR(64) NOT NULL PRIMARY KEY, v VARCHAR(255) NOT NULL) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",
                    "CREATE TABLE IF NOT EXISTS " + p + "library (name VARCHAR(64) NOT NULL PRIMARY KEY, title VARCHAR(255) DEFAULT NULL, created_at BIGINT NOT NULL) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",
                    "CREATE TABLE IF NOT EXISTS " + p + "item (aid BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, item_key VARCHAR(128) NOT NULL, material VARCHAR(64) NOT NULL, display_name TEXT, lore MEDIUMTEXT, item_data LONGBLOB, amount INT NOT NULL DEFAULT 1, expire_at BIGINT NOT NULL DEFAULT 0, mm_item VARCHAR(128) DEFAULT NULL, skills MEDIUMTEXT, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL, UNIQUE KEY " + p + "item_key_uq (item_key)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",
                    "CREATE TABLE IF NOT EXISTS " + p + "library_item (library VARCHAR(64) NOT NULL, aid BIGINT NOT NULL, added_at BIGINT NOT NULL, PRIMARY KEY (library, aid), KEY " + p + "library_item_aid (aid)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4",
                    "CREATE TABLE IF NOT EXISTS " + p + "stat (aid BIGINT NOT NULL, metric VARCHAR(32) NOT NULL, count BIGINT NOT NULL DEFAULT 0, updated_at BIGINT NOT NULL, PRIMARY KEY (aid, metric)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4"
            );
        }
        return List.of(
                "CREATE TABLE IF NOT EXISTS " + p + "meta (k TEXT NOT NULL PRIMARY KEY, v TEXT NOT NULL)",
                "CREATE TABLE IF NOT EXISTS " + p + "library (name TEXT NOT NULL PRIMARY KEY, title TEXT, created_at INTEGER NOT NULL)",
                "CREATE TABLE IF NOT EXISTS " + p + "item (aid INTEGER PRIMARY KEY AUTOINCREMENT, item_key TEXT NOT NULL UNIQUE, material TEXT NOT NULL, display_name TEXT, lore TEXT, item_data BLOB, amount INTEGER NOT NULL DEFAULT 1, expire_at INTEGER NOT NULL DEFAULT 0, mm_item TEXT, skills TEXT, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)",
                "CREATE TABLE IF NOT EXISTS " + p + "library_item (library TEXT NOT NULL, aid INTEGER NOT NULL, added_at INTEGER NOT NULL, PRIMARY KEY (library, aid))",
                "CREATE INDEX IF NOT EXISTS " + p + "library_item_aid ON " + p + "library_item (aid)",
                "CREATE TABLE IF NOT EXISTS " + p + "stat (aid INTEGER NOT NULL, metric TEXT NOT NULL, count INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL, PRIMARY KEY (aid, metric))"
        );
    }

    /** 旧库升级：新增列的 ALTER 语句（执行失败可忽略，说明列已存在）。 */
    public static List<String> migrations(boolean mysql, String prefix) {
        String type = mysql ? "MEDIUMTEXT" : "TEXT";
        return List.of("ALTER TABLE " + prefix + "item ADD COLUMN skills " + type);
    }

    /** 表前缀只允许字母、数字、下划线，避免 SQL 注入。 */
    public static String sanitizePrefix(String raw) {
        if (raw == null || raw.isBlank()) {
            return "ait_";
        }
        String cleaned = raw.replaceAll("[^A-Za-z0-9_]", "");
        if (cleaned.isBlank()) {
            return "ait_";
        }
        return cleaned;
    }
}
