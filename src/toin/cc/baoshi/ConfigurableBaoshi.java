package toin.cc.baoshi;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.block.Action;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.projectiles.ProjectileSource;

public final class ConfigurableBaoshi extends JavaPlugin implements Listener {
    private static final String MARKER_PREFIX = "\u00a70[baoshi:";
    private static final Pattern MARKER = Pattern.compile("\u00a70\\[baoshi:([A-Za-z0-9_-]+):(\\d+):([A-Z_]+):([0-9]+(?:\\.[0-9]+)?)\\]");
    private static final String INVISIBLE_MARKER_PREFIX = "\u00a7k\u00a7l\u00a7m\u00a7n\u00a7o";
    private static final String INVISIBLE_MARKER_SUFFIX = "\u00a7r";
    private static final Pattern INVISIBLE_MARKER = Pattern.compile("\u00a7k\u00a7l\u00a7m\u00a7n\u00a7o((?:\u00a7[0-9a-f])+)\u00a7r");
    private static final Map<String, LegacyGem> LEGACY_GEMS = legacyGems();

    private final Map<String, PendingSocket> pendingSockets = new HashMap<String, PendingSocket>();
    private final Random random = new Random();
    private volatile Settings settings;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        saveResource("items.yml", false);
        if (!reloadSettings()) {
            getLogger().severe("config.yml initial load failed; plugin is disabled.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, new Runnable() {
            @Override
            public void run() {
                restoreInfiniteDurability();
            }
        }, 1L, 1L);
        getLogger().info("Loaded " + settings.gems.size() + " configurable gem families.");
        getLogger().info("Configuration directory: " + getDataFolder().getAbsolutePath());
    }

    private boolean reloadSettings() {
        try {
            File configFile = new File(getDataFolder(), "config.yml");
            File itemsFile = new File(getDataFolder(), "items.yml");
            if (!configFile.isFile() || !itemsFile.isFile()) {
                throw new IllegalArgumentException("config.yml or items.yml is missing");
            }
            installBundledGemDefaults(configFile);
            Settings loaded = Settings.load(YamlConfiguration.loadConfiguration(configFile),
                    YamlConfiguration.loadConfiguration(itemsFile));
            settings = loaded;
            pendingSockets.clear();
            getLogger().info("Reloaded configuration from " + configFile.getAbsolutePath());
            return true;
        } catch (Exception ex) {
            getLogger().severe("Invalid config.yml: " + ex.getMessage());
            return false;
        }
    }

    /** Adds newly bundled gems without replacing server-owner settings. */
    private void installBundledGemDefaults(File configFile) throws IOException {
        YamlConfiguration live = YamlConfiguration.loadConfiguration(configFile);
        InputStream stream = getResource("config.yml");
        if (stream == null) {
            throw new IOException("embedded config.yml is missing");
        }
        Reader reader = new InputStreamReader(stream, "UTF-8");
        YamlConfiguration defaults;
        try {
            defaults = YamlConfiguration.loadConfiguration(reader);
        } finally {
            reader.close();
        }

        if (mergeBundledGemDefaults(live, defaults)) {
            live.save(configFile);
            getLogger().info("Installed missing bundled gem configuration.");
        }
    }

    private static boolean mergeBundledGemDefaults(FileConfiguration live, FileConfiguration defaults) {
        boolean changed = false;
        List<String> commandOrder = new ArrayList<String>(live.getStringList("command-order"));
        boolean hasExplicitCommandOrder = !commandOrder.isEmpty();
        for (String gemKey : Arrays.asList("baoji", "jingji")) {
            if (!live.isConfigurationSection("gems." + gemKey)) {
                ConfigurationSection bundledGem = defaults.getConfigurationSection("gems." + gemKey);
                if (bundledGem == null) {
                    throw new IllegalArgumentException("embedded gem configuration is missing: " + gemKey);
                }
                copySectionValues(bundledGem, live, "gems." + gemKey);
                changed = true;
            }
            if (hasExplicitCommandOrder && !commandOrder.contains(gemKey)) {
                commandOrder.add(gemKey);
                changed = true;
            }
        }
        if (hasExplicitCommandOrder) {
            live.set("command-order", commandOrder);
        }
        return changed;
    }

    private static void copySectionValues(ConfigurationSection source, FileConfiguration target, String targetPath) {
        for (String relativePath : source.getKeys(true)) {
            if (!source.isConfigurationSection(relativePath)) {
                target.set(targetPath + "." + relativePath, source.get(relativePath));
            }
        }
    }

    @Override
    public boolean onCommand(org.bukkit.command.CommandSender sender, org.bukkit.command.Command command,
            String label, String[] args) {
        if (!"baoshi".equalsIgnoreCase(command.getName())) {
            return false;
        }
        if (!sender.isOp()) {
            return true;
        }
        if (args.length == 1 && "reload".equalsIgnoreCase(args[0])) {
            if (reloadSettings()) {
                sender.sendMessage("\u00a7a[宝石] 配置重载成功。");
            } else {
                sender.sendMessage("\u00a7c[宝石] 配置无效，已保留上一份有效配置。请查看控制台。");
            }
            return true;
        }
        if (args.length >= 2 && ("adhesive".equalsIgnoreCase(args[0]) || "黏合剂".equals(args[0]))) {
            Player target = Bukkit.getPlayer(args[1]);
            if (target == null) {
                sender.sendMessage("\u00a7c玩家不在线。 ");
                return true;
            }
            int amount = 1;
            if (args.length >= 3) {
                try {
                    amount = Integer.parseInt(args[2]);
                } catch (NumberFormatException ex) {
                    sender.sendMessage("\u00a7c数量必须是正整数。 ");
                    return true;
                }
            }
            if (amount < 1 || amount > 64) {
                sender.sendMessage("\u00a7c数量必须在 1 到 64 之间。 ");
                return true;
            }
            ItemStack adhesive = settings.fusion.adhesive.create(Collections.<String, String>emptyMap());
            adhesive.setAmount(amount);
            target.getInventory().addItem(adhesive);
            sender.sendMessage("\u00a7a已给予 " + target.getName() + " 宝石黏合剂 x" + amount + "。 ");
            return true;
        }
        if (args.length == 2 && "refresh".equalsIgnoreCase(args[0])) {
            Player target = Bukkit.getPlayer(args[1]);
            if (target == null) {
                sender.sendMessage("\u00a7c玩家不在线。 ");
                return true;
            }
            int refreshed = refreshSocketLore(target);
            sender.sendMessage("\u00a7a已重排 " + target.getName() + " 的 " + refreshed + " 件宝石装备。 ");
            return true;
        }
        if (args.length == 3) {
            int family;
            int level;
            try {
                family = Integer.parseInt(args[0]);
                level = Integer.parseInt(args[1]);
            } catch (NumberFormatException ex) {
                sender.sendMessage("\u00a7c类型和等级必须是数字。");
                return true;
            }
            if (family < 1 || family > settings.commandOrder.size()) {
                sender.sendMessage("\u00a7c宝石类型不存在。");
                return true;
            }
            GemDefinition gem = settings.gems.get(settings.commandOrder.get(family - 1));
            GemLevel gemLevel = gem == null ? null : gem.levels.get(Integer.valueOf(level));
            Player target = Bukkit.getPlayer(args[2]);
            if (target == null) {
                sender.sendMessage("\u00a7c玩家不在线。");
                return true;
            }
            if (gemLevel == null) {
                sender.sendMessage("\u00a7c该宝石等级不存在。");
                return true;
            }
            target.getInventory().addItem(gemLevel.item.create(gemLevel.placeholders(gem, level)));
            sender.sendMessage("\u00a7a已给予 " + target.getName() + " " + gemLevel.item.name(gemLevel.placeholders(gem, level)) + "\u00a7a。 ");
            return true;
        }
        sender.sendMessage("\u00a7e用法: /baoshi <类型> <等级> <玩家>");
        sender.sendMessage("\u00a7e黏合剂: /baoshi adhesive <玩家> [数量]");
        sender.sendMessage("\u00a7e重排宝石描述: /baoshi refresh <玩家>");
        sender.sendMessage("\u00a7e重载: /baoshi reload");
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!event.isRightClick() || !(event.getWhoClicked() instanceof Player) || event.getRawSlot() < 0) {
            return;
        }
        Player player = (Player) event.getWhoClicked();
        ItemStack current = event.getCurrentItem();
        if (current == null || current.getType() == Material.AIR) {
            return;
        }
        PendingSocket pending = pendingSockets.get(player.getName());
        if (pending != null) {
            event.setCancelled(true);
            pendingSockets.remove(player.getName());
            if (event.getInventory().getType() != InventoryType.CRAFTING) {
                player.closeInventory();
                player.sendMessage("\u00a7c请在自己的背包中右键装备完成镶嵌。");
                return;
            }
            if (!pending.gem.targets(current, settings)) {
                player.closeInventory();
                player.sendMessage("\u00a7c该宝石不能镶嵌到此装备。");
                return;
            }
            if (!removeGem(player, pending.gem, pending.level)) {
                player.closeInventory();
                player.sendMessage("\u00a7c找不到用于镶嵌的宝石，操作已取消。");
                return;
            }
            event.setCurrentItem(socket(current, pending.gem, pending.level));
            player.closeInventory();
            player.sendMessage("\u00a7a镶嵌成功。 ");
            return;
        }

        GemMatch match = settings.matchGem(current);
        if (match != null) {
            event.setCancelled(true);
            pendingSockets.put(player.getName(), new PendingSocket(match.gem, match.level));
            player.closeInventory();
            player.sendMessage("\u00a7a请打开背包，在装备上右键完成镶嵌；右键空位可取消。 ");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack hand = event.getPlayer().getItemInHand();
        GemMatch match = settings.matchGem(hand);
        if (match == null) {
            return;
        }
        fuse(event.getPlayer(), match);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pendingSockets.remove(event.getPlayer().getName());
    }

    private void fuse(Player player, GemMatch match) {
        Integer next = match.gem.nextLevel(match.level);
        if (next == null) {
            player.sendMessage("\u00a7c该宝石已达到最高等级，无法继续合成。 ");
            return;
        }
        if (countGems(player, match.gem, match.level) < settings.fusion.count) {
            player.sendMessage("\u00a7c合成需要 " + settings.fusion.count + " 个同等级同类型宝石。 ");
            return;
        }
        boolean needsAdhesive = match.level.intValue() >= settings.fusion.adhesiveRequiredFrom;
        if (needsAdhesive && countTemplate(player, settings.fusion.adhesive) < 1) {
            player.sendMessage("\u00a7c合成该等级需要宝石黏合剂。 ");
            return;
        }
        removeGems(player, match.gem, match.level, settings.fusion.count);
        if (needsAdhesive) {
            removeTemplate(player, settings.fusion.adhesive, 1);
        }
        GemLevel nextLevel = match.gem.levels.get(next);
        player.getInventory().addItem(nextLevel.item.create(nextLevel.placeholders(match.gem, next.intValue())));
        player.sendMessage("\u00a7a合成成功。 ");
    }

    private ItemStack socket(ItemStack item, GemDefinition gem, int level) {
        ItemMeta meta = item.getItemMeta();
        List<String> lore = meta.hasLore() ? new ArrayList<String>(meta.getLore()) : new ArrayList<String>();
        Map<String, SocketEntry> entries = readSocketEntries(lore);
        migrateLegacyEntries(lore, entries);
        removeAllSocketBlocks(lore);
        removeCompactSocketLine(lore, settings.socketSection);
        removeAllLegacyLines(lore);
        GemLevel gemLevel = gem.levels.get(Integer.valueOf(level));
        // The marker stores the equipment's current damage for this effect. It gives
        // Mod items a reliable fallback even when their durability change bypasses Bukkit.
        double markerValue = gem.effect == Effect.INFINITE_DURABILITY
                ? item.getDurability() : gemLevel.value;
        entries.put(gem.key, new SocketEntry(gem.key, level, gem.effect, markerValue));
        int insertion = afterRefiningLore(lore);
        lore.add(insertion, settings.socketSection);
        lore.addAll(insertion + 1, socketLoreLines(entries.values()));
        meta.setLore(lore);
        item.setItemMeta(meta);
        if (gem.effect == Effect.THORNS) {
            int thornsLevel = retainedThornsLevel(item.getEnchantmentLevel(Enchantment.THORNS), gemLevel.value);
            item.addUnsafeEnchantment(Enchantment.THORNS, thornsLevel);
        }
        return item;
    }

    private static int retainedThornsLevel(int existingLevel, double gemValue) {
        return Math.max(existingLevel, (int) Math.round(gemValue));
    }

    private Map<String, SocketEntry> readSocketEntries(List<String> lore) {
        Map<String, SocketEntry> entries = new LinkedHashMap<String, SocketEntry>();
        for (String line : lore) {
            Matcher matcher = MARKER.matcher(line);
            while (matcher.find()) {
                addSocketEntry(entries, matcher.group(1), matcher.group(2), matcher.group(3), matcher.group(4), line);
            }
            Matcher invisible = INVISIBLE_MARKER.matcher(line);
            while (invisible.find()) {
                String[] parts = decodeInvisibleMarker(invisible.group(1)).split(":", 4);
                if (parts.length == 4) {
                    addSocketEntry(entries, parts[0], parts[1], parts[2], parts[3], line);
                } else {
                    getLogger().warning("Ignoring invalid invisible gem marker on an item: " + line);
                }
            }
        }
        return entries;
    }

    private void addSocketEntry(Map<String, SocketEntry> entries, String key, String level, String effect,
            String value, String source) {
        try {
            entries.put(key, new SocketEntry(key, Integer.parseInt(level),
                    Effect.valueOf(effect), Double.parseDouble(value)));
        } catch (IllegalArgumentException ex) {
            getLogger().warning("Ignoring invalid gem marker on an item: " + source);
        }
    }

    private void migrateLegacyEntries(List<String> lore, Map<String, SocketEntry> entries) {
        for (LegacyGem legacy : LEGACY_GEMS.values()) {
            if (hasEffect(entries.values(), legacy.effect)) continue;
            int legacyLevel = legacy.level(lore);
            if (legacyLevel < 1) continue;
            GemDefinition definition = definitionForEffect(legacy.effect);
            if (definition != null && definition.levels.containsKey(Integer.valueOf(legacyLevel))) {
                entries.put(definition.key, new SocketEntry(definition.key, legacyLevel, legacy.effect,
                        legacy.values[legacyLevel - 1]));
            }
        }
    }

    private GemDefinition definitionForEffect(Effect effect) {
        for (GemDefinition definition : settings.gems.values()) {
            if (definition.effect == effect) return definition;
        }
        return null;
    }

    private static boolean hasEffect(Collection<SocketEntry> entries, Effect effect) {
        for (SocketEntry entry : entries) {
            if (entry.effect == effect) return true;
        }
        return false;
    }

    private List<String> socketLoreLines(Collection<SocketEntry> entries) {
        List<String> lines = new ArrayList<String>();
        for (SocketEntry entry : entries) {
            GemDefinition definition = settings.gems.get(entry.key);
            GemLevel level = definition == null ? null : definition.levels.get(Integer.valueOf(entry.level));
            if (definition != null && level != null) {
                List<String> parts = new ArrayList<String>();
                Map<String, String> placeholders = level.placeholders(definition, entry.level);
                placeholders.put("%value%", formatValue(entry.value));
                for (String line : level.socketLore) {
                    parts.add(replace(line, placeholders));
                }
                lines.add(settings.socketLinePrefix + join(parts, settings.socketPartSeparator) + entry.marker());
            }
        }
        return lines;
    }

    private static String join(List<String> values, String separator) {
        StringBuilder result = new StringBuilder();
        for (String value : values) {
            if (result.length() > 0) {
                result.append(separator);
            }
            result.append(value);
        }
        return result.toString();
    }

    private static String formatValue(double value) {
        return value == Math.rint(value) ? String.valueOf((int) value) : String.valueOf(value);
    }

    private static void removeAllSocketBlocks(List<String> lore) {
        for (int index = 0; index < lore.size();) {
            String line = lore.get(index);
            if (line.startsWith(MARKER_PREFIX) && line.endsWith(":begin]")) {
                int end = index + 1;
                while (end < lore.size() && !(lore.get(end).startsWith(MARKER_PREFIX) && lore.get(end).endsWith(":end]"))) {
                    end++;
                }
                int removeTo = end < lore.size() ? end : index;
                for (int remove = removeTo; remove >= index; remove--) lore.remove(remove);
                continue;
            }
            if (line.startsWith(MARKER_PREFIX) || MARKER.matcher(line).find()
                    || INVISIBLE_MARKER.matcher(line).find()) lore.remove(index);
            else index++;
        }
    }

    private static void removeCompactSocketLine(List<String> lore, String section) {
        for (int index = lore.size() - 1; index >= 0; index--) {
            if (!section.equals(lore.get(index))) {
                continue;
            }
            lore.remove(index);
            while (index < lore.size() && hasSocketMarker(lore.get(index))) lore.remove(index);
        }
    }

    private static boolean hasSocketMarker(String line) {
        return line.contains(MARKER_PREFIX) || INVISIBLE_MARKER.matcher(line).find();
    }

    private static int afterRefiningLore(List<String> lore) {
        int insertion = 0;
        for (int index = 0; index < lore.size(); index++) {
            if (strip(lore.get(index)).contains("淬炼属性:")) {
                insertion = index + 1;
            }
        }
        return insertion;
    }

    private static void removeLegacyLines(List<String> lore, Effect effect) {
        LegacyGem legacy = LEGACY_GEMS.get(effect.name());
        if (legacy == null) {
            return;
        }
        for (int index = lore.size() - 1; index >= 0; index--) {
            if (strip(lore.get(index)).contains(legacy.name)) {
                lore.remove(index);
            }
        }
    }

    private static void removeAllLegacyLines(List<String> lore) {
        for (LegacyGem legacy : LEGACY_GEMS.values()) removeLegacyLines(lore, legacy.effect);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        double damage = event.getDamage();
        Player attacker = attacker(event.getDamager());
        if (attacker != null) {
            ItemStack weapon = attacker.getItemInHand();
            if (weapon != null && weapon.getTypeId() != 261) {
                damage += effectTotal(weapon, Effect.DAMAGE_ADD);
                applyFire(event.getEntity(), effectMaximum(weapon, Effect.FIRE_SECONDS));
            }
        }
        Player shooter = arrowShooter(event.getDamager());
        if (shooter != null) {
            ItemStack weapon = shooter.getItemInHand();
            damage += effectTotal(weapon, Effect.DAMAGE_ADD);
            applyFire(event.getEntity(), effectMaximum(weapon, Effect.FIRE_SECONDS));
        }

        if (event.getEntity() instanceof Player) {
            Player defender = (Player) event.getEntity();
            for (ItemStack armor : defender.getInventory().getArmorContents()) {
                if (armor == null) {
                    continue;
                }
                double chance = effectTotal(armor, Effect.DODGE_PERCENT);
                if (chance > 0.0D && random.nextDouble() * 100.0D < chance) {
                    event.setCancelled(true);
                    if (event.getDamager() instanceof Player) {
                        ((Player) event.getDamager()).sendMessage("\u00a7c对方闪避了你的攻击。 ");
                    }
                    defender.sendMessage("\u00a7a你闪避了对方的攻击。 ");
                    return;
                }
            }
            for (ItemStack armor : defender.getInventory().getArmorContents()) {
                damage -= effectTotal(armor, Effect.DAMAGE_REDUCTION);
            }
        }
        event.setDamage(Math.max(1.0D, damage));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onItemDamage(PlayerItemDamageEvent event) {
        if (hasEffect(event.getItem(), Effect.INFINITE_DURABILITY)) {
            event.setCancelled(true);
        }
    }

    private void restoreInfiniteDurability() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerInventory inventory = player.getInventory();
            for (ItemStack item : inventory.getContents()) {
                restoreInfiniteDurability(item);
            }
            for (ItemStack item : inventory.getArmorContents()) {
                restoreInfiniteDurability(item);
            }
        }
    }

    private void restoreInfiniteDurability(ItemStack item) {
        Double lockedDurability = effectValue(item, Effect.INFINITE_DURABILITY);
        if (lockedDurability == null) {
            return;
        }
        int target = (int) Math.round(lockedDurability.doubleValue());
        if (item.getDurability() > target) {
            item.setDurability((short) target);
        }
    }

    private static Player attacker(Entity entity) {
        return entity instanceof Player ? (Player) entity : null;
    }

    private static Player arrowShooter(Entity entity) {
        if (!(entity instanceof Arrow)) {
            return null;
        }
        ProjectileSource source = ((Arrow) entity).getShooter();
        return source instanceof Player ? (Player) source : null;
    }

    private static void applyFire(Entity target, double seconds) {
        if (seconds > 0.0D) {
            target.setFireTicks(Math.max(target.getFireTicks(), (int) Math.round(seconds * 20.0D)));
        }
    }

    private double effectTotal(ItemStack item, Effect effect) {
        double total = 0.0D;
        for (AppliedEffect applied : effects(item)) {
            if (applied.effect == effect) {
                total += applied.value;
            }
        }
        return total;
    }

    private double effectMaximum(ItemStack item, Effect effect) {
        double maximum = 0.0D;
        for (AppliedEffect applied : effects(item)) {
            if (applied.effect == effect) {
                maximum = Math.max(maximum, applied.value);
            }
        }
        return maximum;
    }

    private boolean hasEffect(ItemStack item, Effect effect) {
        return effectValue(item, effect) != null;
    }

    private Double effectValue(ItemStack item, Effect effect) {
        for (AppliedEffect applied : effects(item)) {
            if (applied.effect == effect) {
                return Double.valueOf(applied.value);
            }
        }
        return null;
    }

    private List<AppliedEffect> effects(ItemStack item) {
        if (item == null || !item.hasItemMeta() || !item.getItemMeta().hasLore()) {
            return Collections.emptyList();
        }
        List<AppliedEffect> found = new ArrayList<AppliedEffect>();
        Set<Effect> markedEffects = new HashSet<Effect>();
        for (String line : item.getItemMeta().getLore()) {
            Matcher matcher = MARKER.matcher(line);
            while (matcher.find()) {
                try {
                    Effect effect = Effect.valueOf(matcher.group(3));
                    found.add(new AppliedEffect(effect, Double.parseDouble(matcher.group(4))));
                    markedEffects.add(effect);
                } catch (IllegalArgumentException ex) {
                    getLogger().warning("Ignoring invalid gem marker on an item: " + line);
                }
            }
            Matcher invisible = INVISIBLE_MARKER.matcher(line);
            while (invisible.find()) {
                String[] parts = decodeInvisibleMarker(invisible.group(1)).split(":", 4);
                if (parts.length != 4) {
                    getLogger().warning("Ignoring invalid invisible gem marker on an item: " + line);
                    continue;
                }
                try {
                    Effect effect = Effect.valueOf(parts[2]);
                    found.add(new AppliedEffect(effect, Double.parseDouble(parts[3])));
                    markedEffects.add(effect);
                } catch (IllegalArgumentException ex) {
                    getLogger().warning("Ignoring invalid invisible gem marker on an item: " + line);
                }
            }
        }
        for (LegacyGem legacy : LEGACY_GEMS.values()) {
            if (markedEffects.contains(legacy.effect)) {
                continue;
            }
            int level = legacy.level(item.getItemMeta().getLore());
            if (level > 0) {
                found.add(new AppliedEffect(legacy.effect, legacy.values[level - 1]));
            }
        }
        return found;
    }

    private int refreshSocketLore(Player player) {
        int refreshed = 0;
        PlayerInventory inventory = player.getInventory();
        for (ItemStack item : inventory.getContents()) {
            if (refreshSocketLore(item)) refreshed++;
        }
        for (ItemStack item : inventory.getArmorContents()) {
            if (refreshSocketLore(item)) refreshed++;
        }
        return refreshed;
    }

    private boolean refreshSocketLore(ItemStack item) {
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        if (!meta.hasLore()) {
            return false;
        }
        List<String> lore = new ArrayList<String>(meta.getLore());
        Map<String, SocketEntry> entries = readSocketEntries(lore);
        migrateLegacyEntries(lore, entries);
        if (entries.isEmpty()) {
            return false;
        }
        removeAllSocketBlocks(lore);
        removeCompactSocketLine(lore, settings.socketSection);
        removeAllLegacyLines(lore);
        int insertion = afterRefiningLore(lore);
        lore.add(insertion, settings.socketSection);
        lore.addAll(insertion + 1, socketLoreLines(entries.values()));
        meta.setLore(lore);
        item.setItemMeta(meta);
        return true;
    }

    private int countGems(Player player, GemDefinition gem, int level) {
        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            GemMatch match = settings.matchGem(item);
            if (match != null && match.gem.key.equals(gem.key) && match.level.intValue() == level) {
                count += item.getAmount();
            }
        }
        return count;
    }

    private boolean removeGem(Player player, GemDefinition gem, int level) {
        return removeGems(player, gem, level, 1);
    }

    private boolean removeGems(Player player, GemDefinition gem, int level, int amount) {
        int remaining = amount;
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize() && remaining > 0; slot++) {
            ItemStack item = inventory.getItem(slot);
            GemMatch match = settings.matchGem(item);
            if (match == null || !match.gem.key.equals(gem.key) || match.level.intValue() != level) {
                continue;
            }
            int taken = Math.min(remaining, item.getAmount());
            item.setAmount(item.getAmount() - taken);
            remaining -= taken;
            if (item.getAmount() <= 0) {
                inventory.setItem(slot, null);
            } else {
                inventory.setItem(slot, item);
            }
        }
        return remaining == 0;
    }

    private int countTemplate(Player player, ItemTemplate template) {
        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (template.matches(item, Collections.<String, String>emptyMap())) {
                count += item.getAmount();
            }
        }
        return count;
    }

    private void removeTemplate(Player player, ItemTemplate template, int amount) {
        int remaining = amount;
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize() && remaining > 0; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (!template.matches(item, Collections.<String, String>emptyMap())) {
                continue;
            }
            int taken = Math.min(remaining, item.getAmount());
            item.setAmount(item.getAmount() - taken);
            remaining -= taken;
            inventory.setItem(slot, item.getAmount() <= 0 ? null : item);
        }
    }

    private static String strip(String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }

    private static String color(String text) {
        return text == null ? "" : text.replace('&', '\u00a7');
    }

    private static String replace(String text, Map<String, String> placeholders) {
        String result = color(text);
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            result = result.replace(entry.getKey(), entry.getValue());
        }
        return result;
    }

    private static Map<String, LegacyGem> legacyGems() {
        Map<String, LegacyGem> legacy = new HashMap<String, LegacyGem>();
        legacy.put(Effect.DAMAGE_ADD.name(), new LegacyGem("青鳞石", Effect.DAMAGE_ADD, new double[] {5, 10, 20, 40, 100}));
        legacy.put(Effect.FIRE_SECONDS.name(), new LegacyGem("落凤石", Effect.FIRE_SECONDS, new double[] {2, 5, 15, 30, 180}));
        legacy.put(Effect.DODGE_PERCENT.name(), new LegacyGem("烟灵玉", Effect.DODGE_PERCENT, new double[] {1, 2, 3, 5, 10}));
        legacy.put(Effect.DAMAGE_REDUCTION.name(), new LegacyGem("水夕石", Effect.DAMAGE_REDUCTION, new double[] {2, 4, 8, 12, 25}));
        return legacy;
    }

    private enum Effect {
        DAMAGE_ADD, FIRE_SECONDS, DODGE_PERCENT, DAMAGE_REDUCTION, INFINITE_DURABILITY, LORE_ONLY, THORNS
    }

    private static final class PendingSocket {
        final GemDefinition gem;
        final int level;
        PendingSocket(GemDefinition gem, int level) { this.gem = gem; this.level = level; }
    }

    private static final class AppliedEffect {
        final Effect effect;
        final double value;
        AppliedEffect(Effect effect, double value) { this.effect = effect; this.value = value; }
    }

    private static final class SocketEntry {
        final String key;
        final int level;
        final Effect effect;
        final double value;
        SocketEntry(String key, int level, Effect effect, double value) {
            this.key = key;
            this.level = level;
            this.effect = effect;
            this.value = value;
        }
        String marker() {
            String payload = key + ":" + level + ":" + effect.name() + ":" + value;
            StringBuilder marker = new StringBuilder(INVISIBLE_MARKER_PREFIX);
            for (int index = 0; index < payload.length(); index++) {
                int value = payload.charAt(index);
                marker.append('\u00a7').append(Character.forDigit((value >>> 4) & 0xF, 16));
                marker.append('\u00a7').append(Character.forDigit(value & 0xF, 16));
            }
            return marker.append(INVISIBLE_MARKER_SUFFIX).toString();
        }
    }

    private static String decodeInvisibleMarker(String encoded) {
        StringBuilder decoded = new StringBuilder();
        for (int index = 0; index + 3 < encoded.length(); index += 4) {
            int high = Character.digit(encoded.charAt(index + 1), 16);
            int low = Character.digit(encoded.charAt(index + 3), 16);
            if (high < 0 || low < 0) {
                return "";
            }
            decoded.append((char) ((high << 4) | low));
        }
        return decoded.toString();
    }

    private static final class LegacyGem {
        final String name;
        final Effect effect;
        final double[] values;
        LegacyGem(String name, Effect effect, double[] values) { this.name = name; this.effect = effect; this.values = values; }
        int level(List<String> lore) {
            String[] numerals = {"一", "二", "三", "四", "五"};
            for (String line : lore) {
                String plain = strip(line);
                for (int index = 0; index < numerals.length; index++) {
                    if (plain.contains(numerals[index] + "级" + name)) {
                        return index + 1;
                    }
                }
            }
            return 0;
        }
    }

    private static final class GemMatch {
        final GemDefinition gem;
        final Integer level;
        GemMatch(GemDefinition gem, Integer level) { this.gem = gem; this.level = level; }
    }

    private static final class Settings {
        final Map<String, GemDefinition> gems;
        final List<String> commandOrder;
        final Map<String, List<ItemMatcher>> allowedItems;
        final String socketSection;
        final String socketLinePrefix;
        final String socketPartSeparator;
        final Fusion fusion;

        Settings(Map<String, GemDefinition> gems, List<String> commandOrder, Map<String, List<ItemMatcher>> allowedItems,
                String socketSection, String socketLinePrefix, String socketPartSeparator, Fusion fusion) {
            this.gems = gems;
            this.commandOrder = commandOrder;
            this.allowedItems = allowedItems;
            this.socketSection = socketSection;
            this.socketLinePrefix = socketLinePrefix;
            this.socketPartSeparator = socketPartSeparator;
            this.fusion = fusion;
        }

        boolean matchesTarget(ItemStack item, Set<String> targets) {
            for (String target : targets) {
                List<ItemMatcher> matchers = allowedItems.get(target);
                if (matchers == null) continue;
                for (ItemMatcher matcher : matchers) {
                    if (matcher.matches(item)) return true;
                }
            }
            return false;
        }

        GemMatch matchGem(ItemStack item) {
            if (item == null || item.getType() == Material.AIR) {
                return null;
            }
            for (GemDefinition gem : gems.values()) {
                for (Map.Entry<Integer, GemLevel> entry : gem.levels.entrySet()) {
                    if (entry.getValue().item.matches(item, entry.getValue().placeholders(gem, entry.getKey().intValue()))) {
                        return new GemMatch(gem, entry.getKey());
                    }
                }
            }
            return null;
        }

        static Settings load(FileConfiguration config, FileConfiguration itemsConfig) {
            Map<String, List<ItemMatcher>> allowedItems = loadAllowedItems(itemsConfig);
            String section = color(config.getString("socket.section-lore", "&e&l宝石镶嵌"));
            String linePrefix = color(config.getString("socket.line-prefix", "&7  - "));
            String partSeparator = color(config.getString("socket.part-separator", " "));
            Fusion fusion = Fusion.load(config.getConfigurationSection("fusion"));
            ConfigurationSection gemSection = config.getConfigurationSection("gems");
            if (gemSection == null || gemSection.getKeys(false).isEmpty()) {
                throw new IllegalArgumentException("gems must define at least one gem family");
            }
            Map<String, GemDefinition> gems = new LinkedHashMap<String, GemDefinition>();
            for (String key : gemSection.getKeys(false)) {
                if (!key.matches("[A-Za-z0-9_-]+")) {
                    throw new IllegalArgumentException("gem key must be alphanumeric: " + key);
                }
                GemDefinition gem = GemDefinition.load(key, gemSection.getConfigurationSection(key), allowedItems.keySet());
                gems.put(key, gem);
            }
            List<String> order = config.getStringList("command-order");
            if (order.isEmpty()) {
                order = new ArrayList<String>(gems.keySet());
            }
            for (String key : order) {
                if (!gems.containsKey(key)) {
                    throw new IllegalArgumentException("command-order contains unknown gem: " + key);
                }
            }
            return new Settings(gems, Collections.unmodifiableList(new ArrayList<String>(order)), allowedItems,
                    section, linePrefix, partSeparator, fusion);
        }

        private static Map<String, List<ItemMatcher>> loadAllowedItems(FileConfiguration itemsConfig) {
            Map<String, List<ItemMatcher>> result = new LinkedHashMap<String, List<ItemMatcher>>();
            for (String category : itemsConfig.getKeys(false)) {
                if (!itemsConfig.isList(category)) continue;
                List<ItemMatcher> matchers = new ArrayList<ItemMatcher>();
                for (String entry : itemsConfig.getStringList(category)) {
                    matchers.add(ItemMatcher.parse(entry));
                }
                if (matchers.isEmpty()) throw new IllegalArgumentException("items.yml category is empty: " + category);
                result.put(category.toUpperCase(Locale.ROOT), Collections.unmodifiableList(matchers));
            }
            if (result.isEmpty()) throw new IllegalArgumentException("items.yml has no equipment categories");
            return Collections.unmodifiableMap(result);
        }
    }

    private static final class Fusion {
        final int count;
        final int adhesiveRequiredFrom;
        final ItemTemplate adhesive;
        Fusion(int count, int adhesiveRequiredFrom, ItemTemplate adhesive) {
            this.count = count; this.adhesiveRequiredFrom = adhesiveRequiredFrom; this.adhesive = adhesive;
        }
        static Fusion load(ConfigurationSection section) {
            if (section == null) throw new IllegalArgumentException("fusion section is required");
            int count = section.getInt("count", 5);
            int threshold = section.getInt("adhesive-required-from-level", 4);
            if (count < 2 || threshold < 1) throw new IllegalArgumentException("invalid fusion rules");
            return new Fusion(count, threshold, ItemTemplate.load(section.getConfigurationSection("adhesive"), "fusion.adhesive"));
        }
    }

    private static final class GemDefinition {
        final String key;
        final Effect effect;
        final Set<String> targets;
        final Map<Integer, GemLevel> levels;
        GemDefinition(String key, Effect effect, Set<String> targets, Map<Integer, GemLevel> levels) {
            this.key = key; this.effect = effect; this.targets = targets; this.levels = levels;
        }
        boolean targets(ItemStack item, Settings settings) {
            return settings.matchesTarget(item, targets);
        }
        Integer nextLevel(Integer level) {
            List<Integer> levelsList = new ArrayList<Integer>(levels.keySet());
            Collections.sort(levelsList);
            int index = levelsList.indexOf(level);
            return index >= 0 && index + 1 < levelsList.size() ? levelsList.get(index + 1) : null;
        }
        static GemDefinition load(String key, ConfigurationSection section, Set<String> categories) {
            if (section == null) throw new IllegalArgumentException("missing gem section " + key);
            Effect effect;
            try { effect = Effect.valueOf(section.getString("effect", "").toUpperCase(Locale.ROOT)); }
            catch (Exception ex) { throw new IllegalArgumentException("unknown effect for " + key); }
            Set<String> targets = new HashSet<String>();
            for (String target : section.getStringList("targets")) {
                String normalized = target.toUpperCase(Locale.ROOT);
                if ("WEAPON".equals(normalized)) {
                    targets.add("HAND");
                } else if ("ARMOR".equals(normalized)) {
                    for (String armorCategory : Arrays.asList("HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS")) {
                        if (categories.contains(armorCategory)) targets.add(armorCategory);
                    }
                } else {
                    targets.add(normalized);
                }
            }
            if (targets.isEmpty() || !categories.containsAll(targets)) {
                throw new IllegalArgumentException("invalid targets for " + key);
            }
            ConfigurationSection levelSection = section.getConfigurationSection("levels");
            if (levelSection == null || levelSection.getKeys(false).isEmpty()) {
                throw new IllegalArgumentException("gem " + key + " has no levels");
            }
            Map<Integer, GemLevel> levels = new LinkedHashMap<Integer, GemLevel>();
            for (String levelKey : levelSection.getKeys(false)) {
                int level;
                try { level = Integer.parseInt(levelKey); } catch (NumberFormatException ex) { throw new IllegalArgumentException("invalid level " + levelKey); }
                if (level < 1 || levels.containsKey(Integer.valueOf(level))) throw new IllegalArgumentException("invalid level " + levelKey);
                ConfigurationSection value = levelSection.getConfigurationSection(levelKey);
                double amount = value.getDouble("value", -1.0D);
                boolean invalidPercentage = (effect == Effect.DODGE_PERCENT || effect == Effect.LORE_ONLY)
                        && amount > 100.0D;
                boolean invalidThorns = effect == Effect.THORNS
                        && (amount < 1.0D || amount > 5.0D || amount != Math.rint(amount));
                if (amount < 0.0D || invalidPercentage || invalidThorns) {
                    throw new IllegalArgumentException("invalid value for " + key + " level " + level);
                }
                List<String> socketLore = value.getStringList("socket-lore");
                if (socketLore.isEmpty()) throw new IllegalArgumentException("socket-lore is empty for " + key + " level " + level);
                levels.put(Integer.valueOf(level), new GemLevel(amount, ItemTemplate.load(value.getConfigurationSection("item"), key + "." + level), socketLore));
            }
            return new GemDefinition(key, effect, Collections.unmodifiableSet(targets), levels);
        }
    }

    private static final class ItemMatcher {
        final int id;
        final Short data;
        ItemMatcher(int id, Short data) {
            this.id = id;
            this.data = data;
        }
        boolean matches(ItemStack item) {
            return item != null && item.getTypeId() == id && (data == null || item.getDurability() == data.shortValue());
        }
        static ItemMatcher parse(String raw) {
            String value = raw.trim();
            if (value.matches("\\d+(:\\d+)?")) {
                String[] pieces = value.split(":", 2);
                int id = Integer.parseInt(pieces[0]);
                Short data = pieces.length == 2 ? Short.valueOf(pieces[1]) : null;
                return new ItemMatcher(id, data);
            }
            Material material = Material.getMaterial(value.toUpperCase(Locale.ROOT));
            if (material == null) throw new IllegalArgumentException("invalid item in items.yml: " + value);
            return new ItemMatcher(material.getId(), null);
        }
    }

    private static final class GemLevel {
        final double value;
        final ItemTemplate item;
        final List<String> socketLore;
        GemLevel(double value, ItemTemplate item, List<String> socketLore) {
            this.value = value; this.item = item; this.socketLore = new ArrayList<String>(socketLore);
        }
        Map<String, String> placeholders(GemDefinition gem, int level) {
            Map<String, String> placeholders = new HashMap<String, String>();
            placeholders.put("%level%", String.valueOf(level));
            placeholders.put("%value%", value == Math.rint(value) ? String.valueOf((int) value) : String.valueOf(value));
            placeholders.put("%gem_name%", item.name(Collections.<String, String>emptyMap()));
            placeholders.put("%gem_key%", gem.key);
            return placeholders;
        }
    }

    private static final class ItemTemplate {
        final Material material;
        final short data;
        final String displayName;
        final List<String> lore;
        final boolean glow;
        ItemTemplate(Material material, short data, String displayName, List<String> lore, boolean glow) {
            this.material = material; this.data = data; this.displayName = displayName; this.lore = lore; this.glow = glow;
        }
        ItemStack create(Map<String, String> placeholders) {
            ItemStack item = new ItemStack(material, 1, data);
            ItemMeta meta = item.getItemMeta();
            meta.setDisplayName(name(placeholders));
            List<String> rendered = new ArrayList<String>();
            for (String line : lore) rendered.add(replace(line, placeholders));
            meta.setLore(rendered);
            if (glow) meta.addEnchant(Enchantment.ARROW_DAMAGE, 1, true);
            item.setItemMeta(meta);
            return item;
        }
        String name(Map<String, String> placeholders) { return replace(displayName, placeholders); }
        boolean matches(ItemStack item, Map<String, String> placeholders) {
            if (item == null || item.getType() != material || item.getDurability() != data || !item.hasItemMeta()) return false;
            ItemMeta meta = item.getItemMeta();
            return meta.hasDisplayName() && name(placeholders).equals(meta.getDisplayName());
        }
        static ItemTemplate load(ConfigurationSection section, String path) {
            if (section == null) throw new IllegalArgumentException("missing item section: " + path);
            String materialName = section.getString("material", "").toUpperCase(Locale.ROOT);
            Material material = Material.getMaterial(materialName);
            if (material == null) throw new IllegalArgumentException("invalid material at " + path + ": " + materialName);
            int data = section.getInt("data", 0);
            if (data < 0 || data > Short.MAX_VALUE) throw new IllegalArgumentException("invalid data at " + path);
            String name = section.getString("name", "");
            if (name.isEmpty()) throw new IllegalArgumentException("empty item name at " + path);
            return new ItemTemplate(material, (short) data, name, section.getStringList("lore"), section.getBoolean("glow", false));
        }
    }
}
