package dev.astra.items.storage;

import dev.astra.items.model.AitItem;
import dev.astra.items.model.Library;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** 异步存储接口；所有方法在数据库线程执行，返回 CompletableFuture。 */
public interface Storage extends AutoCloseable {
    CompletableFuture<Void> init();

    CompletableFuture<List<Library>> libraries();

    CompletableFuture<Boolean> createLibrary(String name, String title);

    CompletableFuture<Boolean> deleteLibrary(String name);

    CompletableFuture<List<AitItem>> items(String library);

    CompletableFuture<AitItem> byAid(long aid);

    CompletableFuture<AitItem> byKey(String key);

    CompletableFuture<AitItem> insert(AitItem item, String library);

    CompletableFuture<Boolean> update(AitItem item);

    CompletableFuture<Boolean> addToLibrary(String library, long aid);

    /** 从库中移除；若该物品已不属于任何库，同时删除模板行。 */
    CompletableFuture<Boolean> removeFromLibrary(String library, long aid);

    CompletableFuture<Boolean> delete(long aid);

    CompletableFuture<Integer> deleteExpired(long nowSeconds);

    CompletableFuture<Long> count(String library);

    /** 全部模板数量（跨库共享的 aid 只计一次），用于迁移与状态展示。 */
    CompletableFuture<Long> countAll();

    /** 清空全部库、模板与成员关系（仅用于切换存储后的覆盖迁移）。 */
    CompletableFuture<Void> wipe();

    /** 累加某个模板的统计计数（give/drop/pickup/take）。 */
    CompletableFuture<Void> addStat(long aid, String metric, long delta);

    /** 全部统计：aid -> (metric -> count)。 */
    CompletableFuture<Map<Long, Map<String, Long>>> stats();

    /** 数据版本号（多服同步用）；YAML 返回 0（改用文件监听）。 */
    CompletableFuture<Long> revision();

    /** 写入新版本号，通知其它服务器刷新缓存。 */
    CompletableFuture<Void> bumpRevision();

    @Override
    void close();
}
