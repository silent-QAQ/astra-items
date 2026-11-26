package dev.astra.items.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/** 系统级事件（库创建/删除、存储切换、备份、重载、MM 导入、扫描）。 */
public final class AitSystemEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    public enum Action {
        LIBRARY_CREATE, LIBRARY_DELETE, STORAGE_SWITCH, BACKUP, RELOAD, MYTHIC_IMPORT, VERIFY, API_START
    }

    private final Action action;
    private final String detail;
    private final long timestamp;

    public AitSystemEvent(Action action, String detail) {
        this.action = action;
        this.detail = detail == null ? "" : detail;
        this.timestamp = System.currentTimeMillis();
    }

    public Action action() {
        return action;
    }

    public String detail() {
        return detail;
    }

    public long timestamp() {
        return timestamp;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
