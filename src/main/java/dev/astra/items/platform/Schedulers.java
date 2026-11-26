package dev.astra.items.platform;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Folia / Paper 调度兼容层。
 * Folia 使用区域化调度器（global / region / entity），非 Folia 回退到 Bukkit 主线程调度。
 * 所有跨线程操作必须先经此层，禁止在异步线程直接调用 Bukkit 世界/实体 API。
 */
public final class Schedulers {
    private static final boolean FOLIA = detectFolia();

    private final Plugin plugin;
    private final List<BukkitTask> bukkitTasks = new CopyOnWriteArrayList<>();
    private final List<ScheduledTask> foliaTasks = new CopyOnWriteArrayList<>();

    public Schedulers(Plugin plugin) {
        this.plugin = plugin;
    }

    private static boolean detectFolia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException ex) {
            return false;
        }
    }

    public boolean isFolia() {
        return FOLIA;
    }

    /** 全局线程：Folia 的 GlobalRegionScheduler；Paper 的主线程。 */
    public void global(Runnable runnable) {
        if (!plugin.isEnabled()) {
            return;
        }
        if (FOLIA) {
            Bukkit.getGlobalRegionScheduler().execute(plugin, runnable);
        } else {
            Bukkit.getScheduler().runTask(plugin, wrap(runnable));
        }
    }

    /** 一次性延迟任务由服务端在插件停用/执行后自动回收，不加入长期任务表。 */
    public void globalLater(Runnable runnable, long ticks) {
        if (!plugin.isEnabled()) {
            return;
        }
        if (FOLIA) {
            Bukkit.getGlobalRegionScheduler().runDelayed(plugin, task -> runnable.run(), Math.max(1L, ticks));
        } else {
            Bukkit.getScheduler().runTaskLater(plugin, wrap(runnable), Math.max(1L, ticks));
        }
    }

    public void globalTimer(Runnable runnable, long delayTicks, long periodTicks) {
        if (FOLIA) {
            foliaTasks.add(Bukkit.getGlobalRegionScheduler().runAtFixedRate(
                    plugin, task -> runnable.run(), Math.max(1L, delayTicks), Math.max(1L, periodTicks)));
        } else {
            bukkitTasks.add(Bukkit.getScheduler().runTaskTimer(plugin, wrap(runnable),
                    Math.max(1L, delayTicks), Math.max(1L, periodTicks)));
        }
    }

    /** 真正的异步线程（数据库、IO）。 */
    public void async(Runnable runnable) {
        if (FOLIA) {
            Bukkit.getAsyncScheduler().runNow(plugin, task -> runnable.run());
        } else {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, wrap(runnable));
        }
    }

    /** 玩家/实体所属线程。 */
    public void entity(Entity entity, Runnable runnable) {
        if (entity == null) {
            return;
        }
        if (FOLIA) {
            entity.getScheduler().execute(plugin, runnable, null, 1L);
        } else {
            if (Bukkit.isPrimaryThread()) {
                runnable.run();
            } else {
                Bukkit.getScheduler().runTask(plugin, wrap(runnable));
            }
        }
    }

    /** 玩家/实体所属线程延迟执行。 */
    public void entityLater(Entity entity, Runnable runnable, long ticks) {
        if (entity == null || !plugin.isEnabled()) {
            return;
        }
        if (FOLIA) {
            entity.getScheduler().runDelayed(plugin, task -> runnable.run(), null, Math.max(1L, ticks));
        } else {
            Bukkit.getScheduler().runTaskLater(plugin, wrap(runnable), Math.max(1L, ticks));
        }
    }

    /** 坐标所属区域线程（掉落物生成必须走这里）。 */
    public void region(Location location, Runnable runnable) {
        if (location == null || location.getWorld() == null) {
            return;
        }
        if (FOLIA) {
            Bukkit.getRegionScheduler().execute(plugin, location, runnable);
        } else {
            if (Bukkit.isPrimaryThread()) {
                runnable.run();
            } else {
                Bukkit.getScheduler().runTask(plugin, wrap(runnable));
            }
        }
    }

    /** 当前线程是否可安全操作该实体（Folia 判断所属区域）。 */
    public boolean owns(Entity entity) {
        if (entity == null) {
            return false;
        }
        if (FOLIA) {
            return Bukkit.isOwnedByCurrentRegion(entity);
        }
        return Bukkit.isPrimaryThread();
    }

    public boolean owns(Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        if (FOLIA) {
            return Bukkit.isOwnedByCurrentRegion(location);
        }
        return Bukkit.isPrimaryThread();
    }

    public void cancelAll() {
        for (BukkitTask task : bukkitTasks) {
            try {
                task.cancel();
            } catch (RuntimeException ignored) {
                // 忽略：插件禁用阶段任务可能已被取消
            }
        }
        bukkitTasks.clear();
        for (ScheduledTask task : foliaTasks) {
            try {
                task.cancel();
            } catch (RuntimeException ignored) {
                // 忽略：插件禁用阶段任务可能已被取消
            }
        }
        foliaTasks.clear();
    }

    private Runnable wrap(Runnable runnable) {
        return () -> {
            try {
                runnable.run();
            } catch (Throwable error) {
                plugin.getLogger().severe("调度任务异常: " + error);
                error.printStackTrace();
            }
        };
    }
}
