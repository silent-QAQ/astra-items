package dev.astra.items.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * 物品模板相关事件（通知型，不可取消）。
 * 可能在异步线程触发，监听者需自行切回服务端线程再操作世界/玩家。
 */
public final class AitItemEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    public enum Action {
        CREATE, UPDATE, DELETE, GIVE, TAKE, DROP, PICKUP, EXPIRE, UPLOAD, JOIN, LEAVE, RENAME, MOVE
    }

    private final Action action;
    private final long aid;
    private final String key;
    private final String library;
    private final String player;
    private final String detail;
    private final long timestamp;

    public AitItemEvent(Action action, long aid, String key, String library, String player, String detail) {
        this.action = action;
        this.aid = aid;
        this.key = key == null ? "" : key;
        this.library = library == null ? "" : library;
        this.player = player == null ? "" : player;
        this.detail = detail == null ? "" : detail;
        this.timestamp = System.currentTimeMillis();
    }

    public Action action() {
        return action;
    }

    public long aid() {
        return aid;
    }

    public String key() {
        return key;
    }

    public String library() {
        return library;
    }

    public String player() {
        return player;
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
