package dev.astra.items.skill;

import dev.astra.items.AstraItems;
import dev.astra.items.model.AitItem;
import dev.astra.items.model.ItemTag;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 把模板里的 MythicMobs 技能行接到 Bukkit 事件上。
 * 通过反射调用 MythicMobs API，未安装 MM 时静默降级（不产生硬依赖）。
 */
public final class SkillService {
    private final AstraItems plugin;
    private final Map<String, Long> lastTimerCast = new ConcurrentHashMap<>();
    private final Map<String, Long> lastFire = new ConcurrentHashMap<>();
    /** 同一次点击可能同时触发交互事件与挥臂事件，250ms 内同玩家同触发条件只释放一次。 */
    private static final long CLICK_DEDUPE_MS = 250L;
    private Object apiHelper;
    private Method castMethod;
    private Method getSkillMethod;
    private boolean probed;
    private volatile boolean running;

    public SkillService(AstraItems plugin) {
        this.plugin = plugin;
    }

    public void start() {
        running = true;
        plugin.schedulers().globalTimer(this::tickTimers, 20L, 20L);
    }

    public void stop() {
        running = false;
        lastTimerCast.clear();
    }

    private void tickTimers() {
        if (!running) {
            return;
        }
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            fireTimer(player, player.getInventory().getItemInMainHand());
        }
    }

    public List<SkillLine> lines(AitItem item) {
        return item == null ? List.of() : SkillLines.parseAll(item.skills());
    }

    /** 模板内所有技能行的解析结果（含无效行，用于校验/调试）。 */
    public List<SkillLine> linesOf(long aid) {
        return lines(plugin.items().byAid(aid));
    }

    public boolean hasSkills(AitItem item) {
        return item != null && !item.skills().isEmpty();
    }

    /** 触发条件触发一次：读取手持物品的 aid，取模板技能行逐条释放。 */
    public void fire(Player player, ItemStack stack, String trigger, Entity target) {
        if (!plugin.config().skillsEnabled() || player == null || stack == null || stack.getType().isAir()) {
            return;
        }
        long aid = ItemTag.aidOf(stack);
        if (aid <= 0L) {
            if (plugin.config().skillsDebug()) {
                plugin.getLogger().info("[技能调试] " + player.getName() + " " + trigger
                        + " 物品 " + stack.getType() + " 没有 AstraItems 模板标签（aid=0），跳过");
            }
            return;
        }
        AitItem item = plugin.items().byAid(aid);
        if (item == null || item.skills().isEmpty()) {
            if (plugin.config().skillsDebug()) {
                plugin.getLogger().info("[技能调试] " + player.getName() + " " + trigger + " aid=" + aid
                        + (item == null ? " 模板不存在" : " 模板没有 skills 行"));
            }
            return;
        }
        long now = System.currentTimeMillis();
        if (isClickTrigger(trigger)) {
            String dedupeKey = player.getUniqueId() + "|" + trigger;
            Long last = lastFire.get(dedupeKey);
            if (last != null && now - last < CLICK_DEDUPE_MS) {
                return;
            }
            lastFire.put(dedupeKey, now);
        }
        int casted = 0;
        for (SkillLine line : lines(item)) {
            if (!line.valid() || !trigger.equals(line.trigger()) || line.timer()) {
                continue;
            }
            if (cast(player, line, target)) {
                casted++;
            }
        }
        if (plugin.config().skillsDebug()) {
            plugin.getLogger().info("[技能调试] " + player.getName() + " " + trigger + " aid=" + aid
                    + " 技能行=" + item.skills().size() + " 释放=" + casted
                    + " 目标=" + (target == null ? "无" : target.getType() + "/" + target.getName()));
        }
    }

    private static boolean isClickTrigger(String trigger) {
        return "onleftclick".equals(trigger) || "onrightclick".equals(trigger) || "onattack".equals(trigger);
    }

    /** 定时技能：由 SkillListener 周期性调用。 */
    public void fireTimer(Player player, ItemStack stack) {
        if (!plugin.config().skillsEnabled() || player == null || stack == null || stack.getType().isAir()) {
            return;
        }
        long aid = ItemTag.aidOf(stack);
        if (aid <= 0L) {
            return;
        }
        AitItem item = plugin.items().byAid(aid);
        if (item == null || item.skills().isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (SkillLine line : lines(item)) {
            if (!line.valid() || !line.timer()) {
                continue;
            }
            String key = player.getUniqueId() + "|" + aid + "|" + line.raw();
            long due = line.timerSeconds() * 1000L;
            Long last = lastTimerCast.get(key);
            if (last != null && now - last < due) {
                continue;
            }
            lastTimerCast.put(key, now);
            plugin.schedulers().entity(player, () -> cast(player, line, null));
        }
    }

    private boolean cast(Player caster, SkillLine line, Entity target) {
        if (!probe()) {
            return false;
        }
        try {
            Collection<Entity> targets = target == null ? List.of() : List.of(target);
            Location origin = caster.getLocation();
            Object result = castMethod.invoke(apiHelper, caster, line.skillName(), target, origin,
                    targets, List.of(), 1.0F);
            if (Boolean.TRUE.equals(result)) {
                plugin.items().count(ItemTag.aidOf(caster.getInventory().getItemInMainHand()), "skill");
                return true;
            }
            plugin.getLogger().warning("释放技能失败（技能不存在？）：" + line.skillName());
            return false;
        } catch (ReflectiveOperationException error) {
            plugin.getLogger().warning("调用 MythicMobs 释放技能失败：" + error.getMessage());
            return false;
        }
    }

    /** 校验用：技能名是否存在于 MythicMobs。 */
    public boolean mmHasSkill(String name) {
        if (!probe()) {
            return false;
        }
        try {
            Class<?> mythic = Class.forName("io.lumine.mythic.bukkit.MythicBukkit");
            Object instance = mythic.getMethod("inst").invoke(null);
            Object skillManager = mythic.getMethod("getSkillManager").invoke(instance);
            Object optional = skillManager.getClass().getMethod("getSkill", String.class).invoke(skillManager, name);
            return optional instanceof java.util.Optional<?> opt && opt.isPresent();
        } catch (ReflectiveOperationException error) {
            return false;
        }
    }

    private boolean probe() {
        if (probed) {
            return apiHelper != null;
        }
        probed = true;
        try {
            Class<?> mythic = Class.forName("io.lumine.mythic.bukkit.MythicBukkit");
            Object instance = mythic.getMethod("inst").invoke(null);
            apiHelper = mythic.getMethod("getAPIHelper").invoke(instance);
            for (Method method : apiHelper.getClass().getMethods()) {
                if (method.getName().equals("castSkill") && method.getParameterCount() == 7) {
                    castMethod = method;
                    break;
                }
            }
            if (castMethod == null) {
                plugin.getLogger().warning("未找到 MythicMobs castSkill API，物品技能不可用");
                apiHelper = null;
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            plugin.getLogger().info("未检测到 MythicMobs，物品技能行将被忽略");
            apiHelper = null;
        }
        return apiHelper != null;
    }

    public void clearTimerCache() {
        lastTimerCast.clear();
    }
}
