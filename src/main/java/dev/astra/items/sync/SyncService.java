package dev.astra.items.sync;

import dev.astra.items.AstraItems;
import dev.astra.items.storage.StorageFactory;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 多服同步（无需 Redis）：
 * <ul>
 *   <li>YAML：监听共享目录里的 items.yml / libraries.yml / stats.yml，被其它服务器改写后自动刷新缓存；</li>
 *   <li>MySQL：轮询 ait_meta.revision，任一台服务器写入后其它服自动刷新；</li>
 *   <li>SQLite：单文件本地库，不做同步。</li>
 * </ul>
 */
public final class SyncService implements AutoCloseable {
    private final AstraItems plugin;
    private final String storageType;
    private final boolean enabled;
    private final long pollSeconds;
    private final AtomicLong lastTrigger = new AtomicLong(0L);

    private volatile boolean running = true;
    private WatchService watchService;
    private final java.util.Set<java.nio.file.Path> watchedDirs = new java.util.LinkedHashSet<>();
    private Thread watchThread;
    private long lastRevision = -1L;

    public SyncService(AstraItems plugin, String storageType, boolean enabled, long pollSeconds) {
        this.plugin = plugin;
        this.storageType = storageType;
        this.enabled = enabled;
        this.pollSeconds = Math.max(1L, pollSeconds);
    }

    public String describe() {
        if (!enabled) {
            return "关闭";
        }
        return switch (storageType) {
            case StorageFactory.YAML -> "文件监听（" + folder() + "）";
            case StorageFactory.MYSQL -> "版本轮询（每 " + pollSeconds + " 秒）";
            default -> "关闭（sqlite 单机）";
        };
    }

    public void start() {
        if (!enabled) {
            plugin.getLogger().info("多服同步：已关闭（sync.enabled: false）");
            return;
        }
        if (StorageFactory.YAML.equals(storageType)) {
            startWatch();
        } else if (StorageFactory.MYSQL.equals(storageType)) {
            startPoll();
        } else {
            plugin.getLogger().info("多服同步：sqlite 为单机存储，跳过同步");
        }
    }

    private Path folder() {
        return StorageFactory.yamlFolder(plugin, plugin.config()).toPath();
    }

    private void startWatch() {
        try {
            Path dir = folder();
            Files.createDirectories(dir);
            watchService = FileSystems.getDefault().newWatchService();
            registerTree(dir);
            watchThread = new Thread(this::watchLoop, "AstraItems-Sync");
            watchThread.setDaemon(true);
            watchThread.start();
            plugin.getLogger().info("多服同步：监听 YAML 目录 " + dir + "（含子目录）");
        } catch (IOException error) {
            plugin.getLogger().warning("多服同步：无法监听 YAML 目录：" + error.getMessage());
        }
    }

    /** 递归注册目录（含子目录），新建子目录会在事件里补注册。 */
    private void registerTree(java.nio.file.Path dir) throws IOException {
        if (!watchedDirs.add(dir)) {
            return;
        }
        dir.register(watchService, StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_DELETE);
        try (var children = Files.newDirectoryStream(dir)) {
            for (java.nio.file.Path child : children) {
                if (Files.isDirectory(child)) {
                    registerTree(child);
                }
            }
        }
    }

    private void watchLoop() {
        while (running) {
            try {
                WatchKey key = watchService.poll(1L, TimeUnit.SECONDS);
                if (key == null) {
                    continue;
                }
                boolean relevant = false;
                java.nio.file.Path watched = (java.nio.file.Path) key.watchable();
                for (var event : key.pollEvents()) {
                    Object context = event.context();
                    if (context == null) {
                        continue;
                    }
                    String name = context.toString().toLowerCase(java.util.Locale.ROOT);
                    java.nio.file.Path child = watched.resolve(name);
                    if (event.kind() == StandardWatchEventKinds.ENTRY_CREATE && Files.isDirectory(child)) {
                        try {
                            registerTree(child);
                        } catch (IOException error) {
                            plugin.getLogger().warning("多服同步：注册子目录失败：" + error.getMessage());
                        }
                        relevant = true;
                        continue;
                    }
                    if (name.endsWith(".yml") || name.endsWith(".yaml")) {
                        relevant = true;
                    }
                }
                key.reset();
                if (relevant) {
                    trigger("检测到共享 YAML 文件变化");
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException error) {
                plugin.getLogger().warning("多服同步：监听异常：" + error.getMessage());
            }
        }
    }

    private void startPoll() {
        long ticks = pollSeconds * 20L;
        plugin.schedulers().globalTimer(() -> plugin.storage().revision().thenAccept(revision -> {
            if (lastRevision >= 0L && revision != lastRevision) {
                trigger("数据库版本变化（" + lastRevision + " -> " + revision + "）");
            }
            lastRevision = revision;
        }).exceptionally(error -> {
            plugin.getLogger().warning("多服同步：读取版本号失败：" + error.getMessage());
            return null;
        }), ticks, ticks);
        plugin.getLogger().info("多服同步：每 " + pollSeconds + " 秒轮询数据库版本号");
    }

    private void trigger(String reason) {
        long now = System.currentTimeMillis();
        if (now - plugin.lastLocalWrite() < 2000L) {
            return; // 自己刚写入，忽略自己触发的文件事件
        }
        long previous = lastTrigger.get();
        if (now - previous < 1500L || !lastTrigger.compareAndSet(previous, now)) {
            return;
        }
        plugin.getLogger().info("多服同步：" + reason + "，正在刷新缓存");
        plugin.reloadItemsFromStorage(reason);
    }

    @Override
    public void close() {
        running = false;
        if (watchThread != null) {
            watchThread.interrupt();
            watchThread = null;
        }
        if (watchService != null) {
            try {
                watchService.close();
            } catch (IOException ignored) {
                // 关闭失败无需处理
            }
            watchService = null;
        }
    }
}
