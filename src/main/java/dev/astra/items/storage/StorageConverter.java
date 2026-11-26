package dev.astra.items.storage;

import dev.astra.items.model.AitItem;
import dev.astra.items.model.Library;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * 在两种存储后端之间复制数据：保留 aid 全局身份、库元数据与多库成员关系。
 * 调用方负责先清空目标（如需覆盖）并在结束后关闭源存储。
 */
public final class StorageConverter {
    private StorageConverter() {
    }

    /** 复制结果统计。 */
    public record Result(int libraries, int items, int memberships) {
    }

    public static CompletableFuture<Result> copy(Storage from, Storage to, Consumer<String> log) {
        return from.libraries().thenCompose(libraries -> {
            CompletableFuture<int[]> counters = CompletableFuture.completedFuture(new int[]{0, 0, 0});
            Set<Long> inserted = new HashSet<>();
            CompletableFuture<int[]> chain = counters;
            for (Library library : libraries) {
                String name = library.name();
                chain = chain.thenCompose(acc -> to.createLibrary(name, library.displayTitle())
                        .thenCompose(ignored -> from.items(name))
                        .thenCompose(list -> copyItems(to, list, name, inserted, acc, log)));
            }
            return chain.thenApply(acc -> new Result(acc[0], acc[1], acc[2]));
        });
    }

    private static CompletableFuture<int[]> copyItems(Storage to, List<AitItem> list, String library,
                                                      Set<Long> inserted, int[] acc, Consumer<String> log) {
        CompletableFuture<int[]> chain = CompletableFuture.completedFuture(acc);
        for (AitItem item : list) {
            chain = chain.thenCompose(current -> {
                if (inserted.add(item.aid())) {
                    AitItem copy = new AitItem(item.aid(), library, item.key(), item.material(), item.displayName(),
                            item.lore(), item.amount(), item.expireAt(), item.data(), item.mmItem(),
                            item.createdAt());
                    return to.insert(copy, library).thenApply(stored -> {
                        current[1]++;
                        current[2]++;
                        return current;
                    });
                }
                return to.addToLibrary(library, item.aid()).thenApply(added -> {
                    if (added) {
                        current[2]++;
                    }
                    return current;
                });
            });
        }
        return chain.thenApply(current -> {
            current[0]++;
            log.accept("已迁移库 " + library + "（" + list.size() + " 个模板引用）");
            return current;
        });
    }
}
