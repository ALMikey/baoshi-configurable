import java.io.File;
import java.lang.reflect.Method;
import java.util.Arrays;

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
        Class<?> settings = Class.forName("toin.cc.baoshi.ConfigurableBaoshi$Settings");
        Method load = settings.getDeclaredMethod("load", FileConfiguration.class, FileConfiguration.class);
        load.setAccessible(true);
        FileConfiguration items = YamlConfiguration.loadConfiguration(new File("resources/items.yml"));
        load.invoke(null, config, items);
        System.out.println("config.yml validation passed");
    }
}
