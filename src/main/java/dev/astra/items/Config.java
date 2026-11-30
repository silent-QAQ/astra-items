package dev.astra.items;

import org.bukkit.configuration.file.FileConfiguration;

/** config.yml 的强类型视图；reload 时重新构造。 */
public final class Config {
    private final boolean debug;
    private final String defaultLibrary;
    private final String databaseType;
    private final String tablePrefix;
    private final String sqliteFile;
    private final String yamlFolder;
    private final boolean convertEnabled;
    private final boolean convertOverwrite;
    private final String convertFrom;
    private final String mysqlHost;
    private final int mysqlPort;
    private final String mysqlDatabase;
    private final String mysqlUsername;
    private final String mysqlPassword;
    private final String mysqlParameters;
    private final int perPage;
    private final String guiTitle;
    private final boolean groupHintsVisible;
    private final long defaultExpireSeconds;
    private final long sweepIntervalTicks;
    private final boolean removeExpiredFromPlayers;
    private final boolean blockExpiredPickup;
    private final boolean ownerPickupOnly;
    private final boolean blockNonPlayerPickup;
    private final long pickupMessageCooldownMs;
    private final boolean mythicEnabled;
    private final boolean adoptMmItems;
    private final String mythicImportLibrary;
    private final String mythicOwnerMode;
    private final boolean wornDropEnabled;
    private final double wornDropChance;
    private final int wornDropMin;
    private final int wornDropMax;
    private final boolean mythicReloadDropTables;
    private final boolean skillsEnabled;
    private final boolean skillsDebug;
    private final boolean zeroVanillaAttack;
    private final boolean apiReadOnly;
    private final boolean backupEnabled;
    private final boolean backupOnStart;
    private final long backupIntervalMinutes;
    private final int backupKeep;
    private final boolean auditEnabled;
    private final String auditFile;
    private final boolean apiEnabled;
    private final String apiBind;
    private final int apiPort;
    private final String apiToken;
    private final boolean syncEnabled;
    private final long syncPollSeconds;
    private final boolean serialEnabled;
    private final boolean blockInvalidPickup;
    private final long scanIntervalMinutes;

    public Config(FileConfiguration file) {
        this.debug = file.getBoolean("debug", false);
        this.defaultLibrary = file.getString("default-library", "normal");
        this.databaseType = file.getString("database.type", "yaml");
        this.tablePrefix = file.getString("database.table-prefix", "ait_");
        this.sqliteFile = file.getString("database.sqlite.file", "data.sqlite");
        this.yamlFolder = file.getString("database.yaml.folder", "libraries");
        this.convertEnabled = file.getBoolean("database.convert.enabled", true);
        this.convertOverwrite = file.getBoolean("database.convert.overwrite", true);
        this.convertFrom = file.getString("database.convert.from", "auto");
        this.mysqlHost = file.getString("database.mysql.host", "127.0.0.1");
        this.mysqlPort = file.getInt("database.mysql.port", 3306);
        this.mysqlDatabase = file.getString("database.mysql.database", "minecraft");
        this.mysqlUsername = file.getString("database.mysql.username", "root");
        this.mysqlPassword = file.getString("database.mysql.password", "");
        this.mysqlParameters = file.getString("database.mysql.parameters",
                "useSSL=false&characterEncoding=utf8&serverTimezone=UTC&allowPublicKeyRetrieval=true");
        this.perPage = Math.max(1, Math.min(45, file.getInt("gui.per-page", 45)));
        this.guiTitle = file.getString("gui.title", "&8%library%");
        this.groupHintsVisible = file.getBoolean("lore.group-hints-visible", false);
        this.defaultExpireSeconds = Math.max(0L, file.getLong("expire.default-seconds", 0L));
        this.sweepIntervalTicks = Math.max(20L, file.getLong("expire.sweep-interval-ticks", 600L));
        this.removeExpiredFromPlayers = file.getBoolean("expire.remove-from-player", true);
        this.blockExpiredPickup = file.getBoolean("expire.block-expired-pickup", true);
        this.ownerPickupOnly = file.getBoolean("drop.owner-pickup-only", true);
        this.blockNonPlayerPickup = file.getBoolean("drop.block-non-player-pickup", true);
        this.pickupMessageCooldownMs = Math.max(0L, file.getLong("drop.pickup-message-cooldown-ms", 1500L));
        this.mythicEnabled = file.getBoolean("mythic.enabled", true);
        this.adoptMmItems = file.getBoolean("mythic.adopt-mm-items", true);
        this.mythicImportLibrary = file.getString("mythic.import-library", "mythic");
        this.mythicOwnerMode = file.getString("mythic.owner-mode", "killer");
        this.wornDropEnabled = file.getBoolean("mythic.worn-drop.enabled", true);
        this.wornDropChance = clamp(file.getDouble("mythic.worn-drop.chance", 0.25));
        this.wornDropMin = Math.max(1, file.getInt("mythic.worn-drop.min-amount", 1));
        this.wornDropMax = Math.max(this.wornDropMin, file.getInt("mythic.worn-drop.max-amount", 1));
        this.mythicReloadDropTables = file.getBoolean("mythic.reload-drop-tables-on-enable", true);
        this.skillsEnabled = file.getBoolean("skills.enabled", true);
        this.skillsDebug = file.getBoolean("skills.debug", false);
        this.zeroVanillaAttack = file.getBoolean("skills.zero-vanilla-attack", true);
        this.apiReadOnly = file.getBoolean("api.read-only", true);
        this.backupEnabled = file.getBoolean("backup.enabled", true);
        this.backupOnStart = file.getBoolean("backup.on-start", false);
        this.backupIntervalMinutes = Math.max(0L, file.getLong("backup.interval-minutes", 0L));
        this.backupKeep = Math.max(1, file.getInt("backup.keep", 10));
        this.auditEnabled = file.getBoolean("audit.enabled", true);
        this.auditFile = file.getString("audit.file", "audit.log");
        this.apiEnabled = file.getBoolean("api.enabled", false);
        this.apiBind = file.getString("api.bind", "127.0.0.1");
        this.apiPort = file.getInt("api.port", 8765);
        this.apiToken = file.getString("api.token", "");
        this.syncEnabled = file.getBoolean("sync.enabled", true);
        this.syncPollSeconds = Math.max(1L, file.getLong("sync.poll-seconds", 5L));
        this.serialEnabled = file.getBoolean("security.serial", true);
        this.blockInvalidPickup = file.getBoolean("security.block-invalid-pickup", false);
        this.scanIntervalMinutes = Math.max(0L, file.getLong("security.scan-interval-minutes", 0L));
    }

