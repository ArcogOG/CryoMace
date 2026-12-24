package dev.cryo.mace;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class CryoMaceCommand implements CommandExecutor, TabCompleter {

    private final CryoMacePlugin plugin;

    public CryoMaceCommand(CryoMacePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("cryomace.admin")) {
            sender.sendMessage(Component.text("You do not have permission to use this command.", NamedTextColor.RED));
            return true;
        }

        String name = command.getName().toLowerCase();

        if (name.equals("cryomace")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(Component.text("Only players can run /cryomace.", NamedTextColor.RED));
                return true;
            }
            player.getInventory().addItem(plugin.createCryoMace());
            player.sendMessage(Component.text("❄ You received the Cryo Mace!", NamedTextColor.AQUA));
            return true;
        }

        if (name.equals("cryocdss") || name.equals("cryocdam")) {
            if (args.length != 1) {
                sender.sendMessage(Component.text("Usage: /" + name + " <MM:SS> (e.g. 01:30)", NamedTextColor.RED));
                return true;
            }

            Long parsedMs = parseMmSs(args[0]);
            if (parsedMs == null) {
                sender.sendMessage(Component.text("Invalid format! Use MM:SS like 00:30 or 01:30.", NamedTextColor.RED));
                return true;
            }

            if (name.equals("cryocdss")) {
                plugin.setSnowstormCooldownMs(parsedMs);
                sender.sendMessage(Component.text("❄ Snowstorm Aura cooldown set to " + CryoMacePlugin.formatDuration(parsedMs) + ".", NamedTextColor.AQUA));
            } else {
                plugin.setFreezeAbilityCooldownMs(parsedMs);
                sender.sendMessage(Component.text("❄ Absolute Freeze Smash cooldown set to " + CryoMacePlugin.formatDuration(parsedMs) + ".", NamedTextColor.AQUA));
            }
            return true;
        }

        return true;
    }

    private Long parseMmSs(String input) {
        String[] parts = input.split(":");
        if (parts.length != 2) return null;
        try {
            long mins = Long.parseLong(parts[0]);
            long secs = Long.parseLong(parts[1]);
            if (0 > mins || 0 > secs || secs >= 60) return null;
            return (mins * 60L + secs) * 1000L;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (!sender.hasPermission("cryomace.admin")) return List.of();
        String name = command.getName().toLowerCase();
        if ((name.equals("cryocdss") || name.equals("cryocdam")) && args.length == 1) {
            return List.of("00:15", "00:30", "01:00", "01:30", "02:00");
        }
        return List.of();
    }
}
