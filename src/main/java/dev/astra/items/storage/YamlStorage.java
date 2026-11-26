package dev.astra.items.storage;

import dev.astra.items.model.AitItem;
import dev.astra.items.model.Library;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * YAML 文件存储（默认方式）。
 * <p>目录结构：
 * <pre>
 * plugins/AstraItems/libraries/
 *   libraries.yml   # 库与「库 → aid」成员关系（可读性优先，用列表避免键名转义问题）
 *   items.yml       # 全部模板数据，aid 为全局身份，跨库共享一行
 * </pre>
 * 所有读写都在单一 IO 线程串行执行，避免并发写坏文件；写入使用临时文件 + 原子替换。
 */
public final class YamlStorage implements Storage {
    private final Logger logger;
    private final File folder;
    private final ExecutorService executor;
    private final Map<String, Library> libraries = new LinkedHashMap<>();
    private final Map<Long, AitItem> items = new LinkedHashMap<>();
    /** library -> (aid -> addedAt) */
    private final Map<String, Map<Long, Long>> members = new LinkedHashMap<>();
    private long nextAid = 1L;
    private final Map<Long, Map<String, Long>> stats = new LinkedHashMap<>();

    public YamlStorage(Logger logger, File folder) {
        this.logger = logger;
        this.folder = folder;
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "AstraItems-YAML");
            thread.setDaemon(true);
            return thread;
        });
    }

    public File folder() {
        return folder;
    }

    private File itemsFile() {
        return new File(folder, "items.yml");
    }

    private File librariesFile() {
        return new File(folder, "libraries.yml");
    }

    @Override
    public CompletableFuture<Void> init() {
        return submit(() -> {
            if (!folder.exists() && !folder.mkdirs()) {
                logger.warning("无法创建 YAML 数据目录: " + folder.getAbsolutePath());
            }
            loadLibraries();
            loadItems();
            loadStats();
            if (ensureConsistency()) {
                // 修补（自动建库/补成员）后立即落盘，避免只存在于内存
                saveAll();
            }
            return null;
        });
    }

    // ------------------------------------------------------------- 读取

    private void loadLibraries() {
        libraries.clear();
        members.clear();
        File file = librariesFile();
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (Map<?, ?> entry : yaml.getMapList("libraries")) {
            String name = asString(entry.get("name"));
            if (name == null || name.isBlank()) {
                continue;
            }
            String title = asString(entry.get("title"));
            long createdAt = asLong(entry.get("created-at"));
            libraries.put(name, new Library(name, title == null || title.isBlank() ? name : title, createdAt));
            Map<Long, Long> libraryMembers = new LinkedHashMap<>();
            Object rawMembers = entry.get("members");
            if (rawMembers instanceof List<?> list) {
                for (Object element : list) {
                    if (element instanceof Map<?, ?> member) {
                        long aid = asLong(member.get("aid"));
                        if (aid > 0) {
                            libraryMembers.put(aid, asLong(member.get("added-at")));
                        }
                    }
                }
            }
            members.put(name, libraryMembers);
        }
    }

    private void loadItems() {
        items.clear();
        File file = itemsFile();
        if (!file.isFile()) {
            nextAid = 1L;
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        nextAid = Math.max(1L, yaml.getLong("next-aid", 1L));
        for (Map<?, ?> entry : yaml.getMapList("items")) {
            long aid = asLong(entry.get("aid"));
            if (aid <= 0) {
                continue;
            }
            String library = asString(entry.get("library"));
            List<String> lore = new ArrayList<>();
            Object rawLore = entry.get("lore");
            if (rawLore instanceof List<?> list) {
                for (Object line : list) {
                    lore.add(asString(line));
                }
            }
            byte[] data = null;
            String encoded = asString(entry.get("data"));
            if (encoded != null && !encoded.isBlank()) {
                try {
                    data = Base64.getDecoder().decode(encoded);
                } catch (IllegalArgumentException error) {
                    logger.warning("物品 aid=" + aid + " 的 NBT 数据不是合法 Base64，已忽略该字段");
                }
            }
            AitItem item = new AitItem(
                    aid,
                    library == null ? "" : library,
                    asString(entry.get("key")),
                    asString(entry.get("material")),
                    asString(entry.get("display-name")),
                    lore,
                    (int) asLong(entry.get("amount")),
                    asLong(entry.get("expire-at")),
                    data,
                    asString(entry.get("mm-item")),
                    asLong(entry.get("created-at")));
            if (items.put(aid, item) != null) {
                logger.warning("items.yml 中存在重复 aid=" + aid + "，后出现的条目覆盖了前者");
            }
            nextAid = Math.max(nextAid, aid + 1);
        }
    }

    /** 修补手改文件造成的孤立数据；返回是否发生了修改（需要写回文件）。 */
    private boolean ensureConsistency() {
        boolean changed = false;
        Set<Long> referenced = new LinkedHashSet<>();
        for (Map<Long, Long> libraryMembers : members.values()) {
            referenced.addAll(libraryMembers.keySet());
        }
        for (AitItem item : new ArrayList<>(items.values())) {
            if (referenced.contains(item.aid())) {
                continue;
            }
            String target = item.library() == null || item.library().isBlank()
                    ? "normal" : item.library();
            libraries.computeIfAbsent(target, name -> new Library(name, name, now()));
            members.computeIfAbsent(target, name -> new LinkedHashMap<>()).put(item.aid(), now());
            if (!target.equals(item.library())) {
                items.put(item.aid(), item.withLibrary(target));
            }
            changed = true;
        }
        // 成员指向不存在的模板：丢弃
        for (Map.Entry<String, Map<Long, Long>> entry : members.entrySet()) {
            if (entry.getValue().keySet().removeIf(aid -> !items.containsKey(aid))) {
                changed = true;
            }
        }
        return changed;
    }

    // ------------------------------------------------------------- 写入

    private File statsFile() {
        return new File(folder, "stats.yml");
    }

    private void loadStats() {
        stats.clear();
        File file = statsFile();
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (Map<?, ?> entry : yaml.getMapList("stats")) {
            long aid = asLong(entry.get("aid"));
            if (aid <= 0L) {
                continue;
            }
            Map<String, Long> metrics = new LinkedHashMap<>();
            Object raw = entry.get("metrics");
            if (raw instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> metric : map.entrySet()) {
                    String name = asString(metric.getKey());
                    if (name != null && !name.isBlank()) {
                        metrics.put(name, asLong(metric.getValue()));
                    }
                }
            }
            if (!metrics.isEmpty()) {
                stats.put(aid, metrics);
            }
        }
    }

    private void saveStats() {
        YamlConfiguration yaml = new YamlConfiguration();
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map.Entry<Long, Map<String, Long>> entry : stats.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("aid", entry.getKey());
            row.put("metrics", new LinkedHashMap<>(entry.getValue()));
            list.add(row);
        }
        yaml.set("stats", list);
        save(yaml, statsFile());
    }

    private void saveAll() {
        saveLibraries();
        saveItems();
    }

    private void saveLibraries() {
        YamlConfiguration yaml = new YamlConfiguration();
        List<Map<String, Object>> list = new ArrayList<>();
        for (Library library : libraries.values()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", library.name());
            entry.put("title", library.displayTitle());
            entry.put("created-at", library.createdAt());
            List<Map<String, Object>> libraryMembers = new ArrayList<>();
            for (Map.Entry<Long, Long> member : members.getOrDefault(library.name(), Map.of()).entrySet()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("aid", member.getKey());
                row.put("added-at", member.getValue());
                libraryMembers.add(row);
            }
            entry.put("members", libraryMembers);
            list.add(entry);
        }
        yaml.set("libraries", list);
        save(yaml, librariesFile());
    }

    private void saveItems() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("next-aid", nextAid);
        List<Map<String, Object>> list = new ArrayList<>();
        for (AitItem item : items.values()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("aid", item.aid());
            entry.put("library", item.library());
            entry.put("key", item.key());
            entry.put("material", item.material());
            entry.put("display-name", item.displayName());
            entry.put("lore", new ArrayList<>(item.lore()));
            entry.put("amount", item.amount());
            entry.put("expire-at", item.expireAt());
            entry.put("mm-item", item.mmItem());
            entry.put("created-at", item.createdAt());
            if (item.data() != null) {
                entry.put("data", Base64.getEncoder().encodeToString(item.data()));
            }
            list.add(entry);
        }
        yaml.set("items", list);
        save(yaml, itemsFile());
    }

    private void save(YamlConfiguration yaml, File target) {
        try {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                logger.warning("无法创建 YAML 数据目录: " + parent.getAbsolutePath());
            }
            File temp = new File(target.getParentFile(), target.getName() + ".tmp");
            yaml.save(temp);
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception error) {
            logger.warning("写入 YAML 存储失败（" + target.getName() + "）: " + error);
        }
    }

    // ------------------------------------------------------------- 接口实现

    @Override
    public CompletableFuture<List<Library>> libraries() {
        return submit(() -> {
            List<Library> list = new ArrayList<>(libraries.values());
            list.sort(Comparator.comparing(Library::name));
            return list;
        });
    }

    @Override
    public CompletableFuture<Boolean> createLibrary(String name, String title) {
        return submit(() -> {
            if (libraries.containsKey(name)) {
                return false;
            }
            libraries.put(name, new Library(name, title == null || title.isBlank() ? name : title, now()));
            members.put(name, new LinkedHashMap<>());
            saveLibraries();
            return true;
        });
    }

    @Override
    public CompletableFuture<Boolean> deleteLibrary(String name) {
        return submit(() -> {
            Library removed = libraries.remove(name);
            if (removed == null) {
                return false;
            }
            Map<Long, Long> removedMembers = members.remove(name);
            Set<Long> stillUsed = new LinkedHashSet<>();
            for (Map<Long, Long> libraryMembers : members.values()) {
                stillUsed.addAll(libraryMembers.keySet());
            }
            if (removedMembers != null) {
                removedMembers.keySet().removeIf(stillUsed::contains);
            }
            // 不再属于任何库的模板一并清理
            items.keySet().removeIf(aid -> !stillUsed.contains(aid));
            saveAll();
            return true;
        });
    }

    @Override
    public CompletableFuture<List<AitItem>> items(String library) {
        return submit(() -> {
            List<AitItem> list = new ArrayList<>();
            Map<Long, Long> libraryMembers = members.get(library);
            if (libraryMembers == null) {
                return list;
            }
            List<Long> aids = new ArrayList<>(libraryMembers.keySet());
            aids.sort(Comparator.naturalOrder());
            for (Long aid : aids) {
                AitItem item = items.get(aid);
                if (item != null) {
                    list.add(item.library().equals(library) ? item : item.withLibrary(library));
                }
            }
            return list;
        });
    }

    @Override
    public CompletableFuture<AitItem> byAid(long aid) {
        return submit(() -> items.get(aid));
    }

    @Override
    public CompletableFuture<AitItem> byKey(String key) {
        return submit(() -> {
            if (key == null) {
                return null;
            }
            for (AitItem item : items.values()) {
                if (item.key().equalsIgnoreCase(key)) {
                    return item;
                }
            }
            return null;
        });
    }

    @Override
    public CompletableFuture<AitItem> insert(AitItem item, String library) {
        return submit(() -> {
            long aid = item.aid() > 0 ? item.aid() : nextAid;
            if (items.containsKey(aid)) {
                throw new IllegalStateException("aid 已存在: " + aid);
            }
            nextAid = Math.max(nextAid, aid + 1);
            AitItem stored = item.withAid(aid)
                    .withLibrary(item.library() == null || item.library().isBlank() ? library : item.library());
            items.put(aid, stored);
            libraries.computeIfAbsent(library, name -> new Library(name, name, now()));
            members.computeIfAbsent(library, name -> new LinkedHashMap<>()).put(aid, now());
            saveAll();
            return stored;
        });
    }

    @Override
    public CompletableFuture<Boolean> update(AitItem item) {
        return submit(() -> {
            AitItem existing = items.get(item.aid());
            if (existing == null) {
                return false;
            }
            AitItem merged = item.createdAt() > 0 ? item : item.withCreatedAt(existing.createdAt());
            items.put(merged.aid(), merged);
            saveItems();
            return true;
        });
    }

    @Override
    public CompletableFuture<Boolean> addToLibrary(String library, long aid) {
        return submit(() -> {
            if (!items.containsKey(aid)) {
                return false;
            }
            libraries.computeIfAbsent(library, name -> new Library(name, name, now()));
            Map<Long, Long> libraryMembers = members.computeIfAbsent(library, name -> new LinkedHashMap<>());
            if (libraryMembers.containsKey(aid)) {
                return false;
            }
            libraryMembers.put(aid, now());
            saveAll();
            return true;
        });
    }

    @Override
    public CompletableFuture<Boolean> removeFromLibrary(String library, long aid) {
        return submit(() -> {
            Map<Long, Long> libraryMembers = members.get(library);
            if (libraryMembers == null || libraryMembers.remove(aid) == null) {
                return false;
            }
            boolean stillUsed = members.values().stream().anyMatch(map -> map.containsKey(aid));
            if (!stillUsed) {
                items.remove(aid);
            }
            saveAll();
            return true;
        });
    }

    @Override
    public CompletableFuture<Boolean> delete(long aid) {
        return submit(() -> {
            if (items.remove(aid) == null) {
                return false;
            }
            members.values().forEach(map -> map.remove(aid));
            saveAll();
            return true;
        });
    }

    @Override
    public CompletableFuture<Integer> deleteExpired(long nowSeconds) {
        return submit(() -> {
            List<Long> expired = new ArrayList<>();
            for (AitItem item : items.values()) {
                if (item.expireAt() > 0L && nowSeconds >= item.expireAt()) {
                    expired.add(item.aid());
                }
            }
            if (expired.isEmpty()) {
                return 0;
            }
            for (Long aid : expired) {
                items.remove(aid);
                members.values().forEach(map -> map.remove(aid));
            }
            saveAll();
            return expired.size();
        });
    }

    @Override
    public CompletableFuture<Long> count(String library) {
        return submit(() -> (long) members.getOrDefault(library, Map.of()).size());
    }

    @Override
    public CompletableFuture<Long> countAll() {
        return submit(() -> (long) items.size());
    }

    @Override
    public CompletableFuture<Void> wipe() {
        return submit(() -> {
            libraries.clear();
            items.clear();
            members.clear();
            stats.clear();
            nextAid = 1L;
            saveAll();
            saveStats();
            return null;
        });
    }

    @Override
    public CompletableFuture<Void> addStat(long aid, String metric, long delta) {
        return submit(() -> {
            stats.computeIfAbsent(aid, key -> new LinkedHashMap<>()).merge(metric, delta, Long::sum);
            saveStats();
            return null;
        });
    }

    @Override
    public CompletableFuture<Map<Long, Map<String, Long>>> stats() {
        return submit(() -> {
            Map<Long, Map<String, Long>> copy = new LinkedHashMap<>();
            for (Map.Entry<Long, Map<String, Long>> entry : stats.entrySet()) {
                copy.put(entry.getKey(), new LinkedHashMap<>(entry.getValue()));
            }
            return copy;
        });
    }

    @Override
    public CompletableFuture<Long> revision() {
        return CompletableFuture.completedFuture(0L);
    }

    @Override
    public CompletableFuture<Void> bumpRevision() {
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException error) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------- 工具

    private long now() {
        return System.currentTimeMillis() / 1000L;
    }

    private <T> CompletableFuture<T> submit(java.util.function.Supplier<T> supplier) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return supplier.get();
            } catch (RuntimeException error) {
                throw new CompletionException(error);
            }
        }, executor);
    }

    private static String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException error) {
            return 0L;
        }
    }
}
