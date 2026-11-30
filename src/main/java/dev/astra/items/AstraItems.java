package dev.astra.items;

import dev.astra.items.api.ApiFacade;
import dev.astra.items.api.AstraItemsApi;
import dev.astra.items.api.AstraItemsApiProvider;
import dev.astra.items.api.event.AitItemEvent;
import dev.astra.items.api.event.AitSystemEvent;
import dev.astra.items.command.AitCommand;
import dev.astra.items.drop.DropService;
import dev.astra.items.drop.ExpiryService;
import dev.astra.items.drop.PickupListener;
import dev.astra.items.gui.GuiConfig;
import dev.astra.items.gui.GuiService;
import dev.astra.items.hook.LegendCoreHook;
import dev.astra.items.hook.HttpApi;
import dev.astra.items.hook.MythicHook;
import dev.astra.items.security.SecurityScanner;
import dev.astra.items.service.AuditService;
import dev.astra.items.service.BackupService;
import dev.astra.items.sync.SyncService;
import org.bukkit.Bukkit;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import dev.astra.items.hook.PapiHook;
import dev.astra.items.item.ItemService;
import dev.astra.items.model.ItemTag;
import dev.astra.items.platform.Schedulers;
import dev.astra.items.storage.Storage;
import dev.astra.items.storage.StorageConverter;
import dev.astra.items.storage.StorageFactory;
import dev.astra.items.storage.StorageState;
import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** AstraItems 插件入口：装配存储、物品服务、GUI、掉落、有效期与外部联动。 */
public final class AstraItems extends JavaPlugin {
    private volatile Config config;
    private Messages messages;
    private Schedulers schedulers;
    private Storage storage;
    private String storageType;
    private ItemService items;
    private volatile GuiConfig guiConfig;
    private GuiService gui;
    private DropService drops;
    private ExpiryService expiry;
    private PapiHook papiPrimary;
    private PapiHook papiAlternate;
    private LegendCoreHook legendCore;
    private MythicHook mythic;
    private AuditService audit;
    private BackupService backup;
    private HttpApi httpApi;
    private SyncService sync;
    private SecurityScanner scanner;
    private String secret = "";
    private final java.util.concurrent.atomic.AtomicLong lastLocalWrite =
            new java.util.concurrent.atomic.AtomicLong(0L);
    private AstraItemsApi apiFacade;
    private dev.astra.items.skill.SkillService skills;
    private boolean papiAvailable;
    private boolean closing;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        saveIfMissing("messages.yml");
        saveIfMissing("gui.yml");
        config = new Config(getConfig());
        messages = new Messages(this);
        messages.load();
        ItemTag.init(this);
        secret = loadSecret();
        schedulers = new Schedulers(this);
        storageType = StorageFactory.normalize(config.databaseType());
        storage = StorageFactory.create(this, config, storageType);
        items = new ItemService(this, storage);
        guiConfig = GuiConfig.load(this, config.guiTitle());
        gui = new GuiService(this, guiConfig);
        drops = new DropService(this);
        skills = new dev.astra.items.skill.SkillService(this);
        mythic = new MythicHook(this);
        audit = new AuditService(this, getDataFolder(), config.auditEnabled(), config.auditFile());
        backup = new BackupService(this, getDataFolder(), config.backupKeep());
        scanner = new SecurityScanner(this);

        registerCommand();
        apiFacade = new ApiFacade(this);
        AstraItemsApiProvider.register(apiFacade);
        Bukkit.getServicesManager().register(AstraItemsApi.class, apiFacade, this,
                org.bukkit.plugin.ServicePriority.Normal);
        Bukkit.getPluginManager().registerEvents(gui, this);
        Bukkit.getPluginManager().registerEvents(new PickupListener(this), this);
        if (config.skillsEnabled()) {
            Bukkit.getPluginManager().registerEvents(new dev.astra.items.skill.SkillListener(this), this);
        }

        papiAvailable = Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null;
        if (!papiAvailable) {
            getLogger().info("未检测到 PlaceholderAPI，PAPI 变量不可用");
        } else {
            registerPlaceholders();
        }
        mythic.probe();
        registerLegendCore();

