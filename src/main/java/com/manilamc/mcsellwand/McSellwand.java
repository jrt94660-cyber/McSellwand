package com.manilamc.mcsellwand;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.EnderChest;
import org.bukkit.inventory.InventoryHolder;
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
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.text.DecimalFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class McSellwand extends JavaPlugin implements Listener {
    private static final Pattern HEX_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private final DecimalFormat moneyFormat = new DecimalFormat("#,##0.##");
    private NamespacedKey sellwandKey;
    private NamespacedKey expiryKey;
    private NamespacedKey timerDurationKey;
    private NamespacedKey usesKey;
    private NamespacedKey durabilityKey;
    private Economy economy;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sellwandKey = new NamespacedKey(this, "amethyst_sellwand");
        expiryKey = new NamespacedKey(this, "expiry");
        timerDurationKey = new NamespacedKey(this, "timer_duration");
        usesKey = new NamespacedKey(this, "uses");
        durabilityKey = new NamespacedKey(this, "durability");
        setupEconomy();
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::removeExpiredWands, 20L, 20L);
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
            int amount = parseIntArg(args, 2, 1, "amount", sender);
            if (amount == Integer.MIN_VALUE) return true;
            if (amount < 1 || amount > 64) {
                sender.sendMessage(color("&cAmount must be between 1 and 64."));
                return true;
            }
            int uses = getConfig().getInt("sellwand.default-uses", -1);
            String defaultTime = getConfig().getString("sellwand.default-time", "never");
            long duration = parseDuration(defaultTime);
            int durability = getConfig().getInt("sellwand.default-durability", -1);
            int maxDurability = Material.NETHERITE_AXE.getMaxDurability();
            if (uses == 0 || uses < -1 || duration == Long.MIN_VALUE
                    || durability == 0 || durability < -1 || durability > maxDurability) {
                sender.sendMessage(color("&cInvalid default sellwand settings in config.yml."));
                return true;
            }
            ItemStack wand = createSellwand(uses, duration, durability);
            wand.setAmount(amount);
            Map<Integer, ItemStack> overflow = target.getInventory().addItem(wand);
            overflow.values().forEach(item -> target.getWorld().dropItemNaturally(target.getLocation(), item));
            sender.sendMessage(message("given").replace("%player%", target.getName()));
            target.sendMessage(message("received"));
            return true;
        }

        if (args.length >= 2 && (args[0].equalsIgnoreCase("uses")
                || args[0].equalsIgnoreCase("time")
                || args[0].equalsIgnoreCase("durability"))) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage(color("&cThis command must be used by a player holding a sellwand."));
                return true;
            }
            ItemStack held = player.getInventory().getItemInMainHand();
            if (!isSellwand(held)) {
                player.sendMessage(color("&cYou must hold an Amethyst Sellwand in your main hand."));
                return true;
            }
            ItemMeta meta = held.getItemMeta();
            PersistentDataContainer data = meta.getPersistentDataContainer();

            if (args[0].equalsIgnoreCase("uses")) {
                int uses;
                try { uses = Integer.parseInt(args[1]); }
                catch (NumberFormatException exception) {
                    player.sendMessage(color("&cUses must be a whole number."));
                    return true;
                }
                if (uses == 0 || uses < -1) {
                    player.sendMessage(color("&cUses must be -1 (unlimited) or a positive number."));
                    return true;
                }
                data.set(usesKey, PersistentDataType.INTEGER, uses);
                updateStatsLore(meta);
                held.setItemMeta(meta);
                player.sendMessage(message("uses-updated").replace("%uses%", uses == -1 ? "unlimited" : String.valueOf(uses)));
                return true;
            }

            if (args[0].equalsIgnoreCase("time")) {
                long duration = parseDuration(args[1]);
                if (duration == Long.MIN_VALUE) {
                    player.sendMessage(color("&cInvalid time. Use 30s, 10m, 2h, 7d, or never."));
                    return true;
                }
                data.remove(expiryKey);
                if (duration == -1L) data.remove(timerDurationKey);
                else data.set(timerDurationKey, PersistentDataType.LONG, duration);
                updateStatsLore(meta);
                held.setItemMeta(meta);
                player.sendMessage(message("time-updated").replace("%time%", args[1]));
                return true;
            }

            int durability;
            try { durability = Integer.parseInt(args[1]); }
            catch (NumberFormatException exception) {
                player.sendMessage(color("&cDurability must be a whole number."));
                return true;
            }
            int maxDurability = Material.NETHERITE_AXE.getMaxDurability();
            if (durability == 0 || durability < -1 || durability > maxDurability) {
                player.sendMessage(color("&cDurability must be -1 (unlimited) or between 1 and " + maxDurability + "."));
                return true;
            }
            data.set(durabilityKey, PersistentDataType.INTEGER, durability);
            meta.setUnbreakable(durability == -1);
            if (meta instanceof Damageable damageable) {
                damageable.setDamage(durability == -1 ? 0 : maxDurability - durability);
            }
            updateStatsLore(meta);
            held.setItemMeta(meta);
            player.sendMessage(message("durability-updated").replace("%durability%", durability == -1 ? "unlimited" : String.valueOf(durability)));
            return true;
        }

        sender.sendMessage(message("usage"));
        return true;
    }

    private int parseIntArg(String[] args, int index, int fallback, String name, CommandSender sender) {
        if (args.length <= index) return fallback;
        try { return Integer.parseInt(args[index]); }
        catch (NumberFormatException exception) {
            sender.sendMessage(color("&c" + name + " must be a whole number."));
            return Integer.MIN_VALUE;
        }
    }

    private long parseDuration(String input) {
        if (input == null || input.equalsIgnoreCase("never") || input.equals("-1")) return -1L;
        Matcher matcher = Pattern.compile("(?i)(\\d+)(s|m|h|d)").matcher(input);
        if (!matcher.matches()) return Long.MIN_VALUE;
        try {
            long value = Long.parseLong(matcher.group(1));
            long multiplier = switch (matcher.group(2).toLowerCase()) {
                case "s" -> 1_000L;
                case "m" -> 60_000L;
                case "h" -> 3_600_000L;
                case "d" -> 86_400_000L;
                default -> 0L;
            };
            return Math.multiplyExact(value, multiplier);
        } catch (ArithmeticException | NumberFormatException exception) { return Long.MIN_VALUE; }
    }

    private void updateStatsLore(ItemMeta meta) {
        List<String> lore = meta.getLore();
        if (lore == null || lore.size() < 3) return;
        PersistentDataContainer data = meta.getPersistentDataContainer();
        Integer uses = data.get(usesKey, PersistentDataType.INTEGER);
        Long expiry = data.get(expiryKey, PersistentDataType.LONG);
        Integer durability = data.get(durabilityKey, PersistentDataType.INTEGER);
        int end = lore.size();
        lore.set(end - 3, color("&7ᴜsᴇs: &f" + (uses == null || uses == -1 ? "∞" : uses)));
        Long duration = data.get(timerDurationKey, PersistentDataType.LONG);
        lore.set(end - 2, color("&7ᴇxᴘɪʀᴇs: &f" + (expiry != null ? "ᴀᴄᴛɪᴠᴇ" : duration != null ? "ɴᴏᴛ sᴛᴀʀᴛᴇᴅ" : "ɴᴇᴠᴇʀ")));
        lore.set(end - 1, color("&7ᴅᴜʀᴀʙɪʟɪᴛʏ: &f" + (durability == null || durability == -1 ? "∞" : durability)));
        meta.setLore(lore);
    }

    public ItemStack createSellwand(int uses, long expiry, int durability) {
        ItemStack item = new ItemStack(Material.NETHERITE_AXE);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;
        meta.setDisplayName(color(getConfig().getString("sellwand.name", "&#A20AD6ᴬᴍᴇᴛʜʏsᴛ sᴇʟʟᴡᴀɴᴅ")));
        List<String> lore = new java.util.ArrayList<>(getConfig().getStringList("sellwand.lore").stream().map(McSellwand::color).toList());
        lore.add(color("&8"));
        lore.add(color("&#A20AD6ᴡᴀɴᴅ sᴛᴀᴛs"));
        lore.add(color("&7ᴜsᴇs: &f" + (uses == -1 ? "∞" : uses)));
        lore.add(color("&7ᴇxᴘɪʀᴇs: &f" + (expiry == -1 ? "ɴᴇᴠᴇʀ" : "ɴᴏᴛ sᴛᴀʀᴛᴇᴅ")));
        lore.add(color("&7ᴅᴜʀᴀʙɪʟɪᴛʏ: &f" + (durability == -1 ? "∞" : durability)));
        meta.setLore(lore);
        addEnchantment(meta, "unbreaking", Enchantment.UNBREAKING);
        addEnchantment(meta, "efficiency", Enchantment.EFFICIENCY);
        addEnchantment(meta, "fortune", Enchantment.FORTUNE);
        addEnchantment(meta, "mending", Enchantment.MENDING);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        meta.setMaxStackSize(1);
        meta.setUnbreakable(durability == -1);
        PersistentDataContainer data = meta.getPersistentDataContainer();
        data.set(sellwandKey, PersistentDataType.BYTE, (byte) 1);
        data.set(usesKey, PersistentDataType.INTEGER, uses);
        data.set(durabilityKey, PersistentDataType.INTEGER, durability);
        if (expiry >= 0) data.set(timerDurationKey, PersistentDataType.LONG, expiry);
        if (durability > 0 && meta instanceof Damageable damageable) {
            damageable.setDamage(Material.NETHERITE_AXE.getMaxDurability() - durability);
        }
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
        ItemStack held = event.getItem();
        if (!player.hasPermission("mcsellwand.use") || !isSellwand(held)) return;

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
        ItemMeta meta = held.getItemMeta();
        PersistentDataContainer data = meta.getPersistentDataContainer();
        Long expiry = data.get(expiryKey, PersistentDataType.LONG);
        if (expiry != null && System.currentTimeMillis() >= expiry) {
            player.getInventory().setItemInMainHand(null);
            player.sendMessage(message("expired"));
            return;
        }
        Integer uses = data.get(usesKey, PersistentDataType.INTEGER);
        if (uses != null && uses == 0) {
            player.getInventory().setItemInMainHand(null);
            player.sendMessage(message("depleted"));
            return;
        }
        if (sellInventory(player, holder.getInventory())) consumeUseAndDurability(player, held, uses);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        removeExpiredWands();
    }

    private void removeExpiredWands() {
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            ItemStack[] contents = player.getInventory().getContents();
            boolean removed = false;
            for (int slot = 0; slot < contents.length; slot++) {
                ItemStack item = contents[slot];
                if (!isSellwand(item)) continue;
                Long expiry = item.getItemMeta().getPersistentDataContainer().get(expiryKey, PersistentDataType.LONG);
                if (expiry != null && now >= expiry) {
                    player.getInventory().setItem(slot, null);
                    removed = true;
                }
            }
            if (removed) player.sendMessage(message("expired"));
        }
    }

    private void consumeUseAndDurability(Player player, ItemStack held, Integer uses) {
        ItemMeta meta = held.getItemMeta();
        PersistentDataContainer data = meta.getPersistentDataContainer();
        Long timerDuration = data.get(timerDurationKey, PersistentDataType.LONG);
        if (timerDuration != null && !data.has(expiryKey, PersistentDataType.LONG)) {
            try {
                data.set(expiryKey, PersistentDataType.LONG, Math.addExact(System.currentTimeMillis(), timerDuration));
            } catch (ArithmeticException exception) {
                data.remove(timerDurationKey);
            }
        }
        if (uses != null && uses > 0) {
            uses--;
            data.set(usesKey, PersistentDataType.INTEGER, uses);
            if (uses == 0) {
                player.getInventory().setItemInMainHand(null);
                player.sendMessage(message("depleted"));
                return;
            }
        }
        Integer durability = data.get(durabilityKey, PersistentDataType.INTEGER);
        if (durability != null && durability > 0) {
            durability--;
            data.set(durabilityKey, PersistentDataType.INTEGER, durability);
            if (durability == 0) {
                player.getInventory().setItemInMainHand(null);
                player.sendMessage(message("broken"));
                return;
            }
            if (meta instanceof Damageable damageable) damageable.setDamage(Material.NETHERITE_AXE.getMaxDurability() - durability);
        }
        updateStatsLore(meta);
        held.setItemMeta(meta);
        player.getInventory().setItemInMainHand(held);
    }

    private boolean sellInventory(Player player, Inventory inventory) {
        if (economy == null) {
            setupEconomy();
            if (economy == null) {
                player.sendMessage(message("no-economy"));
                return false;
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
            return false;
        }

        var response = economy.depositPlayer(player, total);
        if (!response.transactionSuccess()) {
            player.sendMessage(color("&cThe sale could not be completed. Your items were not removed."));
            return false;
        }

        toSell.keySet().forEach(slot -> inventory.setItem(slot, null));
        player.sendMessage(message("sold")
                .replace("%items%", String.valueOf(itemCount))
                .replace("%money%", moneyFormat.format(total)));
        return true;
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
