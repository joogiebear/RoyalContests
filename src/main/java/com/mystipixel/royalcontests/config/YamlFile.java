package com.mystipixel.royalcontests.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * One editable YAML file in the plugin folder, backed by the copy in the jar.
 *
 * <p>Fixed-shape files (config, messages, menus) use the shipped copy as defaults, so a new setting never
 * reads blank. List files (crops, events, brackets) don't, or an entry the admin deleted would come back.
 *
 * <p>A file that fails to parse is never overwritten. On a reload the last good copy stays in use, so a
 * typo can't swap in the shipped rewards or events; at startup, with nothing loaded yet, the shipped copy
 * is used until it is fixed.
 */
public class YamlFile {

    private final Plugin plugin;
    private final String name;
    private final boolean withDefaults;
    private YamlConfiguration yaml = new YamlConfiguration();
    // whether yaml came from the admin's own file, so a failed reload has something good to keep
    private boolean fromFile;
    // files whose last read failed, for the reload command to report
    private static final java.util.Set<String> BROKEN = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public YamlFile(Plugin plugin, String name, boolean withDefaults) {
        this.plugin = plugin;
        this.name = name;
        this.withDefaults = withDefaults;
        reload();
    }

    public void reload() {
        File file = new File(plugin.getDataFolder(), name);
        if (!file.exists() && plugin.getResource(name) != null) {
            plugin.saveResource(name, false);
        }
        YamlConfiguration loaded = new YamlConfiguration();
        boolean own = file.exists();
        try {
            if (own) {
                loaded.load(file);
            } else {
                loaded = bundled();
            }
            BROKEN.remove(name);
        } catch (IOException | InvalidConfigurationException broken) {
            BROKEN.add(name);
            if (fromFile) {
                plugin.getLogger().severe(name + " could not be read, so it was not reloaded and the last good "
                        + "copy stays in use until it is fixed: " + broken.getMessage());
                return;
            }
            plugin.getLogger().severe(name + " could not be read, so the shipped copy is in use until it is "
                    + "fixed: " + broken.getMessage());
            loaded = bundled();
            own = false;
        }
        this.fromFile = own;
        if (withDefaults) {
            loaded.setDefaults(bundled());
        }
        this.yaml = loaded;
    }

    public YamlConfiguration yaml() {
        return yaml;
    }

    /** Names of the files whose last read failed, sorted. */
    public static java.util.List<String> broken() {
        return BROKEN.stream().sorted().toList();
    }

    public String name() {
        return name;
    }

    private YamlConfiguration bundled() {
        try (InputStream in = plugin.getResource(name)) {
            if (in == null) {
                return new YamlConfiguration();
            }
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException unreadable) {
            return new YamlConfiguration();
        }
    }
}