        getLogger().info("正在初始化数据库与物品缓存...");
        storage.init()
                .thenCompose(unused -> migrateStorageIfNeeded())
                .thenCompose(unused -> items.loadAll())
                .thenCompose(unused -> items.ensureDefaultLibrary())
                .thenRun(() -> schedulers.global(this::afterLoad))
                .exceptionally(error -> {
                    getLogger().severe("AstraItems 初始化失败: " + error);
                    error.printStackTrace();
                    return null;
                });
    }

    private void afterLoad() {
        if (closing) {
            return;
        }
        expiry = new ExpiryService(this);
        expiry.start();
        if (skills != null && config.skillsEnabled()) {
            skills.start();
        }
        if (mythic != null) {
            mythic.start();
        }
        startIntegrations();
        if (audit != null) {
            audit.log("Server", "enable", "-", "storage=" + storageType + " libraries=" + items.libraries().size());
        }
        if (backup != null && config.backupOnStart()) {
            backup.snapshot("start").thenAccept(path ->
                    getLogger().info("启动备份完成：" + path.getFileName()))
                    .exceptionally(error -> {
                        getLogger().warning("启动备份失败：" + error.getMessage());
                        return null;
                    });
        }
        if (backup != null && config.backupIntervalMinutes() > 0L) {
            long ticks = config.backupIntervalMinutes() * 60L * 20L;
            schedulers.globalTimer(() -> backup.snapshot("auto").thenAccept(path ->
                    getLogger().info("定时备份完成：" + path.getFileName()))
                    .exceptionally(error -> {
                        getLogger().warning("定时备份失败：" + error.getMessage());
                        return null;
                    }), ticks, ticks);
        }
        if (scanner != null && config.scanIntervalMinutes() > 0L) {
            long ticks = config.scanIntervalMinutes() * 60L * 20L;
            schedulers.globalTimer(() -> schedulers.async(() -> {
                List<String> issues = scanner.scan(new ArrayList<>(Bukkit.getOnlinePlayers()));
                for (String issue : issues) {
                    getLogger().warning("[防复制] " + issue);
                    if (audit != null) {
                        audit.log("Scanner", "verify", "-", issue);
                    }
                }
            }), ticks, ticks);
        }
        getLogger().info("AstraItems 已启用（Folia=" + schedulers.isFolia() + "，库=" + items.libraries().size() + "）");
    }

    @Override
    public void onDisable() {
        closing = true;
        AstraItemsApiProvider.unregister();
        try {
            Bukkit.getServicesManager().unregisterAll(this);
        } catch (RuntimeException ignored) {
            // 服务注销失败不影响停用
        }
        if (httpApi != null) {
            httpApi.close();
        }
        if (sync != null) {
            sync.close();
        }
        if (audit != null) {
            audit.log("Server", "disable", "-", "插件停用");
            audit.close();
        }
        if (expiry != null) {
            expiry.stop();
        }
        if (skills != null) {
            skills.stop();
        }
        if (mythic != null) {
            mythic.disable();
        }
        unregisterPlaceholders();
        if (legendCore != null) {
            legendCore.unregister();
        }
        if (schedulers != null) {
            schedulers.cancelAll();
        }
        if (storage != null) {
            storage.close();
        }
    }

    private void registerCommand() {
        PluginCommand command = getCommand("ait");
        if (command == null) {
            getLogger().severe("plugin.yml 缺少 ait 指令定义，指令不可用");
            return;
        }
        AitCommand executor = new AitCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    private void registerPlaceholders() {
        if (!papiAvailable) {
            return;
        }
        try {
            papiPrimary = new PapiHook(this, "astraitems");
            papiPrimary.register();
            papiAlternate = new PapiHook(this, "ait");
            papiAlternate.register();
            getLogger().info("已注册 PlaceholderAPI 变量（%astraitems_...% / %ait_...%）");
        } catch (Throwable error) {
            getLogger().warning("注册 PlaceholderAPI 变量失败: " + error);
        }
    }

    private void unregisterPlaceholders() {
        for (PapiHook hook : new PapiHook[]{papiPrimary, papiAlternate}) {
            if (hook == null) {
                continue;
            }
            try {
                hook.unregister();
            } catch (Throwable ignored) {
                // PAPI 可能已先于本插件停用
            }
        }
    }

    private void registerLegendCore() {
        if (Bukkit.getPluginManager().getPlugin("LegendCore") == null) {
            return;
        }
        try {
            legendCore = new LegendCoreHook(this);
            legendCore.register();
        } catch (Throwable error) {
            getLogger().warning("传奇系统联动初始化失败: " + error);
        }
    }

    /**
     * 切换 database.type 后自动迁移数据：
     * 1) storage-state.yml 记录了上次使用的后端，与当前配置不一致时，从上次后端迁移到当前后端；
     * 2) 首次升级（无记录）时探测 yaml / sqlite 中已有数据的后端并迁移；
     * 3) database.convert.from 可指定固定来源（yaml/sqlite/mysql/none）。
     * 迁移使用显式 aid 写入，保证 NBT 中的 aid 身份在切换后仍然有效。
     */
    private CompletableFuture<Void> migrateStorageIfNeeded() {
        StorageState state = new StorageState(this);
        String target = storageType;
        if (!config.convertEnabled()) {
            state.write(target, false);
            return CompletableFuture.completedFuture(null);
        }
        String active = state.readActive();
        String from = config.convertFrom() == null ? "auto" : config.convertFrom().toLowerCase(Locale.ROOT).trim();
        return CompletableFuture.supplyAsync(() -> {
            if (active != null && !active.equals(target)) {
                Boolean converted = convert(active, target);
                if (converted != null) {
                    state.write(target, converted);
                }
                return null;
            }
            if (active != null) {
                state.write(target, false);
                return null;
            }
            if ("none".equals(from)) {
                state.write(target, false);
                return null;
            }
            if (!"auto".equals(from)) {
                Boolean converted = convert(from, target);
                if (converted != null) {
                    state.write(target, converted);
                }
                return null;
            }
            for (String candidate : List.of(StorageFactory.YAML, StorageFactory.SQLITE)) {
                if (candidate.equals(target) || !StorageFactory.exists(this, config, candidate)) {
                    continue;
                }
                Boolean converted = convert(candidate, target);
                if (converted == null) {
                    // 迁移出错：不写入状态文件，下次启动重试
                    return null;
                }
                if (converted) {
                    state.write(target, true);
                    return null;
                }
            }
            state.write(target, false);
            return null;
        });
    }

    /**
     * 从 sourceType 迁移到当前 storage。
     *
     * @return true 表示已复制数据；false 表示无需迁移（来源为空/已跳过）；null 表示迁移失败（保留状态以便重试）
     */
    private Boolean convert(String sourceType, String target) {
        String source = StorageFactory.normalize(sourceType);
        if (source.equals(target) || !StorageFactory.exists(this, config, source)) {
            return false;
        }
        Storage origin = StorageFactory.create(this, config, source);
        try {
            origin.init().join();
            long sourceItems = origin.countAll().join();
            int sourceLibraries = origin.libraries().join().size();
            if (sourceItems == 0 && sourceLibraries == 0) {
                getLogger().info("存储切换：来源 " + source + " 没有数据，跳过迁移");
                return false;
            }
            boolean targetHasData = storage.countAll().join() > 0 || !storage.libraries().join().isEmpty();
            if (targetHasData && !config.convertOverwrite()) {
                getLogger().warning("存储切换：目标 " + target + " 已有数据且 database.convert.overwrite=false，已跳过迁移；"
                        + "如需覆盖请将该项设为 true");
                return false;
            }
            if (targetHasData) {
                getLogger().info("存储切换：目标 " + target + " 已有数据，按配置执行覆盖迁移");
                storage.wipe().join();
            }
            getLogger().info("存储切换：开始从 " + source + " 迁移到 " + target + " ...");
            StorageConverter.Result result = StorageConverter.copy(origin, storage, getLogger()::info).join();
            getLogger().info("存储切换完成：库 " + result.libraries() + " 个、模板 " + result.items()
                    + " 个、成员关系 " + result.memberships() + " 条（" + source + " → " + target + "）");
            return true;
        } catch (Exception error) {
            getLogger().severe("存储切换失败（" + source + " → " + target + "）：" + error);
            return null;
        } finally {
            origin.close();
        }
    }

    /** 当前生效的存储后端（yaml/sqlite/mysql）。 */
    public String storageType() {
        return storageType;
    }

    /** /ait reload：重载配置、提示、GUI、MM 缓存与物品数据（数据库连接需重启生效）。 */
    public CompletableFuture<Void> reloadEverything() {
        reloadConfig();
        config = new Config(getConfig());
        messages.load();
        if (!StorageFactory.normalize(config.databaseType()).equals(storageType)) {
            getLogger().warning("database.type 已改为 " + config.databaseType() + "，重启后才会切换存储并自动迁移数据");
        }
        GuiConfig reloaded = GuiConfig.load(this, config.guiTitle());
        gui.setConfig(reloaded);
        guiConfig = reloaded;
        // 重新初始化存储：yaml 会重新读取文件（支持手工编辑后用 /ait reload 生效），sqlite/mysql 仅幂等建表
        return storage.init()
                .thenCompose(unused -> items.loadAll())
                .thenCompose(unused -> items.ensureDefaultLibrary())
                .thenRun(() -> {
            if (mythic != null) {
                mythic.scan();
            }
            if (backup != null) {
                backup.updateKeep(config.backupKeep());
            }
            startIntegrations();
        });
    }

    /** 启动/重启多服同步与 HTTP API（配置变化后由 /ait reload 调用）。 */
    private void startIntegrations() {
        if (sync != null) {
            sync.close();
        }
        sync = new SyncService(this, storageType, config.syncEnabled(), config.syncPollSeconds());
        sync.start();
        if (httpApi != null) {
            httpApi.close();
        }
        httpApi = new HttpApi(this, config.apiBind(), config.apiPort(), config.apiToken(), config.apiReadOnly());
        if (config.apiEnabled()) {
            try {
                httpApi.start();
            } catch (Exception error) {
                getLogger().warning("HTTP API 启动失败：" + error.getMessage());
            }
        }
    }

    private String loadSecret() {
        File file = new File(getDataFolder(), "secret.key");
        try {
            if (file.isFile()) {
                String text = java.nio.file.Files.readString(file.toPath(), java.nio.charset.StandardCharsets.UTF_8).trim();
                if (!text.isBlank()) {
                    return text;
                }
            }
            String generated = (java.util.UUID.randomUUID() + "-" + java.util.UUID.randomUUID())
                    .replace("-", "");
            java.nio.file.Files.writeString(file.toPath(), generated,
                    java.nio.charset.StandardCharsets.UTF_8);
            return generated;
        } catch (java.io.IOException error) {
            getLogger().warning("读取 secret.key 失败，指纹校验将使用临时密钥：" + error.getMessage());
            return java.util.UUID.randomUUID().toString();
        }
    }

    /** 外部（共享 YAML / 其它服务器）改动后刷新缓存。 */
    public void reloadItemsFromStorage(String reason) {
        storage.init()
                .thenCompose(unused -> items.loadAll())
                .thenRun(() -> schedulers.global(() ->
                        getLogger().info("已按外部变动刷新缓存（" + reason + "）："
                                + items.libraries().size() + " 个库、" + items.allItems().size() + " 个模板")))
                .exceptionally(error -> {
                    getLogger().warning("刷新缓存失败：" + error.getMessage());
                    return null;
                });
    }

    private void saveIfMissing(String resource) {
        File file = new File(getDataFolder(), resource);
        if (!file.exists()) {
            saveResource(resource, false);
        }
    }

    public String applyPapi(Player player, String text) {
        if (!papiAvailable || player == null || text == null || text.isEmpty()) {
            return text;
        }
        try {
            return PlaceholderAPI.setPlaceholders(player, text);
        } catch (Throwable error) {
            return text;
        }
    }

    public Config config() {
        return config;
    }

    public Messages messages() {
        return messages;
    }

    public Schedulers schedulers() {
        return schedulers;
    }

    public Storage storage() {
        return storage;
    }

    public ItemService items() {
        return items;
    }

    public GuiConfig guiConfig() {
        return guiConfig;
    }

    public GuiService gui() {
        return gui;
    }

    public DropService drops() {
        return drops;
    }

    public ExpiryService expiry() {
        return expiry;
    }

    public MythicHook mythic() {
        return mythic;
    }

    public AuditService audit() {
        return audit;
    }

    public BackupService backup() {
        return backup;
    }

    public HttpApi httpApi() {
        return httpApi;
    }

    public SyncService syncService() {
        return sync;
    }

    public SecurityScanner scanner() {
        return scanner;
    }

    public String secret() {
        return secret;
    }

    public dev.astra.items.skill.SkillService skills() {
        return skills;
    }

    public AstraItemsApi api() {
        return apiFacade;
    }

    /** 触发物品事件（通知型，可能在异步线程）。 */
    public void fireItem(AitItemEvent.Action action, long aid, String key, String library,
                         String player, String detail) {
        if (!isEnabled()) {
            return;
        }
        try {
            Bukkit.getPluginManager().callEvent(new AitItemEvent(action, aid, key, library, player, detail));
        } catch (RuntimeException error) {
            getLogger().warning("物品事件触发失败（" + action + "）：" + error.getMessage());
        }
    }

    public void fireItem(AitItemEvent.Action action, dev.astra.items.model.AitItem item, String player, String detail) {
        if (item == null) {
            return;
        }
        fireItem(action, item.aid(), item.key(), item.library(), player, detail);
    }

    /** 触发系统事件（库、存储切换、备份等）。 */
    public void fireSystem(AitSystemEvent.Action action, String detail) {
        if (!isEnabled()) {
            return;
        }
        try {
            Bukkit.getPluginManager().callEvent(new AitSystemEvent(action, detail));
        } catch (RuntimeException error) {
            getLogger().warning("系统事件触发失败（" + action + "）：" + error.getMessage());
        }
    }

    /** 记录本插件刚写过数据，供多服同步忽略自己触发的文件事件。 */
    public void markLocalWrite() {
        lastLocalWrite.set(System.currentTimeMillis());
    }

    public long lastLocalWrite() {
        return lastLocalWrite.get();
    }
}
