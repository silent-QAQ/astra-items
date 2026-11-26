package dev.astra.items.api;

import org.bukkit.Bukkit;

/** API 入口：其它插件用 {@code AstraItemsApiProvider.get()} 获取，可能为 null。 */
public final class AstraItemsApiProvider {
    private static volatile AstraItemsApi api;

    private AstraItemsApiProvider() {
    }

    public static void register(AstraItemsApi instance) {
        api = instance;
    }

    public static void unregister() {
        api = null;
    }

    public static boolean available() {
        return get() != null;
    }

    public static AstraItemsApi get() {
        AstraItemsApi direct = api;
        if (direct != null) {
            return direct;
        }
        try {
            return Bukkit.getServicesManager().load(AstraItemsApi.class);
        } catch (RuntimeException error) {
            return null;
        }
    }
}