    private static double clamp(double value) {
        if (value < 0.0) {
            return 0.0;
        }
        return Math.min(1.0, value);
    }

    public boolean debug() {
        return debug;
    }

    public String defaultLibrary() {
        return defaultLibrary;
    }

    public String databaseType() {
        return databaseType;
    }

    public String tablePrefix() {
        return tablePrefix;
    }

    public String yamlFolder() {
        return yamlFolder;
    }

    public boolean convertEnabled() {
        return convertEnabled;
    }

    public boolean convertOverwrite() {
        return convertOverwrite;
    }

    public String convertFrom() {
        return convertFrom;
    }

    public String sqliteFile() {
        return sqliteFile;
    }

    public String mysqlHost() {
        return mysqlHost;
    }

    public int mysqlPort() {
        return mysqlPort;
    }

    public String mysqlDatabase() {
        return mysqlDatabase;
    }

    public String mysqlUsername() {
        return mysqlUsername;
    }

    public String mysqlPassword() {
        return mysqlPassword;
    }

    public String mysqlParameters() {
        return mysqlParameters;
    }

    public int perPage() {
        return perPage;
    }

    public boolean groupHintsVisible() {
        return groupHintsVisible;
    }

    public boolean skillsEnabled() {
        return skillsEnabled;
    }

    public boolean skillsDebug() {
        return skillsDebug;
    }

    public boolean zeroVanillaAttack() {
        return zeroVanillaAttack;
    }

    public boolean apiReadOnly() {
        return apiReadOnly;
    }

    public boolean backupEnabled() {
        return backupEnabled;
    }

    public boolean backupOnStart() {
        return backupOnStart;
    }

    public long backupIntervalMinutes() {
        return backupIntervalMinutes;
    }

    public int backupKeep() {
        return backupKeep;
    }

    public boolean auditEnabled() {
        return auditEnabled;
    }

    public String auditFile() {
        return auditFile;
    }

    public boolean apiEnabled() {
        return apiEnabled;
    }

    public String apiBind() {
        return apiBind;
    }

    public int apiPort() {
        return apiPort;
    }

    public String apiToken() {
        return apiToken;
    }

    public boolean syncEnabled() {
        return syncEnabled;
    }

    public long syncPollSeconds() {
        return syncPollSeconds;
    }

    public boolean serialEnabled() {
        return serialEnabled;
    }

    public boolean blockInvalidPickup() {
        return blockInvalidPickup;
    }

    public long scanIntervalMinutes() {
        return scanIntervalMinutes;
    }

    public String guiTitle() {
        return guiTitle;
    }

    public long defaultExpireSeconds() {
        return defaultExpireSeconds;
    }

    public long sweepIntervalTicks() {
        return sweepIntervalTicks;
    }

    public boolean removeExpiredFromPlayers() {
        return removeExpiredFromPlayers;
    }

    public boolean blockExpiredPickup() {
        return blockExpiredPickup;
    }

    public boolean ownerPickupOnly() {
        return ownerPickupOnly;
    }

    public boolean blockNonPlayerPickup() {
        return blockNonPlayerPickup;
    }

    public long pickupMessageCooldownMs() {
        return pickupMessageCooldownMs;
    }

    public boolean mythicEnabled() {
        return mythicEnabled;
    }

    public boolean adoptMmItems() {
        return adoptMmItems;
    }

    public String mythicImportLibrary() {
        return mythicImportLibrary;
    }

    public String mythicOwnerMode() {
        return mythicOwnerMode;
    }

    public boolean wornDropEnabled() {
        return wornDropEnabled;
    }

    public double wornDropChance() {
        return wornDropChance;
    }

    public int wornDropMin() {
        return wornDropMin;
    }

    public int wornDropMax() {
        return wornDropMax;
    }

    public boolean mythicReloadDropTables() {
        return mythicReloadDropTables;
    }
}
