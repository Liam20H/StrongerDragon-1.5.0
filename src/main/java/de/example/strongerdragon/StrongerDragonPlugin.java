package de.example.strongerdragon;

import org.bukkit.ChatColor;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.entity.Player;
import org.bukkit.Material;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.UUID;
import java.util.Locale;

public final class StrongerDragonPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private double healthMultiplier;
    private double damageMultiplier;
    private final Set<UUID> pluginGlowingPlayers = new HashSet<>();
    private final Set<UUID> playerDroppedEggs = new HashSet<>();
    private Set<UUID> lastAnnouncedHolders = new HashSet<>();
    private boolean holderTrackingInitialized;
    private long announcementIntervalTicks;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        getServer().getPluginManager().registerEvents(this, this);
        startEggSchedulers();

        if (getCommand("strongerdragon") == null) {
            getLogger().severe("Der Befehl 'strongerdragon' fehlt in plugin.yml. Plugin wird deaktiviert.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getCommand("strongerdragon").setExecutor(this);
        getCommand("strongerdragon").setTabCompleter(this);

        getLogger().info("StrongerDragon 1.5.0 aktiviert. Health=" + healthMultiplier
                + "x, Damage=" + damageMultiplier + "x");
    }

    @Override
    public void onDisable() {
        for (UUID playerId : pluginGlowingPlayers) {
            Player player = getServer().getPlayer(playerId);
            if (player != null) {
                player.removePotionEffect(PotionEffectType.GLOWING);
            }
        }
        pluginGlowingPlayers.clear();
        getServer().getScheduler().cancelTasks(this);
    }

    private void startEggSchedulers() {
        // Hält den Leuchteffekt aktiv, solange ein Spieler das Drachenei im Inventar trägt.
        getServer().getScheduler().runTaskTimer(this, this::updateDragonEggGlow, 1L, 20L);

        // Meldet regelmäßig, wer das Drachenei trägt (Intervall in config.yml).
        long announcementMinutes = getAnnouncementMinutes();
        announcementIntervalTicks = announcementMinutes * 1200L;
        getServer().getScheduler().runTaskTimer(this, this::announceDragonEggHolder,
                announcementIntervalTicks, announcementIntervalTicks);
        // Erkennt Besitzerwechsel zeitnah und meldet ihn einmalig im Chat.
        getServer().getScheduler().runTaskTimer(this, this::announceHolderChanges, 40L, 20L);
    }

    private long getAnnouncementMinutes() {
        long minutes = getConfig().getLong("egg-announcement-interval-minutes", 10L);
        if (minutes < 1L) {
            getLogger().warning("egg-announcement-interval-minutes muss mindestens 1 sein; 10 Minuten werden verwendet.");
            getConfig().set("egg-announcement-interval-minutes", 10L);
            return 10L;
        }
        if (minutes > 10080L) {
            getLogger().warning("egg-announcement-interval-minutes ist zu groß; 10080 Minuten werden verwendet.");
            getConfig().set("egg-announcement-interval-minutes", 10080L);
            return 10080L;
        }
        return minutes;
    }

    private void reloadEggSchedulers() {
        getServer().getScheduler().cancelTasks(this);
        lastAnnouncedHolders = new HashSet<>();
        holderTrackingInitialized = false;
        startEggSchedulers();
    }

    private void loadSettings() {
        healthMultiplier = readMultiplier("health-multiplier", 2.0);
        damageMultiplier = readMultiplier("damage-multiplier", 1.5);
    }

    private boolean carriesDragonEgg(Player player) {
        return player.getInventory().contains(Material.DRAGON_EGG)
                || player.getInventory().getItemInOffHand().getType() == Material.DRAGON_EGG;
    }

    private double readMultiplier(String path, double fallback) {
        double value = getConfig().getDouble(path, fallback);
        if (!Double.isFinite(value) || value <= 0.0) {
            getLogger().warning("Ungültiger Wert für " + path + "; Standardwert " + fallback + " wird verwendet.");
            getConfig().set(path, fallback);
            return fallback;
        }
        return value;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onDragonSpawn(CreatureSpawnEvent event) {
        if (!(event.getEntity() instanceof EnderDragon dragon)) {
            return;
        }

        AttributeInstance maxHealth = dragon.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealth != null) {
            maxHealth.setBaseValue(maxHealth.getBaseValue() * healthMultiplier);
            dragon.setHealth(Math.min(maxHealth.getValue(), maxHealth.getBaseValue()));
        }

        AttributeInstance attackDamage = dragon.getAttribute(Attribute.ATTACK_DAMAGE);
        if (attackDamage != null) {
            attackDamage.setBaseValue(attackDamage.getBaseValue() * damageMultiplier);
        }

        getLogger().info(String.format(Locale.ROOT,
                "Enderdrache verstärkt (Health %.2fx, Damage %.2fx).", healthMultiplier, damageMultiplier));
    }


    /** Spieler, die ein Drachenei tragen, erhalten dauerhaft den Leuchteffekt. */
    private void updateDragonEggGlow() {
        for (Player player : getServer().getOnlinePlayers()) {
            UUID playerId = player.getUniqueId();
            boolean carriesEgg = carriesDragonEgg(player);
            if (carriesEgg) {
                if (!player.hasPotionEffect(PotionEffectType.GLOWING)
                        || pluginGlowingPlayers.contains(playerId)) {
                    player.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 40, 0,
                            true, false, false));
                    pluginGlowingPlayers.add(playerId);
                }
            } else if (pluginGlowingPlayers.remove(playerId)) {
                player.removePotionEffect(PotionEffectType.GLOWING);
            }
        }
    }

    /** Gibt alle zehn Minuten (standardmäßig) nur den Namen des Drachenei-Trägers bekannt. */
    private void announceDragonEggHolder() {
        List<Player> holders = getDragonEggHolders();
        String prefix = getAnnouncementPrefix();
        if (holders.isEmpty()) {
            getServer().broadcastMessage(prefix + ChatColor.GRAY + "Aktuell trägt niemand das Drachenei.");
            return;
        }
        for (Player holder : holders) {
            getServer().broadcastMessage(prefix + ChatColor.YELLOW + holder.getName()
                    + ChatColor.GRAY + " trägt das Drachenei.");
        }
    }

    /** Meldet sofortige Besitzerwechsel als zusätzliche Server-Info, ohne Koordinaten. */
    private void announceHolderChanges() {
        Set<UUID> current = new HashSet<>();
        for (Player holder : getDragonEggHolders()) {
            current.add(holder.getUniqueId());
        }
        if (!holderTrackingInitialized) {
            lastAnnouncedHolders = current;
            holderTrackingInitialized = true;
            return;
        }
        for (Player holder : getDragonEggHolders()) {
            if (!lastAnnouncedHolders.contains(holder.getUniqueId())) {
                getServer().broadcastMessage(getAnnouncementPrefix() + ChatColor.GREEN
                        + holder.getName() + ChatColor.GRAY + " hat das Drachenei übernommen!");
            }
        }
        lastAnnouncedHolders = current;
    }

    private List<Player> getDragonEggHolders() {
        List<Player> holders = new ArrayList<>();
        for (Player player : getServer().getOnlinePlayers()) {
            if (carriesDragonEgg(player)) {
                holders.add(player);
            }
        }
        return holders;
    }

    private String getAnnouncementPrefix() {
        return ChatColor.translateAlternateColorCodes('&',
                getConfig().getString("egg-announcement-prefix", "&6[StrongerDragon] "));
    }

    /** Legt Dracheneier beim Verlassen des Servers an der Position des Spielers ab. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack stack = contents[slot];
            if (stack == null || stack.getType() != Material.DRAGON_EGG) {
                continue;
            }
            Item dropped = player.getWorld().dropItemNaturally(player.getLocation(), stack.clone());
            playerDroppedEggs.add(dropped.getUniqueId());
            player.getInventory().setItem(slot, null);
        }
        ItemStack offhand = player.getInventory().getItemInOffHand();
        if (offhand.getType() == Material.DRAGON_EGG) {
            Item dropped = player.getWorld().dropItemNaturally(player.getLocation(), offhand.clone());
            playerDroppedEggs.add(dropped.getUniqueId());
            player.getInventory().setItemInOffHand(null);
        }
        ItemStack cursor = player.getItemOnCursor();
        if (cursor.getType() == Material.DRAGON_EGG) {
            Item dropped = player.getWorld().dropItemNaturally(player.getLocation(), cursor.clone());
            playerDroppedEggs.add(dropped.getUniqueId());
            player.setItemOnCursor(null);
        }
        if (pluginGlowingPlayers.remove(player.getUniqueId())) {
            player.removePotionEffect(PotionEffectType.GLOWING);
        }
    }

    /** Ein bewusst von einem Spieler fallengelassenes Ei darf an andere Spieler
     * weitergegeben werden, auch wenn diese beim Aufheben in der Nähe stehen. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDragonEggDrop(PlayerDropItemEvent event) {
        if (event.getItemDrop().getItemStack().getType() == Material.DRAGON_EGG) {
            playerDroppedEggs.add(event.getItemDrop().getUniqueId());
        }
    }

    /** Das Drachenei kann nur aufgehoben werden, wenn kein anderer Spieler
     * innerhalb eines Radius von 10 Blöcken steht. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDragonEggPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)
                || event.getItem().getItemStack().getType() != Material.DRAGON_EGG) {
            return;
        }

        // Spieler-Drops sind ausdrücklich zur Weitergabe freigegeben.
        if (playerDroppedEggs.remove(event.getItem().getUniqueId())) {
            return;
        }

        for (Entity nearby : player.getNearbyEntities(10.0, 10.0, 10.0)) {
            if (nearby instanceof Player other
                    && other.getWorld().equals(player.getWorld())
                    && other.getLocation().distanceSquared(player.getLocation()) <= 100.0) {
                event.setCancelled(true);
                player.sendActionBar(ChatColor.RED + "Du musst allein im Umkreis von 10 Blöcken sein, um das Drachenei aufzuheben.");
                return;
            }
        }
    }

    /** Verhindert, dass Dracheneier in Container gelegt werden. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDragonEggInventoryClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (top instanceof org.bukkit.inventory.PlayerInventory) {
            return;
        }
        boolean puttingCursorIntoContainer = event.getClickedInventory() == top
                && event.getCursor().getType() == Material.DRAGON_EGG;
        boolean shiftMovingIntoContainer = event.getAction().name().equals("MOVE_TO_OTHER_INVENTORY")
                && event.getClickedInventory() != top
                && event.getCurrentItem() != null
                && event.getCurrentItem().getType() == Material.DRAGON_EGG;
        boolean hotbarSwapIntoContainer = event.getClickedInventory() == top
                && event.getHotbarButton() >= 0
                && event.getWhoClicked().getInventory().getItem(event.getHotbarButton()) != null
                && event.getWhoClicked().getInventory().getItem(event.getHotbarButton()).getType() == Material.DRAGON_EGG;

        if (puttingCursorIntoContainer || shiftMovingIntoContainer || hotbarSwapIntoContainer) {
            event.setCancelled(true);
            event.getWhoClicked().sendMessage(ChatColor.RED + "Dracheneier können nicht in Container gelegt werden.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDragonEggInventoryDrag(InventoryDragEvent event) {
        if (event.getOldCursor().getType() != Material.DRAGON_EGG) {
            return;
        }
        if (event.getView().getTopInventory() instanceof org.bukkit.inventory.PlayerInventory) {
            return;
        }
        int topSize = event.getView().getTopInventory().getSize();
        if (event.getRawSlots().stream().anyMatch(slot -> slot < topSize)) {
            event.setCancelled(true);
            event.getWhoClicked().sendMessage(ChatColor.RED + "Dracheneier können nicht in Container gelegt werden.");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDragonEggInventoryMove(InventoryMoveItemEvent event) {
        if (event.getItem().getType() == Material.DRAGON_EGG) {
            event.setCancelled(true);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("strongerdragon.admin")) {
            sender.sendMessage(ChatColor.RED + "Dafür hast du keine Berechtigung.");
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            loadSettings();
            saveConfig();
            reloadEggSchedulers();
            sender.sendMessage(ChatColor.GREEN + "StrongerDragon-Konfiguration neu geladen. "
                    + ChatColor.GRAY + "Health: " + healthMultiplier + "x, Damage: " + damageMultiplier + "x");
            return true;
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase("health")
                || args[0].equalsIgnoreCase("damage"))) {
            double value;
            try {
                value = Double.parseDouble(args[1]);
            } catch (NumberFormatException exception) {
                sender.sendMessage(ChatColor.RED + "Bitte gib eine gültige Zahl an, z. B. 2.5.");
                return true;
            }

            if (!Double.isFinite(value) || value <= 0.0) {
                sender.sendMessage(ChatColor.RED + "Der Multiplikator muss eine endliche Zahl größer als 0 sein.");
                return true;
            }

            String key;
            if (args[0].equalsIgnoreCase("health")) {
                key = "health-multiplier";
                healthMultiplier = value;
            } else {
                key = "damage-multiplier";
                damageMultiplier = value;
            }
            getConfig().set(key, value);
            saveConfig();
            sender.sendMessage(ChatColor.GREEN + key + " wurde auf " + value + " gesetzt und gespeichert.");
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("egg")) {
            List<Player> holders = getDragonEggHolders();
            if (holders.isEmpty()) {
                sender.sendMessage(getAnnouncementPrefix() + ChatColor.GRAY
                        + "Aktuell trägt niemand das Drachenei.");
            } else {
                for (Player holder : holders) {
                    sender.sendMessage(getAnnouncementPrefix() + ChatColor.YELLOW
                            + holder.getName() + ChatColor.GRAY + " trägt das Drachenei.");
                }
            }
            return true;
        }

        sender.sendMessage(ChatColor.GOLD + "StrongerDragon Befehle:");
        sender.sendMessage(ChatColor.YELLOW + "/" + label + " reload " + ChatColor.GRAY + "- Konfiguration neu laden");
        sender.sendMessage(ChatColor.YELLOW + "/" + label + " health <zahl> " + ChatColor.GRAY + "- Lebensmultiplikator setzen");
        sender.sendMessage(ChatColor.YELLOW + "/" + label + " damage <zahl> " + ChatColor.GRAY + "- Schadensmultiplikator setzen");
        sender.sendMessage(ChatColor.YELLOW + "/" + label + " egg " + ChatColor.GRAY + "- aktuellen Drachenei-Träger anzeigen");
        sender.sendMessage(ChatColor.GRAY + "Änderungen gelten für neu spawnende Enderdrachen.");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("strongerdragon.admin")) {
            return List.of();
        }
        if (args.length == 1) {
            return List.of("reload", "health", "damage", "egg").stream()
                    .filter(option -> option.startsWith(args[0].toLowerCase(Locale.ROOT)))
                    .toList();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("health")
                || args[0].equalsIgnoreCase("damage"))) {
            return List.of("1.0", "1.5", "2.0", "3.0", "5.0").stream()
                    .filter(option -> option.startsWith(args[1]))
                    .toList();
        }
        return List.of();
    }
}
