package com.manilamc.mcsellwand;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.EnderChest;
import org.bukkit.block.InventoryHolder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class McSellwand extends JavaPlugin implements Listener {
    private static final Pattern HEX_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private final DecimalFormat moneyFormat = new DecimalFormat("#,##0.##");
    private NamespacedKey sellwandKey;
    private Economy economy;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sellwandKey = new NamespacedKey(this, "amethyst_sellwand");
        setupEconomy();
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("McSellwand enabled.");
    }

    private void setupEconomy() {
        RegisteredServiceProvider<Economy> registration =
                getServer().getServicesManager().getRegistration(Economy.class);
        economy = registration == null ? null : registration.getProvider();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("sellwand")) return true;
        if (!sender.hasPermission("mcsellwand.admin")) {
            sender.sendMessage(color(getConfig().getString("messages.no-permission", "&cNo permission.")));
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            sender.sendMessage(message("reloaded"));
            return true;
        }

        if (args.length >= 2 && args[0].equalsIgnoreCase("give")) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(color("&cThat player is not online."));
                return true;
            }
            int amount = 1;
            if (args.length >= 3) {
                try {
                    amount = Integer.parseInt(args[2]);
                } catch (NumberFormatException exception) {
                    sender.sendMessage(color("&cAmount must be a whole number."));
                    return true;
                }
            }
            if (amount < 1 || amount > 64) {
                sender.sendMessage(color("&cAmount must be between 1 and 64."));
                return true;
            }
            ItemStack wand = createSellwand();
            wand.setAmount(amount);
            Map<Integer, ItemStack> overflow = target.getInventory().addItem(wand);
            overflow.values().forEach(item -> target.getWorld().dropItemNaturally(target.getLocation(), item));
            sender.sendMessage(message("given").replace("%player%", target.getName()));
            target.sendMessage(message("received"));
            return true;
        }

        sender.sendMessage(message("usage"));
        return true;
    }

    public ItemStack createSellwand() {
        ItemStack item = new ItemStack(Material.NETHERITE_AXE);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;

        meta.setDisplayName(color(getConfig().getString("sellwand.name", "&#A20AD6ᴬᴍᴇᴛʜʏsᴛ sᴇʟʟᴡᴀɴᴅ")));
        List<String> lore = getConfig().getStringList("sellwand.lore");
        if (!lore.isEmpty()) meta.setLore(lore.stream().map(McSellwand::color).toList());

        addEnchantment(meta, "unbreaking", Enchantment.UNBREAKING);
        addEnchantment(meta, "efficiency", Enchantment.EFFICIENCY);
        addEnchantment(meta, "fortune", Enchantment.FORTUNE);
        addEnchantment(meta, "mending", Enchantment.MENDING);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        meta.setUnbreakable(true);
        meta.getPersistentDataContainer().set(sellwandKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private void addEnchantment(ItemMeta meta, String path, Enchantment enchantment) {
        int level = getConfig().getInt("sellwand.enchantments." + path, 0);
        if (level > 0) meta.addEnchant(enchantment, level, true);
    }

    private boolean isSellwand(ItemStack item) {
        if (item == null || item.getType() != Material.NETHERITE_AXE || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(sellwandKey, PersistentDataType.BYTE);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onStorageClick(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_BLOCK && action != Action.LEFT_CLICK_BLOCK) return;
        if (event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;

        Player player = event.getPlayer();
        if (!player.hasPermission("mcsellwand.use") || !isSellwand(event.getItem())) return;

        Block clicked = event.getClickedBlock();
        if (clicked == null) return;
        if (clicked.getType() == Material.ENDER_CHEST || clicked.getState() instanceof EnderChest) {
            event.setUseInteractedBlock(Event.Result.DENY);
            event.setCancelled(true);
            player.sendMessage(message("ender-chest"));
            return;
        }

        BlockState state = clicked.getState();
        if (!(state instanceof InventoryHolder holder)) {
            event.setUseInteractedBlock(Event.Result.DENY);
            event.setCancelled(true);
            player.sendMessage(message("not-storage"));
            return;
        }

        event.setUseInteractedBlock(Event.Result.DENY);
        event.setCancelled(true);
        sellInventory(player, holder.getInventory());
    }

    private void sellInventory(Player player, Inventory inventory) {
        if (economy == null) {
            setupEconomy();
            if (economy == null) {
                player.sendMessage(message("no-economy"));
                return;
            }
        }

        Map<Integer, ItemStack> toSell = new HashMap<>();
        double total = 0.0;
        int itemCount = 0;

        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack == null || stack.getType().isAir()) continue;
            double unitPrice = getConfig().getDouble("prices." + stack.getType().name(), 0.0);
            if (!Double.isFinite(unitPrice) || unitPrice <= 0.0) continue;
            toSell.put(slot, stack.clone());
            total += unitPrice * stack.getAmount();
            itemCount += stack.getAmount();
        }

        if (toSell.isEmpty() || total <= 0.0) {
            player.sendMessage(message("nothing-to-sell"));
            return;
        }

        var response = economy.depositPlayer(player, total);
        if (!response.transactionSuccess()) {
            player.sendMessage(color("&cThe sale could not be completed. Your items were not removed."));
            return;
        }

        toSell.keySet().forEach(slot -> inventory.setItem(slot, null));
        player.sendMessage(message("sold")
                .replace("%items%", String.valueOf(itemCount))
                .replace("%money%", moneyFormat.format(total)));
    }

    private String message(String path) {
        return color(getConfig().getString("messages." + path, "&cMissing message: " + path));
    }

    private static String color(String input) {
        if (input == null) return "";
        Matcher matcher = HEX_PATTERN.matcher(input);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            String replacement = net.md_5.bungee.api.ChatColor.of("#" + matcher.group(1)).toString();
            matcher.appendReplacement(output, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(output);
        return ChatColor.translateAlternateColorCodes('&', output.toString());
    }
}
