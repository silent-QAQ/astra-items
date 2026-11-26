package dev.astra.items.service;

import dev.astra.items.AstraItems;
import dev.astra.items.storage.StorageConverter;
import dev.astra.items.storage.YamlStorage;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 备份：把当前存储导出为 YAML 快照并打包 zip，保留最近 N 份。 */
public final class BackupService {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final AstraItems plugin;
    private final Path folder;
    private volatile int keep;

    public BackupService(AstraItems plugin, File dataFolder, int keep) {
        this.plugin = plugin;
        this.folder = new File(dataFolder, "backups").toPath();
        this.keep = Math.max(1, keep);
    }

    public Path folder() {
        return folder;
    }

    public void updateKeep(int keep) {
        this.keep = Math.max(1, keep);
    }

    /** 导出一份快照，返回 zip 路径。 */
    public CompletableFuture<Path> snapshot(String tag) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                Files.createDirectories(folder);
                Path temp = Files.createTempDirectory(folder, ".tmp-");
                YamlStorage target = new YamlStorage(plugin.getLogger(), temp.toFile());
                target.init().join();
                StorageConverter.copy(plugin.storage(), target, message -> {
                }).join();
                target.close();
                String name = "backup-" + sanitize(tag) + "-" + LocalDateTime.now().format(STAMP) + ".zip";
                Path zip = folder.resolve(name);
                zipDirectory(temp, zip);
                deleteRecursively(temp);
                prune();
                plugin.fireSystem(dev.astra.items.api.event.AitSystemEvent.Action.BACKUP,
                        zip.getFileName().toString());
                return zip;
            } catch (IOException | CompletionException error) {
                throw new CompletionException(error instanceof CompletionException wrapped
                        ? wrapped.getCause() : error);
            }
        });
    }

    public List<Path> list() {
        List<Path> files = new ArrayList<>();
        File[] children = folder.toFile().listFiles((dir, name) -> name.endsWith(".zip"));
        if (children != null) {
            for (File child : children) {
                files.add(child.toPath());
            }
        }
        files.sort(Comparator.comparing(Path::getFileName).reversed());
        return files;
    }

    public int prune() {
        List<Path> files = list();
        int removed = 0;
        for (int index = keep; index < files.size(); index++) {
            try {
                Files.deleteIfExists(files.get(index));
                removed++;
            } catch (IOException error) {
                plugin.getLogger().warning("删除旧备份失败: " + error.getMessage());
            }
        }
        return removed;
    }

    private static String sanitize(String tag) {
        if (tag == null || tag.isBlank()) {
            return "manual";
        }
        return tag.replaceAll("[^A-Za-z0-9_-]", "_");
    }

    private static void zipDirectory(Path source, Path zip) throws IOException {
        try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream zos = new ZipOutputStream(out)) {
            try (var stream = Files.walk(source)) {
                for (Path path : stream.filter(Files::isRegularFile).toList()) {
                    String name = source.relativize(path).toString().replace('\\', '/');
                    zos.putNextEntry(new ZipEntry(name));
                    Files.copy(path, zos);
                    zos.closeEntry();
                }
            }
        }
    }

    private static void deleteRecursively(Path path) {
        try (var stream = Files.walk(path)) {
            stream.sorted(Comparator.reverseOrder()).forEach(item -> {
                try {
                    Files.deleteIfExists(item);
                } catch (IOException ignored) {
                    // 临时目录清理失败不影响备份结果
                }
            });
        } catch (IOException ignored) {
            // 同上
        }
    }
}
