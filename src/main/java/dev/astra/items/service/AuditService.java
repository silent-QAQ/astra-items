package dev.astra.items.service;

import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** 审计日志：谁给谁发了什么、谁删/改了模板，独立文件异步追加。 */
public final class AuditService implements AutoCloseable {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Plugin plugin;
    private final Path file;
    private final boolean enabled;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "AstraItems-Audit");
        thread.setDaemon(true);
        return thread;
    });

    public AuditService(Plugin plugin, File folder, boolean enabled, String fileName) {
        this.plugin = plugin;
        this.enabled = enabled;
        String name = fileName == null || fileName.isBlank() ? "audit.log" : fileName;
        this.file = new File(folder, name).toPath();
    }

    public boolean enabled() {
        return enabled;
    }

    public Path path() {
        return file;
    }

    public void log(CommandSender actor, String action, String target, String detail) {
        log(actor == null ? "Console" : actor.getName(), action, target, detail);
    }

    public void log(String actor, String action, String target, String detail) {
        if (!enabled) {
            return;
        }
        String line = LocalDateTime.now().format(STAMP) + " | " + safe(actor) + " | " + action
                + " | " + safe(target) + " | " + safe(detail);
        executor.execute(() -> {
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, line + System.lineSeparator(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException error) {
                plugin.getLogger().log(Level.WARNING, "审计日志写入失败: " + error.getMessage());
            }
        });
    }

    private static String safe(String text) {
        return text == null || text.isBlank() ? "-" : text.replace('\n', ' ').replace('\r', ' ');
    }

    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(3L, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException error) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
