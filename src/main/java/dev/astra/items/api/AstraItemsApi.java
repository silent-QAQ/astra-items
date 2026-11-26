package dev.astra.items.api;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * AstraItems 对外 API（其它插件通过 {@link AstraItemsApiProvider#get()} 或
 * Bukkit ServicesManager 获取）。
 *
 * <p>约定：
 * <ul>
 *   <li>返回 {@link CompletableFuture} 的方法内部已切到存储线程，回调可能在异步线程完成；</li>
 *   <li>{@link ItemStack} / {@link Player} 相关方法必须在服务端线程（Folia 为实体/区域线程）调用；</li>
 *   <li>所有写操作都会写审计日志与统计（若开启）。</li>
 * </ul>
 */
public interface AstraItemsApi {

    String pluginVersion();

    String storageType();

    /** 能力表：feature -> 是否可用（供其它插件探测，避免硬编码版本号）。 */
    Map<String, Object> capabilities();

    // ------------------------------------------------------------- 库

    List<ApiLibrary> libraries();

    Optional<ApiLibrary> library(String name);

    CompletableFuture<ApiResult> createLibrary(String name, String title);

    CompletableFuture<ApiResult> deleteLibrary(String name);

    // ------------------------------------------------------------- 模板

    List<ApiItem> items();

    List<ApiItem> items(String library);

    Optional<ApiItem> item(long aid);

    Optional<ApiItem> item(String keyOrName);

    CompletableFuture<ApiResult> createItem(ApiItemDraft draft);

    CompletableFuture<ApiResult> updateItem(ApiItem item);

    CompletableFuture<ApiResult> deleteItem(long aid);

    CompletableFuture<ApiResult> copyItem(long aid, String newKey, String library);

    CompletableFuture<ApiResult> renameItem(long aid, String newKey);

    CompletableFuture<ApiResult> moveItem(long aid, String from, String to);

    CompletableFuture<ApiResult> joinLibrary(long aid, String library);

    CompletableFuture<ApiResult> leaveLibrary(long aid, String library);

    /** 用一件 ItemStack 覆盖模板内容（等价 /ait items update hand）。 */
    CompletableFuture<ApiResult> uploadFromStack(String library, String key, ItemStack stack, long expireSeconds);

    // ------------------------------------------------------------- 生成/发放

    ItemStack build(long aid, Player viewer, long expireOverrideSeconds, UUID owner);

    CompletableFuture<ApiResult> give(Player player, long aid, int amount, long expireSeconds);

    CompletableFuture<ApiResult> give(Player player, String keyOrName, int amount, long expireSeconds);

    CompletableFuture<ApiResult> drop(Location location, long aid, int amount, UUID owner);

    CompletableFuture<ApiResult> dropLibrary(Location location, String library, UUID owner);

    // ------------------------------------------------------------- 统计

    CompletableFuture<Map<Long, Map<String, Long>>> stats();

    CompletableFuture<List<ApiStat>> top(String metric, int limit);

    /** 手动累加统计（例如其它插件实现“使用”时调用）。 */
    void count(long aid, String metric);

    // ------------------------------------------------------------- 运维

    CompletableFuture<Path> backup(String tag);

    List<Path> backups();

    List<String> validate();

    void audit(String actor, String action, String target, String detail);

    List<String> verify(List<Player> players);

    boolean openGui(Player player, String library);

    boolean openGui(Player player, String library, int page);

    CompletableFuture<Integer> importMythic(String library);

    CompletableFuture<Void> reload();

    // ------------------------------------------------------------- 物品工具

    long aidOf(ItemStack stack);

    String keyOf(ItemStack stack);

    UUID ownerOf(ItemStack stack);

    long expireOf(ItemStack stack);

    boolean isAit(ItemStack stack);
}
