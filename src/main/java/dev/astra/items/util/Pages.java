package dev.astra.items.util;

import java.util.ArrayList;
import java.util.List;

/** 分页工具，页码内部统一为 0 起。 */
public final class Pages {
    private Pages() {
    }

    public static int pageCount(int total, int perPage) {
        if (perPage <= 0 || total <= 0) {
            return 1;
        }
        return (total + perPage - 1) / perPage;
    }

    public static int clampPage(int page, int total, int perPage) {
        int max = pageCount(total, perPage);
        if (page < 0) {
            return 0;
        }
        if (page >= max) {
            return max - 1;
        }
        return page;
    }

    public static <T> List<T> slice(List<T> all, int page, int perPage) {
        if (all == null || all.isEmpty() || perPage <= 0) {
            return List.of();
        }
        int from = Math.max(0, page) * perPage;
        if (from >= all.size()) {
            return List.of();
        }
        int to = Math.min(all.size(), from + perPage);
        return new ArrayList<>(all.subList(from, to));
    }
}
