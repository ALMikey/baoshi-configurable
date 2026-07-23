import java.io.File;
import java.lang.reflect.Method;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

public final class ConfigSmoke {
    public static void main(String[] args) throws Exception {
        FileConfiguration config = YamlConfiguration.loadConfiguration(new File(args[0]));
        Class<?> settings = Class.forName("toin.cc.baoshi.ConfigurableBaoshi$Settings");
        Method load = settings.getDeclaredMethod("load", FileConfiguration.class, FileConfiguration.class);
        load.setAccessible(true);
        FileConfiguration items = YamlConfiguration.loadConfiguration(new File("resources/items.yml"));
        load.invoke(null, config, items);
        System.out.println("config.yml validation passed");
    }
}
