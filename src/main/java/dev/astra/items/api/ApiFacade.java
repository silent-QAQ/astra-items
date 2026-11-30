package dev.astra.items.api;

import dev.astra.items.AstraItems;
import dev.astra.items.model.AitItem;
import dev.astra.items.model.ItemTag;
import dev.astra.items.util.Numbers;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** {@link AstraItemsApi} 的默认实现：全部转调插件内部服务。 */
public final class ApiFacade implements AstraItemsApi {
    private final AstraItems plugin;

    public ApiFacade(AstraItems plugin) {
        this.plugin = plugin;
    }

    @Override
    public String pluginVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public String storageType() {
        return plugin.storageType();
    }

    @Override
    public Map<String, Object> capabilities() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("version", pluginVersion());
        out.put("storage", storageType());
        out.put("folia", plugin.schedulers().isFolia());
        out.put("libraries", libraries().size());
        out.put("items", items().size());
        out.put("gui", true);
        out.put("stats", true);
        out.put("backup", plugin.backup() != null);
        out.put("audit", plugin.audit() != null && plugin.audit().enabled());
        out.put("sync", plugin.config().syncEnabled());
        out.put("api", plugin.httpApi() != null && plugin.httpApi().running());
        out.put("mythic", plugin.mythic() != null && plugin.mythic().available());
        out.put("papi", plugin.getServer().getPluginManager().getPlugin("PlaceholderAPI") != null);
        out.put("legendcore", plugin.getServer().getPluginManager().getPlugin("LegendCore") != null);
        out.put("security", plugin.config().serialEnabled());
        out.put("skills", plugin.config().skillsEnabled());
        out.put("readOnlyHttp", plugin.config().apiReadOnly());
        return out;
    }

    // ------------------------------------------------------------- 库

    @Override
    public List<ApiLibrary> libraries() {
        List<ApiLibrary> out = new ArrayList<>();
        for (var library : plugin.items().libraries()) {
            out.add(new ApiLibrary(library.name(), library.title(), library.createdAt(),
                    plugin.items().items(library.name()).size()));
        }
        return out;
    }

    @Override
    public Optional<ApiLibrary> library(String name) {
        return plugin.items().library(name)
                .map(library -> new ApiLibrary(library.name(), library.title(), library.createdAt(),
                        plugin.items().items(library.name()).size()));
    }

    @Override
    public CompletableFuture<ApiResult> createLibrary(String name, String title) {
        return plugin.items().createLibrary(name, title).thenApply(created -> created
                ? ApiResult.success("library created: " + name)
                : ApiResult.failure("library already exists or invalid: " + name));
    }

    @Override
    public CompletableFuture<ApiResult> deleteLibrary(String name) {
        return plugin.items().deleteLibrary(name).thenApply(deleted -> deleted
                ? ApiResult.success("library deleted: " + name)
                : ApiResult.failure("library not found: " + name));
    }

    // ------------------------------------------------------------- 模板

    @Override
    public List<ApiItem> items() {
        List<ApiItem> out = new ArrayList<>();
        for (AitItem item : plugin.items().allItems()) {
            out.add(ApiItem.from(item));
        }
        return out;
    }

    @Override
    public List<ApiItem> items(String library) {
        List<ApiItem> out = new ArrayList<>();
        for (AitItem item : plugin.items().items(library)) {
            out.add(ApiItem.from(item));
        }
        return out;
    }

    @Override
    public Optional<ApiItem> item(long aid) {
        return Optional.ofNullable(ApiItem.from(plugin.items().byAid(aid)));
    }

    @Override
    public Optional<ApiItem> item(String keyOrName) {
        return plugin.items().resolve(keyOrName).map(ApiItem::from);
    }

    @Override
    public CompletableFuture<ApiResult> createItem(ApiItemDraft draft) {
        if (draft == null || draft.library() == null || draft.key() == null) {
            return CompletableFuture.completedFuture(ApiResult.failure("draft/library/key is required"));
        }
        if (plugin.items().byKey(draft.key()) != null) {
            return CompletableFuture.completedFuture(ApiResult.failure("key exists: " + draft.key()));
        }
        long expireAt = draft.expireSeconds() > 0L
                ? System.currentTimeMillis() / 1000L + draft.expireSeconds() : 0L;
        AitItem item = new AitItem(0L, draft.library(), draft.key(), draft.material(), draft.displayName(),
                draft.lore(), draft.amount(), expireAt, null, draft.mmItem(),
                System.currentTimeMillis() / 1000L);
        return plugin.items().create(item).thenApply(created ->
                ApiResult.success("item created", created.aid()));
    }

    @Override
    public CompletableFuture<ApiResult> updateItem(ApiItem item) {
        AitItem existing = item == null ? null : plugin.items().byAid(item.aid());
        if (existing == null) {
            return CompletableFuture.completedFuture(ApiResult.failure("item not found"));
        }
        AitItem updated = existing.withContent(item.material(), item.displayName(), item.lore(),
                item.amount(), existing.data()).withExpireAt(item.expireAt());
        return plugin.items().save(updated).thenApply(saved -> saved
                ? ApiResult.success("item updated", updated.aid())
                : ApiResult.failure("update failed"));
    }

    @Override
    public CompletableFuture<ApiResult> deleteItem(long aid) {
        AitItem existing = plugin.items().byAid(aid);
        if (existing == null) {
            return CompletableFuture.completedFuture(ApiResult.failure("item not found: " + aid));
        }
        return plugin.storage().delete(aid)
                .thenCompose(unused -> plugin.items().loadAll())
                .thenApply(unused -> ApiResult.success("item deleted: " + aid, aid));
    }

    @Override
    public CompletableFuture<ApiResult> copyItem(long aid, String newKey, String library) {
        AitItem source = plugin.items().byAid(aid);
        if (source == null) {
            return CompletableFuture.completedFuture(ApiResult.failure("item not found: " + aid));
        }
        String key = dev.astra.items.item.ItemService.sanitizeKey(newKey);
        if (plugin.items().byKey(key) != null) {
            return CompletableFuture.completedFuture(ApiResult.failure("key exists: " + key));
        }
        return plugin.items().copy(source, key, library).thenApply(created ->
                ApiResult.success("item copied", created.aid()));
    }

    @Override
    public CompletableFuture<ApiResult> renameItem(long aid, String newKey) {
        AitItem item = plugin.items().byAid(aid);
        if (item == null) {
            return CompletableFuture.completedFuture(ApiResult.failure("item not found: " + aid));
        }
        String key = dev.astra.items.item.ItemService.sanitizeKey(newKey);
        AitItem conflict = plugin.items().byKey(key);
        if (conflict != null && conflict.aid() != aid) {
            return CompletableFuture.completedFuture(ApiResult.failure("key exists: " + key));
        }
        return plugin.items().rename(item, key).thenApply(done -> done
                ? ApiResult.success("item renamed", aid)
                : ApiResult.failure("rename failed"));
    }

    @Override
    public CompletableFuture<ApiResult> moveItem(long aid, String from, String to) {
        AitItem item = plugin.items().byAid(aid);
        if (item == null) {
            return CompletableFuture.completedFuture(ApiResult.failure("item not found: " + aid));
        }
        Optional<String> source = plugin.items().canonicalLibrary(from);
        Optional<String> target = plugin.items().canonicalLibrary(to);
        if (source.isEmpty() || target.isEmpty()) {
            return CompletableFuture.completedFuture(ApiResult.failure("library not found"));
        }
        return plugin.items().move(item, source.get(), target.get()).thenApply(done -> done
                ? ApiResult.success("item moved", aid)
                : ApiResult.failure("move failed"));
    }

    @Override
    public CompletableFuture<ApiResult> joinLibrary(long aid, String library) {
        return plugin.items().join(library, aid).thenApply(joined -> joined
                ? ApiResult.success("joined", aid)
                : ApiResult.failure("join failed"));
    }

    @Override
    public CompletableFuture<ApiResult> leaveLibrary(long aid, String library) {
        return plugin.items().removeFromLibrary(library, aid).thenApply(left -> left
                ? ApiResult.success("left", aid)
                : ApiResult.failure("leave failed"));
    }

    @Override
    public CompletableFuture<ApiResult> uploadFromStack(String library, String key, ItemStack stack, long expireSeconds) {
        AitItem existing = plugin.items().items(library).stream()
                .filter(item -> item.key().equalsIgnoreCase(key))
                .findFirst().orElse(null);
        if (existing == null) {
            return CompletableFuture.completedFuture(ApiResult.failure("item not found in library: " + key));
        }
        if (stack == null || stack.getType().isAir()) {
            return CompletableFuture.completedFuture(ApiResult.failure("stack is empty"));
        }
        long expireAt = expireSeconds > 0L ? System.currentTimeMillis() / 1000L + expireSeconds
                : existing.expireAt();
        return plugin.items().updateFromStack(existing, stack)
                .thenCompose(done -> plugin.items().save(existing.withExpireAt(expireAt)))
                .thenApply(done -> done ? ApiResult.success("uploaded", existing.aid())
                        : ApiResult.failure("upload failed"));
    }

    // ------------------------------------------------------------- 生成/发放

    @Override
    public ItemStack build(long aid, Player viewer, long expireOverrideSeconds, UUID owner) {
        AitItem item = plugin.items().byAid(aid);
        return item == null ? null : plugin.items().build(item, viewer, expireOverrideSeconds, owner);
    }

    @Override
    public CompletableFuture<ApiResult> give(Player player, long aid, int amount, long expireSeconds) {
        AitItem item = plugin.items().byAid(aid);
        if (item == null) {
            return CompletableFuture.completedFuture(ApiResult.failure("item not found: " + aid));
        }
        return give(player, item, amount, expireSeconds);
    }

    @Override
    public CompletableFuture<ApiResult> give(Player player, String keyOrName, int amount, long expireSeconds) {
        Optional<AitItem> item = plugin.items().resolve(keyOrName);
        if (item.isEmpty()) {
            return CompletableFuture.completedFuture(ApiResult.failure("item not found: " + keyOrName));
        }
        return give(player, item.get(), amount, expireSeconds);
    }

    private CompletableFuture<ApiResult> give(Player player, AitItem template, int amount, long expireSeconds) {
        if (player == null || !player.isOnline()) {
            return CompletableFuture.completedFuture(ApiResult.failure("player offline"));
        }
        int total = Math.max(1, amount);
        long expireOverride = expireSeconds > 0L ? expireSeconds : -1L;
        ItemStack base = plugin.items().build(template, player, expireOverride, null);
        if (base == null) {
            return CompletableFuture.completedFuture(ApiResult.failure("build failed"));
        }
        CompletableFuture<ApiResult> future = new CompletableFuture<>();
        plugin.schedulers().entity(player, () -> {
            int max = Math.max(1, base.getType().getMaxStackSize());
            int remaining = total;
            int given = 0;
            while (remaining > 0) {
                int stackAmount = Math.min(remaining, max);
                ItemStack stack = base.clone();
                stack.setAmount(stackAmount);
                Map<Integer, ItemStack> leftover = player.getInventory().addItem(stack);
                given += stackAmount - leftover.values().stream().mapToInt(ItemStack::getAmount).sum();
                leftover.values().forEach(rest -> player.getWorld().dropItem(player.getLocation(), rest));
                remaining -= stackAmount;
            }
            if (given > 0) {
                plugin.items().count(template.aid(), "give");
            }
            plugin.audit().log("API", "give", player.getName(),
                    template.key() + " x" + given + " (aid=" + template.aid() + ")");
            future.complete(given > 0 ? ApiResult.success("given", template.aid())
                    : ApiResult.failure("inventory full"));
        });
        return future;
    }

    @Override
    public CompletableFuture<ApiResult> drop(Location location, long aid, int amount, UUID owner) {
        AitItem item = plugin.items().byAid(aid);
        if (item == null) {
            return CompletableFuture.completedFuture(ApiResult.failure("item not found: " + aid));
        }
        ItemStack stack = plugin.items().build(item, null, -1L, owner);
        if (stack == null) {
            return CompletableFuture.completedFuture(ApiResult.failure("build failed"));
        }
        stack.setAmount(Math.max(1, Math.min(amount, stack.getMaxStackSize())));
        plugin.drops().drop(location, stack, owner);
        return CompletableFuture.completedFuture(ApiResult.success("dropped", aid));
    }

    @Override
    public CompletableFuture<ApiResult> dropLibrary(Location location, String library, UUID owner) {
        List<AitItem> list = plugin.items().items(library);
        if (list.isEmpty()) {
            return CompletableFuture.completedFuture(ApiResult.failure("library empty or missing: " + library));
        }
        for (AitItem item : list) {
            ItemStack stack = plugin.items().build(item, null, -1L, owner);
            if (stack != null) {
                plugin.drops().drop(location, stack, owner);
            }
        }
        return CompletableFuture.completedFuture(ApiResult.success("dropped " + list.size(), 0L));
    }

    // ------------------------------------------------------------- 统计

    @Override
    public CompletableFuture<Map<Long, Map<String, Long>>> stats() {
        return plugin.storage().stats();
    }

    @Override
    public CompletableFuture<List<ApiStat>> top(String metric, int limit) {
        return plugin.storage().stats().thenApply(stats -> {
            List<ApiStat> out = new ArrayList<>();
            stats.forEach((aid, metrics) -> {
                Long value = metrics.get(metric);
                if (value != null) {
                    AitItem item = plugin.items().byAid(aid);
                    out.add(new ApiStat(aid, item == null ? "" : item.key(),
                            item == null ? "" : item.displayName(), value));
                }
            });
            out.sort((left, right) -> Long.compare(right.count(), left.count()));
            return out.subList(0, Math.min(Math.max(1, limit), out.size()));
        });
    }

    @Override
    public void count(long aid, String metric) {
        plugin.items().count(aid, metric);
    }

    // ------------------------------------------------------------- 运维

    @Override
    public CompletableFuture<Path> backup(String tag) {
        return plugin.backup().snapshot(tag);
    }

    @Override
    public List<Path> backups() {
        return plugin.backup().list();
    }

    @Override
    public List<String> validate() {
        return plugin.items().validate();
    }

    @Override
    public void audit(String actor, String action, String target, String detail) {
        plugin.audit().log(actor, action, target, detail);
    }

    @Override
    public List<String> verify(List<Player> players) {
        return plugin.scanner() == null ? List.of() : plugin.scanner().scan(players);
    }

    @Override
    public boolean openGui(Player player, String library) {
        return openGui(player, library, 1);
    }

    @Override
    public boolean openGui(Player player, String library, int page) {
        Optional<String> canonical = plugin.items().canonicalLibrary(library);
        if (canonical.isEmpty() || player == null) {
            return false;
        }
        plugin.gui().open(player, canonical.get(), Math.max(1, page));
        return true;
    }

    @Override
    public CompletableFuture<Integer> importMythic(String library) {
        return plugin.mythic().importItems(library);
    }

    @Override
    public CompletableFuture<Void> reload() {
        return plugin.reloadEverything();
    }

    // ------------------------------------------------------------- 物品工具

    @Override
    public long aidOf(ItemStack stack) {
        return ItemTag.aidOf(stack);
    }

    @Override
    public String keyOf(ItemStack stack) {
        return ItemTag.keyOf(stack);
    }

    @Override
    public UUID ownerOf(ItemStack stack) {
        return ItemTag.ownerOf(stack);
    }

    @Override
    public long expireOf(ItemStack stack) {
        return ItemTag.expireOf(stack);
    }

    @Override
    public boolean isAit(ItemStack stack) {
        return ItemTag.isAit(stack);
    }
}
