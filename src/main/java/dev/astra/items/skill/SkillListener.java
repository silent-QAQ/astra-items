package dev.astra.items.skill;

import dev.astra.items.AstraItems;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * 把 Bukkit 事件翻译成 MythicMobs 触发条件。
 *
 * <p>0 攻击力的武器（靠技能打伤害）左键攻击实体时不会产生 EntityDamageByEntityEvent，
 * 所以左键统一走 PlayerAnimationEvent 挥臂事件，再用视线射线找目标；
 * 有伤害的武器仍由伤害事件兜底，两者通过 SkillService 的 250ms 去重避免重复释放。</p>
 */
public final class SkillListener implements Listener {
    private static final double ATTACK_RANGE = 4.5D;

    private final AstraItems plugin;

    public SkillListener(AstraItems plugin) {
        this.plugin = plugin;
    }

    /** 右键（空气/方块）。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() == EquipmentSlot.OFF_HAND) {
            return;
        }
        Action action = event.getAction();
        if (action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK) {
            ItemStack stack = event.getPlayer().getInventory().getItemInMainHand();
            plugin.skills().fire(event.getPlayer(), stack, "onrightclick", null);
        }
    }

    /** 右键实体。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (event.getHand() == EquipmentSlot.OFF_HAND) {
            return;
        }
        Player player = event.getPlayer();
        plugin.skills().fire(player, player.getInventory().getItemInMainHand(), "onrightclick",
                event.getRightClicked());
    }

    /** 左键：空挥、点方块、攻击实体都会先发挥臂事件，0 攻击力武器依赖这里。 */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack stack = player.getInventory().getItemInMainHand();
        LivingEntity target = findTarget(player);
        plugin.skills().fire(player, stack, "onleftclick", target);
        if (target != null) {
            plugin.skills().fire(player, stack, "onattack", target);
        }
    }

    private LivingEntity findTarget(Player player) {
        Vector direction = player.getEyeLocation().getDirection();
        RayTraceResult result = player.getWorld().rayTraceEntities(player.getEyeLocation(), direction,
                ATTACK_RANGE, 0.45D, entity -> entity instanceof LivingEntity && !entity.equals(player));
        Entity hit = result == null ? null : result.getHitEntity();
        if (hit instanceof LivingEntity living && player.hasLineOfSight(living)) {
            return living;
        }
        return null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player) {
            plugin.skills().fire(player, player.getInventory().getItemInMainHand(), "onattack", event.getEntity());
        }
        if (event.getEntity() instanceof Player victim) {
            plugin.skills().fire(victim, victim.getInventory().getItemInMainHand(), "ondamaged",
                    event.getDamager());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        plugin.skills().fire(player, player.getInventory().getItemInMainHand(), "ondeath", null);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent event) {
        if (event.getEntity().getKiller() != null) {
            Player killer = event.getEntity().getKiller();
            plugin.skills().fire(killer, killer.getInventory().getItemInMainHand(), "onkill", event.getEntity());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        plugin.skills().fire(event.getPlayer(), event.getItem(), "onconsume", null);
    }
}
