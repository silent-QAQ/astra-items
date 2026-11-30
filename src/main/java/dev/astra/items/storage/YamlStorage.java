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
    /** aid -> 来源文件；子目录里的模板写回原文件，根目录条目写回 items.yml。 */
    private final Map<Long, File> itemSources = new LinkedHashMap<>();
    /** 读取过的子目录文件（即使条目被删空也要回写，保持删除落盘）。 */
    private final Set<File> extraItemFiles = new LinkedHashSet<>();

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
            mergeLibraryEntry(entry);
        }
    }

    /** 合并一条库定义：同名库取第一次出现，成员求并集。 */
    private void mergeLibraryEntry(Map<?, ?> entry) {
        String name = asString(entry.get("name"));
        if (name == null || name.isBlank()) {
            return;
        }
        String title = asString(entry.get("title"));
        long createdAt = asLong(entry.get("created-at"));
        libraries.putIfAbsent(name, new Library(name, title == null || title.isBlank() ? name : title, createdAt));
        Map<Long, Long> libraryMembers = members.computeIfAbsent(name, key -> new LinkedHashMap<>());
        Object rawMembers = entry.get("members");
        if (rawMembers instanceof List<?> list) {
            for (Object element : list) {
                if (element instanceof Map<?, ?> member) {
                    long aid = asLong(member.get("aid"));
                    if (aid > 0) {
                        libraryMembers.putIfAbsent(aid, asLong(member.get("added-at")));
                    }
                }
            }
        }
    }

    private void loadItems() {
        items.clear();
        itemSources.clear();
        extraItemFiles.clear();
        File root = itemsFile();
        if (root.isFile()) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(root);
            nextAid = Math.max(1L, yaml.getLong("next-aid", 1L));
            loadItemEntries(yaml, root);
        } else {
            nextAid = 1L;
        }
        for (File dir : subDirectories()) {
            scanDirectory(dir);
        }
    }

    private List<File> subDirectories() {
        List<File> dirs = new ArrayList<>();
        File[] entries = folder.listFiles();
        if (entries == null) {
            return dirs;
        }
        for (File entry : entries) {
            if (entry.isDirectory()) {
                dirs.add(entry);
            }
        }
        dirs.sort(Comparator.comparing(File::getName));
        return dirs;
    }

    /** 递归扫描子目录里的 .yml / .yaml，支持 items / libraries 片段。 */
    private void scanDirectory(File dir) {
        File[] entries = dir.listFiles();
        if (entries == null) {
            return;
        }
        java.util.Arrays.sort(entries, Comparator.comparing(File::getName));
        for (File entry : entries) {
            if (entry.isDirectory()) {
                scanDirectory(entry);
                continue;
            }
            String name = entry.getName().toLowerCase(java.util.Locale.ROOT);
            if (!name.endsWith(".yml") && !name.endsWith(".yaml")) {
                continue;
            }
            if (entry.getParentFile().equals(folder)
                    && (name.equals("items.yml") || name.equals("libraries.yml") || name.equals("stats.yml"))) {
                continue;
            }
            loadExtraFile(entry);
        }
    }

    private void loadExtraFile(File file) {
        YamlConfiguration yaml;
        try {
            yaml = YamlConfiguration.loadConfiguration(file);
        } catch (RuntimeException error) {
            logger.warning("读取额外模板文件失败（" + relative(file) + "）：" + error.getMessage());
            return;
        }
        long declaredNext = yaml.getLong("next-aid", 0L);
        if (declaredNext > 0L) {
            nextAid = Math.max(nextAid, declaredNext);
        }
        int before = items.size();
        loadItemEntries(yaml, file);
        for (Map<?, ?> entry : yaml.getMapList("libraries")) {
            mergeLibraryEntry(entry);
        }
        if (items.size() > before || itemSources.containsValue(file)) {
            extraItemFiles.add(file);
            logger.info("已合并模板文件 " + relative(file) + "：" + Math.max(0, items.size() - before) + " 个模板");
        }
    }

    private String relative(File file) {
        String base = folder.getAbsolutePath();
        String path = file.getAbsolutePath();
        return path.startsWith(base) ? path.substring(base.length() + 1) : path;
    }

    private void loadItemEntries(YamlConfiguration yaml, File source) {
        for (Map<?, ?> entry : yaml.getMapList("items")) {
            long aid = asLong(entry.get("aid"));
            if (aid <= 0L) {
                aid = nextAid;
            }
            if (items.containsKey(aid)) {
                logger.warning(relative(source) + " 中的 aid=" + aid + " 已被占用，已跳过（先加载的文件优先）");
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
            List<String> skills = new ArrayList<>();
            Object rawSkills = entry.get("skills");
            if (rawSkills instanceof List<?> list) {
                for (Object line : list) {
                    skills.add(asString(line));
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
                    asLong(entry.get("created-at")),
                    skills);
            items.put(aid, item);
            itemSources.put(aid, source);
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
        Map<File, List<AitItem>> byFile = new LinkedHashMap<>();
        for (AitItem item : items.values()) {
            File source = itemSources.get(item.aid());
            if (source == null || source.equals(itemsFile())) {
                source = itemsFile();
            }
            byFile.computeIfAbsent(source, key -> new ArrayList<>()).add(item);
        }
        writeItems(itemsFile(), byFile.getOrDefault(itemsFile(), List.of()), true);
        byFile.remove(itemsFile());
        Set<File> targets = new LinkedHashSet<>(extraItemFiles);
        targets.addAll(byFile.keySet());
        for (File file : targets) {
            writeItems(file, byFile.getOrDefault(file, List.of()), false);
        }
    }

    private void writeItems(File target, List<AitItem> list, boolean root) {
        YamlConfiguration yaml = new YamlConfiguration();
        if (root) {
            yaml.set("next-aid", nextAid);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (AitItem item : list) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("aid", item.aid());
            entry.put("library", item.library());
            entry.put("key", item.key());
            entry.put("material", item.material());
            entry.put("display-name", item.displayName());
            entry.put("lore", new ArrayList<>(item.lore()));
            entry.put("amount", item.amount());
            entry.put("expire-at", item.expireAt());
            entry.put("skills", new ArrayList<>(item.skills()));
            entry.put("mm-item", item.mmItem());
            entry.put("created-at", item.createdAt());
            if (item.data() != null) {
                entry.put("data", Base64.getEncoder().encodeToString(item.data()));
            }
            rows.add(entry);
        }
        yaml.set("items", rows);
        save(yaml, target);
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
            itemSources.remove(aid);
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
