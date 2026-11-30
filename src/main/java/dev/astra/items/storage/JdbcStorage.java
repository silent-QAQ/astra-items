package dev.astra.items.storage;

import dev.astra.items.model.AitItem;
import dev.astra.items.model.Library;
import dev.astra.items.model.LoreCodec;
import org.bukkit.plugin.Plugin;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 纯 JDBC 存储实现（SQLite / MySQL）。
 * 所有操作在单一数据库线程串行执行，避免 SQLite 多线程写冲突；
 * SQL 全部参数化，写操作使用显式事务。
 */
public final class JdbcStorage implements Storage {
    private final Plugin plugin;
    private final boolean mysql;
    private final String url;
    private final String username;
    private final String password;
    private final String prefix;
    private final ExecutorService executor;
    private volatile Connection connection;

    public JdbcStorage(Plugin plugin, boolean mysql, String url, String username, String password, String prefix) {
        this.plugin = plugin;
        this.mysql = mysql;
        this.url = url;
        this.username = username;
        this.password = password;
        this.prefix = Schema.sanitizePrefix(prefix);
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "AstraItems-DB");
            thread.setDaemon(true);
            return thread;
        });
    }

    @Override
    public CompletableFuture<Void> init() {
        return submit(connection -> {
            try (Statement statement = connection.createStatement()) {
                for (String sql : Schema.statements(mysql, prefix)) {
                    statement.execute(sql);
                }
                for (String sql : Schema.migrations(mysql, prefix)) {
                    try {
                        statement.execute(sql);
                    } catch (SQLException ignored) {
                        // 列已存在
                    }
                }
            }
            return null;
        });
    }

    @Override
    public CompletableFuture<List<Library>> libraries() {
        return submit(connection -> {
            List<Library> libraries = new ArrayList<>();
            String sql = "SELECT name, title, created_at FROM " + prefix + "library ORDER BY name";
            try (PreparedStatement statement = connection.prepareStatement(sql);
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    libraries.add(new Library(result.getString("name"),
                            result.getString("title"), result.getLong("created_at")));
                }
            }
            return libraries;
        });
    }

    @Override
    public CompletableFuture<Boolean> createLibrary(String name, String title) {
        return submit(connection -> {
            String sql = "INSERT INTO " + prefix + "library (name, title, created_at) VALUES (?, ?, ?)";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, name);
                statement.setString(2, title);
                statement.setLong(3, now());
                statement.executeUpdate();
                return true;
            } catch (SQLException ex) {
                if (isDuplicate(ex)) {
                    return false;
                }
                throw ex;
            }
        });
    }

    @Override
    public CompletableFuture<Boolean> deleteLibrary(String name) {
        return submit(connection -> tx(connection, c -> {
            boolean removed;
            try (PreparedStatement statement = c.prepareStatement(
                    "DELETE FROM " + prefix + "library_item WHERE library = ?")) {
                statement.setString(1, name);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = c.prepareStatement(
                    "DELETE FROM " + prefix + "library WHERE name = ?")) {
                statement.setString(1, name);
                removed = statement.executeUpdate() > 0;
            }
            deleteOrphans(c);
            return removed;
        }));
    }

    @Override
    public CompletableFuture<List<AitItem>> items(String library) {
        return submit(connection -> {
            List<AitItem> items = new ArrayList<>();
            String sql = "SELECT i.* FROM " + prefix + "item i JOIN " + prefix + "library_item li ON li.aid = i.aid"
                    + " WHERE li.library = ? ORDER BY i.aid ASC";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, library);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        items.add(map(result, library));
                    }
                }
            }
            return items;
        });
    }

    @Override
    public CompletableFuture<AitItem> byAid(long aid) {
        return submit(connection -> {
            String sql = "SELECT i.*, li.library AS membership_library FROM " + prefix + "item i"
                    + " LEFT JOIN " + prefix + "library_item li ON li.aid = i.aid"
                    + " WHERE i.aid = ? ORDER BY li.added_at ASC";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setLong(1, aid);
                try (ResultSet result = statement.executeQuery()) {
                    if (result.next()) {
                        return map(result, result.getString("membership_library"));
                    }
                }
            }
            return null;
        });
    }

    @Override
    public CompletableFuture<AitItem> byKey(String key) {
        return submit(connection -> {
            String sql = "SELECT i.*, li.library AS membership_library FROM " + prefix + "item i"
                    + " LEFT JOIN " + prefix + "library_item li ON li.aid = i.aid"
                    + " WHERE i.item_key = ? ORDER BY li.added_at ASC";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, key);
                try (ResultSet result = statement.executeQuery()) {
                    if (result.next()) {
                        return map(result, result.getString("membership_library"));
                    }
                }
            }
            return null;
        });
    }

    @Override
    public CompletableFuture<AitItem> insert(AitItem item, String library) {
        return submit(connection -> tx(connection, c -> {
            long now = now();
            boolean explicit = item.aid() > 0;
            String sql = "INSERT INTO " + prefix + "item (" + (explicit ? "aid, " : "")
                    + "item_key, material, display_name, lore, item_data, amount, expire_at, mm_item, skills,"
                    + " created_at, updated_at) VALUES (" + (explicit ? "?, " : "")
                    + "?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
            long aid;
            try (PreparedStatement statement = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                int index = 1;
                if (explicit) {
                    statement.setLong(index++, item.aid());
                }
                statement.setString(index++, item.key());
                statement.setString(index++, item.material());
                statement.setString(index++, item.displayName());
                statement.setString(index++, LoreCodec.encode(item.lore()));
                if (item.data() == null) {
                    statement.setNull(index++, java.sql.Types.BLOB);
                } else {
                    statement.setBytes(index++, item.data());
                }
                statement.setInt(index++, item.amount());
                statement.setLong(index++, item.expireAt());
                statement.setString(index++, item.mmItem());
                statement.setString(index++, dev.astra.items.util.SkillCodec.encode(item.skills()));
                statement.setLong(index++, now);
                statement.setLong(index, now);
                statement.executeUpdate();
                if (explicit) {
                    aid = item.aid();
                } else {
                    try (ResultSet keys = statement.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("未能获取自增 aid");
                        }
                        aid = keys.getLong(1);
                    }
                }
            }
            addMembership(c, library, aid, now);
            return item.withAid(aid).withLibrary(library);
        }));
    }

    @Override
    public CompletableFuture<Boolean> update(AitItem item) {
        return submit(connection -> {
            String sql = "UPDATE " + prefix + "item SET item_key = ?, material = ?, display_name = ?, lore = ?,"
                    + " item_data = ?, amount = ?, expire_at = ?, mm_item = ?, skills = ?, updated_at = ? WHERE aid = ?";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setString(1, item.key());
                statement.setString(2, item.material());
                statement.setString(3, item.displayName());
                statement.setString(4, LoreCodec.encode(item.lore()));
                if (item.data() == null) {
                    statement.setNull(5, java.sql.Types.BLOB);
                } else {
                    statement.setBytes(5, item.data());
                }
                statement.setInt(6, item.amount());
                statement.setLong(7, item.expireAt());
                statement.setString(8, item.mmItem());
                statement.setString(9, dev.astra.items.util.SkillCodec.encode(item.skills()));
                statement.setLong(10, now());
                statement.setLong(11, item.aid());
                return statement.executeUpdate() > 0;
            }
        });
    }

    @Override
    public CompletableFuture<Boolean> addToLibrary(String library, long aid) {
        return submit(connection -> {
            try {
                addMembership(connection, library, aid, now());
                return true;
            } catch (SQLException ex) {
                if (isDuplicate(ex)) {
                    return false;
                }
                throw ex;
            }
        });
    }

    @Override
    public CompletableFuture<Boolean> removeFromLibrary(String library, long aid) {
        return submit(connection -> tx(connection, c -> {
            boolean removed;
            try (PreparedStatement statement = c.prepareStatement(
                    "DELETE FROM " + prefix + "library_item WHERE library = ? AND aid = ?")) {
                statement.setString(1, library);
                statement.setLong(2, aid);
                removed = statement.executeUpdate() > 0;
            }
            if (removed) {
                try (PreparedStatement statement = c.prepareStatement(
                        "DELETE FROM " + prefix + "item WHERE aid = ? AND NOT EXISTS"
                                + " (SELECT 1 FROM " + prefix + "library_item li WHERE li.aid = ?)")) {
                    statement.setLong(1, aid);
                    statement.setLong(2, aid);
                    statement.executeUpdate();
                }
            }
            return removed;
        }));
    }

    @Override
    public CompletableFuture<Boolean> delete(long aid) {
        return submit(connection -> tx(connection, c -> {
            try (PreparedStatement statement = c.prepareStatement(
                    "DELETE FROM " + prefix + "library_item WHERE aid = ?")) {
                statement.setLong(1, aid);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = c.prepareStatement(
                    "DELETE FROM " + prefix + "item WHERE aid = ?")) {
                statement.setLong(1, aid);
                return statement.executeUpdate() > 0;
            }
        }));
    }

    @Override
    public CompletableFuture<Integer> deleteExpired(long nowSeconds) {
        return submit(connection -> tx(connection, c -> {
            List<Long> expired = new ArrayList<>();
            try (PreparedStatement statement = c.prepareStatement(
                    "SELECT aid FROM " + prefix + "item WHERE expire_at > 0 AND expire_at <= ?")) {
                statement.setLong(1, nowSeconds);
                try (ResultSet result = statement.executeQuery()) {
                    while (result.next()) {
                        expired.add(result.getLong(1));
                    }
                }
            }
            if (expired.isEmpty()) {
                return 0;
            }
            try (PreparedStatement statement = c.prepareStatement(
                    "DELETE FROM " + prefix + "library_item WHERE aid = ?")) {
                for (Long aid : expired) {
                    statement.setLong(1, aid);
                    statement.addBatch();
                }
                statement.executeBatch();
            }
            try (PreparedStatement statement = c.prepareStatement(
                    "DELETE FROM " + prefix + "item WHERE aid = ?")) {
                for (Long aid : expired) {
                    statement.setLong(1, aid);
                    statement.addBatch();
                }
                statement.executeBatch();
            }
            return expired.size();
        }));
    }

    @Override
    public CompletableFuture<Long> count(String library) {
        return submit(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM " + prefix + "library_item WHERE library = ?")) {
                statement.setString(1, library);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() ? result.getLong(1) : 0L;
                }
            }
        });
    }

    @Override
    public CompletableFuture<Long> countAll() {
        return submit(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM " + prefix + "item");
                 ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getLong(1) : 0L;
            }
        });
    }

    @Override
    public CompletableFuture<Void> wipe() {
        return submit(connection -> tx(connection, c -> {
            try (PreparedStatement statement = c.prepareStatement("DELETE FROM " + prefix + "library_item")) {
                statement.executeUpdate();
            }
            try (PreparedStatement statement = c.prepareStatement("DELETE FROM " + prefix + "item")) {
                statement.executeUpdate();
            }
            try (PreparedStatement statement = c.prepareStatement("DELETE FROM " + prefix + "library")) {
                statement.executeUpdate();
            }
            resetSequence(c);
            return null;
        }));
    }

    @Override
    public CompletableFuture<Void> addStat(long aid, String metric, long delta) {
        return submit(connection -> {
            String upsert = mysql
                    ? "INSERT INTO " + prefix + "stat (aid, metric, count, updated_at) VALUES (?, ?, ?, ?)"
                      + " ON DUPLICATE KEY UPDATE count = count + VALUES(count), updated_at = VALUES(updated_at)"
                    : "INSERT INTO " + prefix + "stat (aid, metric, count, updated_at) VALUES (?, ?, ?, ?)"
                      + " ON CONFLICT(aid, metric) DO UPDATE SET count = count + excluded.count,"
                      + " updated_at = excluded.updated_at";
            try (PreparedStatement statement = connection.prepareStatement(upsert)) {
                statement.setLong(1, aid);
                statement.setString(2, metric);
                statement.setLong(3, delta);
                statement.setLong(4, now());
                statement.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public CompletableFuture<Map<Long, Map<String, Long>>> stats() {
        return submit(connection -> {
            Map<Long, Map<String, Long>> out = new HashMap<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT aid, metric, count FROM " + prefix + "stat");
                 ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    out.computeIfAbsent(result.getLong("aid"), key -> new LinkedHashMap<>())
                            .put(result.getString("metric"), result.getLong("count"));
                }
            }
            return out;
        });
    }

    @Override
    public CompletableFuture<Long> revision() {
        return submit(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT v FROM " + prefix + "meta WHERE k = ?")) {
                statement.setString(1, "revision");
                try (ResultSet result = statement.executeQuery()) {
                    if (result.next()) {
                        try {
                            return Long.parseLong(result.getString(1));
                        } catch (NumberFormatException ignored) {
                            return 0L;
                        }
                    }
                }
            }
            return 0L;
        });
    }

    @Override
    public CompletableFuture<Void> bumpRevision() {
        return submit(connection -> {
            String upsert = mysql
                    ? "INSERT INTO " + prefix + "meta (k, v) VALUES (?, ?) ON DUPLICATE KEY UPDATE v = VALUES(v)"
                    : "INSERT INTO " + prefix + "meta (k, v) VALUES (?, ?) ON CONFLICT(k) DO UPDATE SET v = excluded.v";
            try (PreparedStatement statement = connection.prepareStatement(upsert)) {
                statement.setString(1, "revision");
                statement.setString(2, Long.toString(System.currentTimeMillis()));
                statement.executeUpdate();
            }
            return null;
        });
    }

    /** 清空自增序列，让迁移后的 aid 从 1 重新开始。 */
    private void resetSequence(Connection connection) {
        try {
            if (mysql) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("ALTER TABLE " + prefix + "item AUTO_INCREMENT = 1");
                }
            } else {
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM sqlite_sequence WHERE name = ?")) {
                    statement.setString(1, prefix + "item");
                    statement.executeUpdate();
                }
            }
        } catch (SQLException ignored) {
            // 序列重置失败不影响功能（显式 aid 写入仍然是正确的）
        }
    }

    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5L, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("数据库线程未在 5 秒内结束，强制关闭");
                executor.shutdownNow();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
        closeQuietly();
    }

    // ---------------------------------------------------------------- 内部实现

    private void addMembership(Connection connection, String library, long aid, long now) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO " + prefix + "library_item (library, aid, added_at) VALUES (?, ?, ?)")) {
            statement.setString(1, library);
            statement.setLong(2, aid);
            statement.setLong(3, now);
            statement.executeUpdate();
        }
    }

    private void deleteOrphans(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "DELETE FROM " + prefix + "item WHERE NOT EXISTS"
                        + " (SELECT 1 FROM " + prefix + "library_item li WHERE li.aid = " + prefix + "item.aid)")) {
            statement.executeUpdate();
        }
    }

    private AitItem map(ResultSet result, String library) throws SQLException {
        return new AitItem(
                result.getLong("aid"),
                library,
                result.getString("item_key"),
                result.getString("material"),
                result.getString("display_name"),
                LoreCodec.decode(result.getString("lore")),
                result.getInt("amount"),
                result.getLong("expire_at"),
                result.getBytes("item_data"),
                result.getString("mm_item"),
                result.getLong("created_at"),
                dev.astra.items.util.SkillCodec.decode(safeString(result, "skills"))
        );
    }

    private String safeString(ResultSet result, String column) {
        try {
            return result.getString(column);
        } catch (SQLException error) {
            return null;
        }
    }

    private interface SqlWork<T> {
        T run(Connection connection) throws SQLException;
    }

    private interface TxWork<T> {
        T run(Connection connection) throws SQLException;
    }

    private <T> T tx(Connection connection, TxWork<T> work) throws SQLException {
        boolean previous = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            T value = work.run(connection);
            connection.commit();
            return value;
        } catch (SQLException | RuntimeException error) {
            try {
                connection.rollback();
            } catch (SQLException ignored) {
                // 回滚失败时保留原异常
            }
            throw error;
        } finally {
            try {
                connection.setAutoCommit(previous);
            } catch (SQLException ignored) {
                // 忽略恢复失败；连接已被标记并由后续重连处理
            }
        }
    }

    private <T> CompletableFuture<T> submit(SqlWork<T> work) {
        CompletableFuture<T> future = new CompletableFuture<>();
        try {
            executor.execute(() -> {
                try {
                    T value;
                    try {
                        value = work.run(connection());
                    } catch (SQLException first) {
                        if (!isConnectionError(first)) {
                            throw first;
                        }
                        plugin.getLogger().warning("数据库连接异常，尝试重连后重试一次: " + first.getMessage());
                        closeQuietly();
                        value = work.run(connection());
                    }
                    future.complete(value);
                } catch (Throwable error) {
                    plugin.getLogger().severe("数据库操作失败: " + error.getMessage());
                    future.completeExceptionally(error);
                }
            });
        } catch (RuntimeException rejected) {
            future.completeExceptionally(rejected);
        }
        return future;
    }

    private Connection connection() throws SQLException {
        Connection current = connection;
        if (current != null && !current.isClosed() && current.isValid(3)) {
            return current;
        }
        synchronized (this) {
            if (connection != null && !connection.isClosed() && connection.isValid(3)) {
                return connection;
            }
            connection = open();
            return connection;
        }
    }

    private Connection open() throws SQLException {
        if (mysql) {
            Properties properties = new Properties();
            if (username != null && !username.isEmpty()) {
                properties.setProperty("user", username);
            }
            if (password != null && !password.isEmpty()) {
                properties.setProperty("password", password);
            }
            return DriverManager.getConnection(url, properties);
        }
        Connection created = DriverManager.getConnection(url);
        try (Statement statement = created.createStatement()) {
            statement.execute("PRAGMA journal_mode=WAL");
            statement.execute("PRAGMA synchronous=NORMAL");
            statement.execute("PRAGMA busy_timeout=5000");
            statement.execute("PRAGMA foreign_keys=ON");
        }
        return created;
    }

    private void closeQuietly() {
        Connection current = connection;
        connection = null;
        if (current != null) {
            try {
                current.close();
            } catch (SQLException ignored) {
                // 关闭失败无需处理
            }
        }
    }

    private static boolean isDuplicate(SQLException ex) {
        String state = ex.getSQLState();
        return state != null && state.startsWith("23");
    }

    private static boolean isConnectionError(SQLException ex) {
        String state = ex.getSQLState();
        if (state != null && state.startsWith("08")) {
            return true;
        }
        String message = ex.getMessage();
        return message != null && (message.contains("database is closed")
                || message.contains("Connection is closed")
                || message.contains("No operations allowed"));
    }

    private static long now() {
        return System.currentTimeMillis() / 1000L;
    }
}
