package dev.astra.items.api;

/** 统计条目（aid + 名称 + 计数）。 */
public record ApiStat(long aid, String key, String name, long count) {
}
