package dev.astra.items.api;

import java.util.List;

/**
 * 新建模板草稿。
 *
 * @param expireSeconds 相对现在的有效期秒数，0 表示永久
 */
public record ApiItemDraft(String library, String key, String material, String displayName,
                           List<String> lore, int amount, long expireSeconds, String mmItem) {

    public ApiItemDraft {
        lore = lore == null ? List.of() : List.copyOf(lore);
    }

    public static ApiItemDraft simple(String library, String key, String material) {
        return new ApiItemDraft(library, key, material, "", List.of(), 1, 0L, "");
    }
}
