import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

public final class ConfigSmoke {
    public static void main(String[] args) throws Exception {
        FileConfiguration config = YamlConfiguration.loadConfiguration(new File(args[0]));
        if (!"LORE_ONLY".equals(config.getString("gems.baoji.effect"))) {
            throw new AssertionError("baoji must use the LORE_ONLY effect");
        }
        int[] expected = {3, 6, 10, 15, 20};
        for (int level = 1; level <= expected.length; level++) {
            String path = "gems.baoji.levels." + level;
            if (config.getInt(path + ".value") != expected[level - 1]) {
                throw new AssertionError("unexpected baoji value at level " + level);
            }
            String socketLore = Arrays.toString(config.getStringList(path + ".socket-lore").toArray());
            if (!socketLore.contains("暴击概率:")) {
                throw new AssertionError("critical chance keyword is missing at level " + level);
            }
        }
        if (!config.getStringList("command-order").contains("baoji")) {
            throw new AssertionError("baoji is missing from command-order");
        }
        if (!"THORNS".equals(config.getString("gems.jingji.effect"))) {
            throw new AssertionError("jingji must use the THORNS effect");
        }
        List<String> armorTargets = config.getStringList("gems.jingji.targets");
        if (!armorTargets.containsAll(Arrays.asList("Helmet", "Chestplate", "Leggings", "Boots"))
                || armorTargets.contains("Hand")) {
            throw new AssertionError("jingji must target only all four armor slots");
        }
        for (int level = 1; level <= 5; level++) {
            String path = "gems.jingji.levels." + level;
            if (config.getInt(path + ".value") != level) {
                throw new AssertionError("unexpected jingji value at level " + level);
            }
            String socketLore = Arrays.toString(config.getStringList(path + ".socket-lore").toArray());
            if (!socketLore.contains("荆棘")) {
                throw new AssertionError("thorns lore is missing at level " + level);
            }
        }
        if (config.getStringList("command-order").indexOf("jingji") != 6) {
            throw new AssertionError("jingji must be command type 7");
        }

        Class<?> plugin = Class.forName("toin.cc.baoshi.ConfigurableBaoshi");
        Method retainedLevel = plugin.getDeclaredMethod("retainedThornsLevel", int.class, double.class);
        retainedLevel.setAccessible(true);
        if (((Integer) retainedLevel.invoke(null, 2, 5.0D)).intValue() != 5
                || ((Integer) retainedLevel.invoke(null, 5, 3.0D)).intValue() != 5) {
            throw new AssertionError("existing thorns level retention failed");
        }

        FileConfiguration oldConfig = YamlConfiguration.loadConfiguration(new File(args[0]));
        oldConfig.set("gems.jingji", null);
        List<String> oldOrder = new ArrayList<String>(oldConfig.getStringList("command-order"));
        oldOrder.remove("jingji");
        oldConfig.set("command-order", oldOrder);
        Method mergeDefaults = plugin.getDeclaredMethod("mergeBundledGemDefaults",
                FileConfiguration.class, FileConfiguration.class);
        mergeDefaults.setAccessible(true);
        if (!((Boolean) mergeDefaults.invoke(null, oldConfig, config)).booleanValue()
                || !oldConfig.isConfigurationSection("gems.jingji")
                || !oldConfig.getStringList("command-order").contains("jingji")) {
            throw new AssertionError("legacy config upgrade failed");
        }

        FileConfiguration customizedConfig = YamlConfiguration.loadConfiguration(new File(args[0]));
        customizedConfig.set("gems.jingji.levels.1.value", 4);
        if (((Boolean) mergeDefaults.invoke(null, customizedConfig, config)).booleanValue()
                || customizedConfig.getInt("gems.jingji.levels.1.value") != 4) {
            throw new AssertionError("existing jingji configuration was overwritten");
        }

        Class<?> settings = Class.forName("toin.cc.baoshi.ConfigurableBaoshi$Settings");
        Method load = settings.getDeclaredMethod("load", FileConfiguration.class, FileConfiguration.class);
        load.setAccessible(true);
        FileConfiguration items = YamlConfiguration.loadConfiguration(new File("resources/items.yml"));
        load.invoke(null, config, items);
        System.out.println("config.yml validation passed");
    }
}
