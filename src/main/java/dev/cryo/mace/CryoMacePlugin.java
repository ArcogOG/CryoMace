package dev.cryo.mace;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class CryoMacePlugin extends JavaPlugin {

    public static final NamespacedKey MACE_KEY = new NamespacedKey("cryomace", "is_cryo_mace");
    private static final String GLOW_TEAM_NAME = "CryoMaceAquaGlow";

    // Configurable cooldowns in milliseconds (default 30 seconds = 30000ms)
    private long snowstormCooldownMs = 30_000L;
    private long freezeAbilityCooldownMs = 30_000L;

    // Ability 1 (Snowstorm Aura): active until timestamp (ms), and cooldown until timestamp (ms)
    private final Map<UUID, Long> activeSnowstorms = new ConcurrentHashMap<>();
    private final Map<UUID, Long> snowstormCooldowns = new ConcurrentHashMap<>();

    // Ability 2 (30s Cyan Glow Freeze Window): active until timestamp (ms), and cooldown until timestamp (ms)
    private final Map<UUID, Long> activeFreezeBuff = new ConcurrentHashMap<>();
    private final Map<UUID, Long> freezeAbilityCooldowns = new ConcurrentHashMap<>();

    // Frozen victims -> timestamp (ms) when 2.5s freeze expires
    private final Map<UUID, Long> frozenPlayers = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        snowstormCooldownMs = getConfig().getLong("snowstorm-cooldown-ms", 30_000L);
        freezeAbilityCooldownMs = getConfig().getLong("freeze-ability-cooldown-ms", 30_000L);

        setupCyanGlowTeam();

        CryoMaceCommand cmd = new CryoMaceCommand(this);
        Objects.requireNonNull(getCommand("cryomace")).setExecutor(cmd);
        Objects.requireNonNull(getCommand("cryocdss")).setExecutor(cmd);
        Objects.requireNonNull(getCommand("cryocdss")).setTabCompleter(cmd);
        Objects.requireNonNull(getCommand("cryocdam")).setExecutor(cmd);
        Objects.requireNonNull(getCommand("cryocdam")).setTabCompleter(cmd);

        Bukkit.getPluginManager().registerEvents(new CryoMaceListener(this), this);

        // 1-tick loop for Snowstorm Aura, 30s Glow expiration, ActionBar status, and 2.5s victim freeze cleanup
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            long now = System.currentTimeMillis();

            // 1. Tick active Snowstorms (15s duration, 6-block radius)
            Iterator<Map.Entry<UUID, Long>> stormIt = activeSnowstorms.entrySet().iterator();
            while (stormIt.hasNext()) {
                Map.Entry<UUID, Long> entry = stormIt.next();
                Player caster = Bukkit.getPlayer(entry.getKey());
                if (caster == null || !caster.isOnline() || caster.isDead() || now >= entry.getValue()) {
                    stormIt.remove();
                    // Start cooldown AFTER the 15s ability ends
                    snowstormCooldowns.put(entry.getKey(), now + snowstormCooldownMs);
                    if (caster != null && caster.isOnline()) {
                        caster.sendActionBar(Component.text("❄ Snowstorm ended! Cooldown started.", NamedTextColor.GRAY));
                    }
                    continue;
                }
                tickSnowstormAura(caster);
            }

            // 2. Tick active 30s Freeze Buff (Cyan Glow)
            Iterator<Map.Entry<UUID, Long>> buffIt = activeFreezeBuff.entrySet().iterator();
            while (buffIt.hasNext()) {
                Map.Entry<UUID, Long> entry = buffIt.next();
                Player caster = Bukkit.getPlayer(entry.getKey());
                if (caster == null || !caster.isOnline() || caster.isDead() || now >= entry.getValue()) {
                    buffIt.remove();
                    if (caster != null) {
                        removeCyanGlow(caster);
                        caster.sendActionBar(Component.text("❄ Absolute Freeze window expired! Cooldown started.", NamedTextColor.GRAY));
                    }
                    // Start cooldown after the 30s window ends
                    freezeAbilityCooldowns.put(entry.getKey(), now + freezeAbilityCooldownMs);
                }
            }

            // 3. Cleanup expired 2.5s victim freezes
            frozenPlayers.entrySet().removeIf(e -> now >= e.getValue());
        }, 1L, 1L);
    }

    @Override
    public void onDisable() {
        for (UUID id : activeFreezeBuff.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) removeCyanGlow(p);
        }
        activeSnowstorms.clear();
        activeFreezeBuff.clear();
        frozenPlayers.clear();
    }

    public ItemStack createCryoMace() {
        ItemStack mace = new ItemStack(Material.MACE);
        ItemMeta meta = mace.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("❄ Cryo Mace", NamedTextColor.AQUA, TextDecoration.BOLD)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    Component.text("Forged from the core of CryoTerminator.", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.empty(),
                    Component.text("Right-Click: ", NamedTextColor.AQUA, TextDecoration.BOLD)
                            .append(Component.text("Blizzard Aura (6m, 15s)", NamedTextColor.WHITE))
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("Shift + Right-Click: ", NamedTextColor.AQUA, TextDecoration.BOLD)
                            .append(Component.text("Absolute Freeze Smash (30s window)", NamedTextColor.WHITE))
                            .decoration(TextDecoration.ITALIC, false)
            ));
            meta.addEnchant(Enchantment.DENSITY, 5, true);
            meta.addEnchant(Enchantment.BREACH, 4, true);
            meta.addEnchant(Enchantment.MENDING, 1, true);
            meta.addEnchant(Enchantment.WIND_BURST, 1, true);
            meta.setUnbreakable(true);
            meta.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
            meta.getPersistentDataContainer().set(MACE_KEY, PersistentDataType.BYTE, (byte) 1);
            mace.setItemMeta(meta);
        }
        return mace;
    }

    public boolean isCryoMace(ItemStack item) {
        if (item == null || item.getType() != Material.MACE || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(MACE_KEY, PersistentDataType.BYTE);
    }

    private void tickSnowstormAura(Player caster) {
        Location center = caster.getLocation();
        World world = caster.getWorld();

        // Swirling 6-block snowstorm particles around caster
        world.spawnParticle(Particle.SNOWFLAKE, center.clone().add(0, 1.2, 0), 22, 3.2, 1.4, 3.2, 0.04);
        if (caster.getTicksLived() % 10 == 0) {
            world.playSound(center, Sound.ITEM_ELYTRA_FLYING, 0.25f, 1.8f);
        }

        // Apply powdered-snow freezing effect to all players within 6.0 blocks except caster
        for (Entity nearby : caster.getNearbyEntities(6.0, 6.0, 6.0)) {
            if (!(nearby instanceof Player victim)) continue;
            if (victim.getUniqueId().equals(caster.getUniqueId())) continue;
            if (victim.getGameMode() == GameMode.CREATIVE || victim.getGameMode() == GameMode.SPECTATOR) continue;
            if (victim.getLocation().distanceSquared(center) > 36.0) continue;

            // Increase freezeTicks so vanilla powdered-snow screen vignette, slowness, and frost damage build up
            int nextFreeze = Math.min(victim.getMaxFreezeTicks() + 60, victim.getFreezeTicks() + 6);
            victim.setFreezeTicks(nextFreeze);
        }
    }

    private void setupCyanGlowTeam() {
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        Team team = sb.getTeam(GLOW_TEAM_NAME);
        if (team == null) {
            team = sb.registerNewTeam(GLOW_TEAM_NAME);
        }
        team.color(NamedTextColor.AQUA);
    }

    public void applyCyanGlow(Player player) {
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        Team team = sb.getTeam(GLOW_TEAM_NAME);
        if (team != null && !team.hasEntry(player.getName())) {
            team.addEntry(player.getName());
        }
        player.setGlowing(true);
    }

    public void removeCyanGlow(Player player) {
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        Team team = sb.getTeam(GLOW_TEAM_NAME);
        if (team != null && team.hasEntry(player.getName())) {
            team.removeEntry(player.getName());
        }
        player.setGlowing(false);
    }

    // --- Ability 1 Getters/Setters ---
    public boolean isSnowstormActive(UUID id) {
        Long until = activeSnowstorms.get(id);
        return until != null && System.currentTimeMillis() < until;
    }

    public long getSnowstormCooldownRemaining(UUID id) {
        Long until = snowstormCooldowns.get(id);
        if (until == null) return 0L;
        return Math.max(0L, until - System.currentTimeMillis());
    }

    public void startSnowstorm(Player player) {
        activeSnowstorms.put(player.getUniqueId(), System.currentTimeMillis() + 15_000L);
    }

      // --- Ability 2 Getters/Setters ---
    public boolean isFreezeBuffActive(UUID id) {
        Long until = activeFreezeBuff.get(id);
        return until != null && System.currentTimeMillis() < until;
    }

    public long getFreezeAbilityCooldownRemaining(UUID id) {
        Long until = freezeAbilityCooldowns.get(id);
        if (until == null) return 0L;
        return Math.max(0L, until - System.currentTimeMillis());
    }

    public void startFreezeBuff(Player player) {
        activeFreezeBuff.put(player.getUniqueId(), System.currentTimeMillis() + 30_000L);
        applyCyanGlow(player);
    }

    public void consumeFreezeBuffAndStartCooldown(Player caster) {
        activeFreezeBuff.remove(caster.getUniqueId());
        removeCyanGlow(caster);
        freezeAbilityCooldowns.put(caster.getUniqueId(), System.currentTimeMillis() + freezeAbilityCooldownMs);
    }

    // --- Victim 2.5s Freeze State ---
    public void freezeVictim(Player victim, long durationMs) {
        frozenPlayers.put(victim.getUniqueId(), System.currentTimeMillis() + durationMs);
    }

    public boolean isFrozen(UUID id) {
        Long until = frozenPlayers.get(id);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            frozenPlayers.remove(id);
            return false;
        }
        return true;
    }

    public void clearPlayerStates(Player player) {
        UUID id = player.getUniqueId();
        activeSnowstorms.remove(id);
        if (activeFreezeBuff.remove(id) != null) {
            removeCyanGlow(player);
        }
        frozenPlayers.remove(id);
    }

    // --- Configurable Cooldowns ---
    public void setSnowstormCooldownMs(long ms) {
        this.snowstormCooldownMs = ms;
        getConfig().set("snowstorm-cooldown-ms", ms);
        saveConfig();
    }

    public void setFreezeAbilityCooldownMs(long ms) {
        this.freezeAbilityCooldownMs = ms;
        getConfig().set("freeze-ability-cooldown-ms", ms);
        saveConfig();
    }

    public static String formatDuration(long ms) {
        long totalSec = (ms + 999L) / 1000L;
        long mins = totalSec / 60L;
        long secs = totalSec % 60L;
        return String.format("%02d:%02d", mins, secs);
    }
}
