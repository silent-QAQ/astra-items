package dev.astra.items.hook;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.astra.items.AstraItems;
import dev.astra.items.model.AitItem;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 只读查询 + 发放接口（JDK 自带 HttpServer，无额外依赖）。
 * 鉴权：Authorization: Bearer <token> 或 ?token=<token>；
 * 发放使用 POST /api/give?player=&item=&amount=，返回 accepted。
 */
public final class HttpApi implements AutoCloseable {
    private final AstraItems plugin;
    private final String bind;
    private final int port;
    private final String token;
    private final boolean readOnly;

    private HttpServer server;
    private ExecutorService executor;

    public HttpApi(AstraItems plugin, String bind, int port, String token, boolean readOnly) {
        this.plugin = plugin;
        this.bind = bind == null || bind.isBlank() ? "127.0.0.1" : bind;
        this.port = port <= 0 || port > 65535 ? 8765 : port;
        this.token = token == null ? "" : token.trim();
        this.readOnly = readOnly;
    }

    public synchronized void start() throws IOException {
        if (server != null) {
            return;
        }
        if (token.isEmpty()) {
            throw new IOException("api.token 为空，拒绝启动 HTTP API");
        }
        server = HttpServer.create(new InetSocketAddress(bind, port), 0);
        executor = Executors.newFixedThreadPool(4, task -> {
            Thread thread = new Thread(task, "AstraItems-HTTP");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.createContext("/api/health", guarded(this::health));
        server.createContext("/api/libraries", guarded(this::libraries));
        server.createContext("/api/items", guarded(this::items));
        server.createContext("/api/item", guarded(this::item));
        server.createContext("/api/stats", guarded(this::stats));
        server.createContext("/api/give", guarded(this::give));
        server.createContext("/api/capabilities", guarded(this::capabilities));
        server.createContext("/api/item/create", guarded(this::createItem));
        server.createContext("/api/item/update", guarded(this::updateItem));
        server.createContext("/api/item/delete", guarded(this::deleteItem));
        server.createContext("/api/library/create", guarded(this::createLibrary));
        server.createContext("/api/library/delete", guarded(this::deleteLibrary));
        server.createContext("/api/drop", guarded(this::drop));
        server.createContext("/api/reload", guarded(this::reload));
        server.createContext("/api/backup", guarded(this::backup));
        server.start();
        plugin.getLogger().info("HTTP API 已启动：http://" + bind + ":" + port + "/api/health");
    }

    public boolean running() {
        return server != null;
    }

    public String url() {
        return "http://" + bind + ":" + port + "/api/health";
    }

    @Override
    public synchronized void close() {
        if (server != null) {
            server.stop(1);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    // ------------------------------------------------------------- 路由

    private void health(HttpExchange exchange) throws IOException {
        json(exchange, 200, map(
                "ok", true,
                "version", plugin.getDescription().getVersion(),
                "storage", plugin.storageType(),
                "libraries", plugin.items().libraries().size(),
                "items", plugin.items().allItems().size()));
    }

    private void libraries(HttpExchange exchange) throws IOException {
        List<Object> out = new ArrayList<>();
        for (var library : plugin.items().libraries()) {
            out.add(map("name", library.name(), "title", library.title(),
                    "items", plugin.items().items(library.name()).size()));
        }
        json(exchange, 200, out);
    }

    private void items(HttpExchange exchange) throws IOException {
        Map<String, String> query = query(exchange);
        String library = query.get("library");
        int page = parseInt(query.get("page"), 1);
        int size = Math.min(200, Math.max(1, parseInt(query.get("size"), 50)));
        List<AitItem> all = library == null || library.isBlank()
                ? plugin.items().allItems()
                : plugin.items().items(library);
        int pages = Math.max(1, (all.size() + size - 1) / size);
        int current = Math.min(Math.max(1, page), pages);
        int from = (current - 1) * size;
        int to = Math.min(all.size(), from + size);
        List<Object> out = new ArrayList<>();
        for (int index = from; index < to; index++) {
            out.add(itemJson(all.get(index)));
        }
        json(exchange, 200, map("page", current, "pages", pages, "total", all.size(), "items", out));
    }

    private void item(HttpExchange exchange) throws IOException {
        Map<String, String> query = query(exchange);
        Optional<AitItem> found = Optional.empty();
        String aid = query.get("aid");
        if (aid != null && !aid.isBlank()) {
            try {
                found = Optional.ofNullable(plugin.items().byAid(Long.parseLong(aid.trim())));
            } catch (NumberFormatException ignored) {
                // 交给下面按名字查
            }
        }
        if (found.isEmpty()) {
            String key = query.get("key");
            if (key != null && !key.isBlank()) {
                found = Optional.ofNullable(plugin.items().byKey(key.trim()));
            }
        }
        if (found.isEmpty()) {
            String token = query.get("id");
            if (token != null && !token.isBlank()) {
                found = plugin.items().resolve(token.trim());
            }
        }
        if (found.isEmpty()) {
            json(exchange, 404, map("ok", false, "error", "item not found"));
            return;
        }
        json(exchange, 200, itemJson(found.get()));
    }

    private void stats(HttpExchange exchange) throws IOException {
        Map<String, String> query = query(exchange);
        String metric = query.getOrDefault("metric", "give");
        int limit = Math.min(100, Math.max(1, parseInt(query.get("limit"), 10)));
        Map<Long, Map<String, Long>> stats;
        try {
            stats = plugin.storage().stats().get(5L, TimeUnit.SECONDS);
        } catch (Exception error) {
            json(exchange, 503, map("ok", false, "error", "stats unavailable: " + error.getMessage()));
            return;
        }
        List<Map.Entry<Long, Long>> ranked = new ArrayList<>();
        stats.forEach((aid, metrics) -> {
            Long value = metrics.get(metric);
            if (value != null) {
                ranked.add(Map.entry(aid, value));
            }
        });
        ranked.sort((left, right) -> Long.compare(right.getValue(), left.getValue()));
        List<Object> out = new ArrayList<>();
        for (int index = 0; index < Math.min(limit, ranked.size()); index++) {
            Map.Entry<Long, Long> entry = ranked.get(index);
            AitItem item = plugin.items().byAid(entry.getKey());
            out.add(map("aid", entry.getKey(), "key", item == null ? "" : item.key(),
                    "name", item == null ? "" : item.displayName(), "count", entry.getValue()));
        }
        json(exchange, 200, map("metric", metric, "items", out));
    }

    private void capabilities(HttpExchange exchange) throws IOException {
        json(exchange, 200, map("ok", true, "readOnly", readOnly,
                "capabilities", plugin.api().capabilities()));
    }

    private boolean requireWrite(HttpExchange exchange) throws IOException {
        if (readOnly) {
            json(exchange, 403, map("ok", false, "error", "api.read-only is enabled"));
            return false;
        }
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            json(exchange, 405, map("ok", false, "error", "POST required"));
            return false;
        }
        return true;
    }

    private static List<String> loreParam(Map<String, String> query) {
        String raw = query.get("lore");
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return List.of(raw.split("\\|"));
    }

    private static long longParam(Map<String, String> query, String key, long fallback) {
        try {
            return Long.parseLong(query.getOrDefault(key, Long.toString(fallback)).trim());
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    private void createItem(HttpExchange exchange) throws IOException {
        if (!requireWrite(exchange)) {
            return;
        }
        Map<String, String> query = query(exchange);
        String library = query.get("library");
        String key = query.get("key");
        String material = query.getOrDefault("material", "STONE");
        if (library == null || key == null) {
            json(exchange, 400, map("ok", false, "error", "library and key are required"));
            return;
        }
        dev.astra.items.api.ApiItemDraft draft = new dev.astra.items.api.ApiItemDraft(library, key, material,
                query.getOrDefault("name", ""), loreParam(query),
                parseInt(query.get("amount"), 1), longParam(query, "expire", 0L),
                query.getOrDefault("mm", ""));
        try {
            var result = plugin.api().createItem(draft).get(8L, TimeUnit.SECONDS);
            if (result.ok()) {
                plugin.audit().log("HTTP", "item-create", key, "aid=" + result.aid() + " library=" + library);
            }
            json(exchange, result.ok() ? 200 : 400, map("ok", result.ok(), "message", result.message(),
                    "aid", result.aid()));
        } catch (Exception error) {
            json(exchange, 500, map("ok", false, "error", String.valueOf(error.getMessage())));
        }
    }

    private void updateItem(HttpExchange exchange) throws IOException {
        if (!requireWrite(exchange)) {
            return;
        }
        Map<String, String> query = query(exchange);
        long aid = longParam(query, "aid", 0L);
        var existing = plugin.api().item(aid);
        if (existing.isEmpty()) {
            json(exchange, 404, map("ok", false, "error", "item not found"));
            return;
        }
        var item = existing.get();
        var updated = new dev.astra.items.api.ApiItem(item.aid(), item.library(),
                query.getOrDefault("key", item.key()),
                query.getOrDefault("material", item.material()),
                query.getOrDefault("name", item.displayName()),
                query.containsKey("lore") ? loreParam(query) : item.lore(),
                parseInt(query.get("amount"), item.amount()),
                longParam(query, "expire", item.expireAt()),
                query.getOrDefault("mm", item.mmItem()), item.hasData(), item.createdAt());
        try {
            if (query.containsKey("key") && !query.get("key").equals(item.key())) {
                var renamed = plugin.api().renameItem(aid, query.get("key")).get(8L, TimeUnit.SECONDS);
                if (!renamed.ok()) {
                    json(exchange, 400, map("ok", false, "message", renamed.message()));
                    return;
                }
            }
            var result = plugin.api().updateItem(updated).get(8L, TimeUnit.SECONDS);
            if (result.ok()) {
                plugin.audit().log("HTTP", "item-update", item.key(), "aid=" + aid);
            }
            json(exchange, result.ok() ? 200 : 400, map("ok", result.ok(), "message", result.message()));
        } catch (Exception error) {
            json(exchange, 500, map("ok", false, "error", String.valueOf(error.getMessage())));
        }
    }

    private void deleteItem(HttpExchange exchange) throws IOException {
        if (!requireWrite(exchange)) {
            return;
        }
        long aid = longParam(query(exchange), "aid", 0L);
        try {
            var result = plugin.api().deleteItem(aid).get(8L, TimeUnit.SECONDS);
            if (result.ok()) {
                plugin.audit().log("HTTP", "item-delete", Long.toString(aid), "aid=" + aid);
            }
            json(exchange, result.ok() ? 200 : 404, map("ok", result.ok(), "message", result.message()));
        } catch (Exception error) {
            json(exchange, 500, map("ok", false, "error", String.valueOf(error.getMessage())));
        }
    }

    private void createLibrary(HttpExchange exchange) throws IOException {
        if (!requireWrite(exchange)) {
            return;
        }
        Map<String, String> query = query(exchange);
        String name = query.get("name");
        if (name == null) {
            json(exchange, 400, map("ok", false, "error", "name is required"));
            return;
        }
        try {
            var result = plugin.api().createLibrary(name, query.getOrDefault("title", name))
                    .get(8L, TimeUnit.SECONDS);
            if (result.ok()) {
                plugin.audit().log("HTTP", "library-create", name, "");
            }
            json(exchange, result.ok() ? 200 : 400, map("ok", result.ok(), "message", result.message()));
        } catch (Exception error) {
            json(exchange, 500, map("ok", false, "error", String.valueOf(error.getMessage())));
        }
    }

    private void deleteLibrary(HttpExchange exchange) throws IOException {
        if (!requireWrite(exchange)) {
            return;
        }
        String name = query(exchange).get("name");
        if (name == null) {
            json(exchange, 400, map("ok", false, "error", "name is required"));
            return;
        }
        try {
            var result = plugin.api().deleteLibrary(name).get(8L, TimeUnit.SECONDS);
            if (result.ok()) {
                plugin.audit().log("HTTP", "library-delete", name, "");
            }
            json(exchange, result.ok() ? 200 : 404, map("ok", result.ok(), "message", result.message()));
        } catch (Exception error) {
            json(exchange, 500, map("ok", false, "error", String.valueOf(error.getMessage())));
        }
    }

    private void drop(HttpExchange exchange) throws IOException {
        if (!requireWrite(exchange)) {
            return;
        }
        Map<String, String> query = query(exchange);
        String itemToken = query.get("item");
        if (itemToken == null) {
            json(exchange, 400, map("ok", false, "error", "item is required"));
            return;
        }
        var resolved = plugin.items().resolve(itemToken);
        if (resolved.isEmpty()) {
            json(exchange, 404, map("ok", false, "error", "item not found"));
            return;
        }
        var world = Bukkit.getWorld(query.getOrDefault("world", "world"));
        if (world == null) {
            world = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
        }
        if (world == null) {
            json(exchange, 400, map("ok", false, "error", "world not loaded"));
            return;
        }
        double x = longParam(query, "x", 0L);
        double y = longParam(query, "y", 64L);
        double z = longParam(query, "z", 0L);
        org.bukkit.Location location = new org.bukkit.Location(world, x, y, z);
        try {
            var result = plugin.api().drop(location, resolved.get().aid(),
                    parseInt(query.get("amount"), 1), null).get(8L, TimeUnit.SECONDS);
            if (result.ok()) {
                plugin.audit().log("HTTP", "drop", resolved.get().key(),
                        world.getName() + " " + (long) x + "," + (long) y + "," + (long) z);
            }
            json(exchange, 200, map("ok", result.ok(), "aid", resolved.get().aid(),
                    "world", world.getName()));
        } catch (Exception error) {
            json(exchange, 500, map("ok", false, "error", String.valueOf(error.getMessage())));
        }
    }

    private void reload(HttpExchange exchange) throws IOException {
        if (!requireWrite(exchange)) {
            return;
        }
        try {
            plugin.api().reload().get(15L, TimeUnit.SECONDS);
            plugin.audit().log("HTTP", "reload", "-", "");
            json(exchange, 200, map("ok", true, "message", "reloaded"));
        } catch (Exception error) {
            json(exchange, 500, map("ok", false, "error", String.valueOf(error.getMessage())));
        }
    }

    private void backup(HttpExchange exchange) throws IOException {
        if (!requireWrite(exchange)) {
            return;
        }
        try {
            var path = plugin.api().backup(query(exchange).getOrDefault("tag", "http"))
                    .get(20L, TimeUnit.SECONDS);
            plugin.audit().log("HTTP", "backup", path.getFileName().toString(),
                    "tag=" + query(exchange).getOrDefault("tag", "http"));
            json(exchange, 200, map("ok", true, "file", path.getFileName().toString(),
                    "path", path.toString()));
        } catch (Exception error) {
            json(exchange, 500, map("ok", false, "error", String.valueOf(error.getMessage())));
        }
    }

    private void give(HttpExchange exchange) throws IOException {
        if (!requireWrite(exchange)) {
            return;
        }
        Map<String, String> query = query(exchange);
        String playerName = query.get("player");
        String itemToken = query.get("item");
        int amount = Math.max(1, Math.min(64, parseInt(query.get("amount"), 1)));
        if (playerName == null || itemToken == null) {
            json(exchange, 400, map("ok", false, "error", "player and item are required"));
            return;
        }
        Optional<AitItem> resolved = plugin.items().resolve(itemToken);
        if (resolved.isEmpty()) {
            json(exchange, 404, map("ok", false, "error", "item not found"));
            return;
        }
        Player player = Bukkit.getPlayerExact(playerName);
        if (player == null || !player.isOnline()) {
            json(exchange, 404, map("ok", false, "error", "player offline"));
            return;
        }
        AitItem template = resolved.get();
        plugin.schedulers().entity(player, () -> {
            ItemStack stack = plugin.items().build(template, player, -1L, null);
            if (stack == null) {
                return;
            }
            stack.setAmount(Math.min(stack.getMaxStackSize(), amount));
            player.getInventory().addItem(stack).forEach((slot, left) ->
                    player.getWorld().dropItemNaturally(player.getLocation(), left));
            plugin.items().count(template.aid(), "give");
            plugin.audit().log("HTTP", "give", playerName, template.key() + " x" + amount);
        });
        json(exchange, 200, map("ok", true, "accepted", true, "player", playerName,
                "item", template.key(), "aid", template.aid(), "amount", amount));
    }

    // ------------------------------------------------------------- 工具

    private Map<String, Object> itemJson(AitItem item) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("aid", item.aid());
        out.put("library", item.library());
        out.put("key", item.key());
        out.put("material", item.material());
        out.put("name", item.displayName());
        out.put("amount", item.amount());
        out.put("expireAt", item.expireAt());
        out.put("mmItem", item.mmItem());
        out.put("lore", item.lore());
        return out;
    }

    private com.sun.net.httpserver.HttpHandler guarded(Handler handler) {
        return exchange -> {
            try {
                if (!authorized(exchange)) {
                    json(exchange, 401, map("ok", false, "error", "unauthorized"));
                    return;
                }
                handler.handle(exchange);
            } catch (Exception error) {
                try {
                    json(exchange, 500, map("ok", false, "error", String.valueOf(error.getMessage())));
                } catch (IOException ignored) {
                    // 客户端已断开
                }
            } finally {
                exchange.close();
            }
        };
    }

    private boolean authorized(HttpExchange exchange) {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return token.equals(header.substring(7).trim());
        }
        String provided = query(exchange).get("token");
        return token.equals(provided);
    }

    private interface Handler {
        void handle(HttpExchange exchange) throws Exception;
    }

    private static void json(HttpExchange exchange, int code, Object value) throws IOException {
        byte[] body = toJson(value).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(code, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private static Map<String, String> query(HttpExchange exchange) {
        Map<String, String> out = new HashMap<>();
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String pair : raw.split("&")) {
            int split = pair.indexOf('=');
            if (split <= 0) {
                continue;
            }
            String key = URLDecoder.decode(pair.substring(0, split), StandardCharsets.UTF_8);
            String value = URLDecoder.decode(pair.substring(split + 1), StandardCharsets.UTF_8);
            out.put(key, value);
        }
        return out;
    }

    private static int parseInt(String text, int fallback) {
        if (text == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            out.put(String.valueOf(pairs[index]), pairs[index + 1]);
        }
        return out;
    }

    private static String toJson(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof String text) {
            return quote(text);
        }
        if (value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        if (value instanceof Map<?, ?> map) {
            StringBuilder out = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) {
                    out.append(',');
                }
                out.append(quote(String.valueOf(entry.getKey()))).append(':').append(toJson(entry.getValue()));
                first = false;
            }
            return out.append('}').toString();
        }
        if (value instanceof Iterable<?> iterable) {
            StringBuilder out = new StringBuilder("[");
            boolean first = true;
            for (Object element : iterable) {
                if (!first) {
                    out.append(',');
                }
                out.append(toJson(element));
                first = false;
            }
            return out.append(']').toString();
        }
        return quote(String.valueOf(value));
    }

    private static String quote(String text) {
        StringBuilder out = new StringBuilder(text.length() + 2).append('"');
        for (int index = 0; index < text.length(); index++) {
            char ch = text.charAt(index);
            switch (ch) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (ch < 0x20) {
                        out.append(String.format("\\u%04x", (int) ch));
                    } else {
                        out.append(ch);
                    }
                }
            }
        }
        return out.append('"').toString();
    }
}
