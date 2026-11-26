package dev.astra.items.api;

/** 库快照（只读）。 */
public record ApiLibrary(String name, String title, long createdAt, int items) {
}
