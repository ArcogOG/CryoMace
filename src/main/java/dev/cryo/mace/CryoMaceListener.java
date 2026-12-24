package dev.cryo.mace;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

public class CryoMaceListener implements Listener {

    private final CryoMacePlugin plugin;

    public CryoMaceListener(CryoMacePlugin plugin) {
        this.plugin = plugin;
    }

    // =========================================================================
    // 1. RIGHT-CLICK (SNOWSTORM) & SHIFT + RIGHT-CLICK (FREEZE WINDOW)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH)
    public void onMaceRightClick(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        if (plugin.isFrozen(player.getUniqueId())) return;

        ItemStack held = player.getInventory().getItemInMainHand();
        if (!plugin.isCryoMace(held)) return;

        UUID id = player.getUniqueId();

        if (player.isSneaking()) {
            // Ability 2: Shift + Right-Click -> 30s Cyan Glow Freeze Window
            if (plugin.isFreezeBuffActive(id)) {
                player.sendActionBar(Component.text("❄ Absolute Freeze Smash is already active!", NamedTextColor.AQUA));
                return;
            }
            long cdRemaining = plugin.getFreezeAbilityCooldownRemaining(id);
            if (cdRemaining > 0L) {
                player.sendActionBar(Component.text("❄ Cooldown: " + CryoMacePlugin.formatDuration(cdRemaining), NamedTextColor.RED));
                return;
            }

            plugin.startFreezeBuff(player);
            player.getWorld().playSound(player.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1.2f, 1.5f);
            player.getWorld().spawnParticle(Particle.SNOWFLAKE, player.getLocation().add(0, 1, 0), 30, 0.5, 0.8, 0.5, 0.08);
            player.sendMessage(Component.text("❄ Absolute Freeze Smash armed for 30s! Land a Mace Smash (2.5+ block fall) to freeze your target!", NamedTextColor.AQUA));
        } else {
            // Ability 1: Right-Click -> 15s Snowstorm Aura (6-block radius)
            if (plugin.isSnowstormActive(id)) {
                player.sendActionBar(Component.text("❄ Snowstorm Aura is already active!", NamedTextColor.AQUA));
                return;
            }
            long cdRemaining = plugin.getSnowstormCooldownRemaining(id);
            if (cdRemaining > 0L) {
                player.sendActionBar(Component.text("❄ Cooldown: " + CryoMacePlugin.formatDuration(cdRemaining), NamedTextColor.RED));
                return;
            }

            plugin.startSnowstorm(player);
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_BREEZE_CHARGE, 1.3f, 0.7f);
            player.getWorld().spawnParticle(Particle.SNOWFLAKE, player.getLocation().add(0, 1, 0), 45, 2.0, 1.0, 2.0, 0.1);
            player.sendMessage(Component.text("❄ Blizzard Aura unleashed for 15 seconds!", NamedTextColor.AQUA));
        }
    }

    // =========================================================================
    // 2. MACE SMASH DETECTION (2.5+ BLOCK FALL) -> INSTANT 2.5s FREEZE
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMaceSmashHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!(event.getEntity() instanceof Player victim)) return;

        // If attacker is frozen, block attacking non-players (handled below) or allow/cancel as needed
        if (plugin.isFrozen(attacker.getUniqueId())) {
            event.setCancelled(true);
            return;
        }

        if (!plugin.isFreezeBuffActive(attacker.getUniqueId())) return;
        if (!plugin.isCryoMace(attacker.getInventory().getItemInMainHand())) return;

        // Actual Mace Smash requires falling at least 2.5 blocks (vanilla Mace smash threshold)
        if (2.5 > attacker.getFallDistance()) return;

        // Consume the 30s buff immediately and start its cooldown
        plugin.consumeFreezeBuffAndStartCooldown(attacker);

        // Freeze victim on the spot for 2.5 seconds (2500ms) without waiting for landing
        plugin.freezeVictim(victim, 2500L);
        victim.setFreezeTicks(200);

        Location hitLoc = victim.getLocation().add(0, 1.0, 0);
        victim.getWorld().playSound(hitLoc, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1.3f, 0.9f);
        victim.getWorld().playSound(hitLoc, Sound.BLOCK_GLASS_PLACE, 1.4f, 0.6f);
        victim.getWorld().spawnParticle(Particle.SNOWFLAKE, hitLoc, 50, 0.6, 0.9, 0.6, 0.08);

        attacker.sendActionBar(Component.text("❄ Froze " + victim.getName() + " for 2.5s!", NamedTextColor.AQUA, TextDecoration.BOLD));
        victim.sendActionBar(Component.text("❄ FROZEN FOR 2.5 SECONDS!", NamedTextColor.AQUA, TextDecoration.BOLD));
    }

      // =========================================================================
    // 3. 2.5-SECOND FREEZE LOCK (INVENTORY SORTING ALLOWED, ALL ELSE BLOCKED)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFrozenMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (!plugin.isFrozen(player.getUniqueId())) return;

        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
            Location locked = from.clone();
            locked.setYaw(to.getYaw());
            locked.setPitch(to.getPitch());
            event.setTo(locked);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrozenInteract(PlayerInteractEvent event) {
        if (plugin.isFrozen(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrozenInteractEntity(PlayerInteractEntityEvent event) {
        if (plugin.isFrozen(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrozenDropItem(PlayerDropItemEvent event) {
        if (plugin.isFrozen(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrozenSwapHands(PlayerSwapHandItemsEvent event) {
        if (plugin.isFrozen(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrozenCommand(PlayerCommandPreprocessEvent event) {
        if (plugin.isFrozen(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrozenChat(AsyncChatEvent event) {
        if (plugin.isFrozen(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrozenBlockBreak(BlockBreakEvent event) {
        if (plugin.isFrozen(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrozenBlockPlace(BlockPlaceEvent event) {
        if (plugin.isFrozen(event.getPlayer().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrozenGlide(EntityToggleGlideEvent event) {
        if (event.getEntity() instanceof Player player && plugin.isFrozen(player.getUniqueId()) && event.isGliding()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrozenProjectile(ProjectileLaunchEvent event) {
        if (event.getEntity().getShooter() instanceof Player player && plugin.isFrozen(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrozenAttack(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player attacker && plugin.isFrozen(attacker.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        plugin.clearPlayerStates(event.getEntity());
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        plugin.clearPlayerStates(event.getPlayer());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        plugin.clearPlayerStates(event.getPlayer());
    }
}
