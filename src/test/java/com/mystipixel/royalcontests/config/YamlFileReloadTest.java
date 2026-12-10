package com.mystipixel.royalcontests.config;

import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YamlFileReloadTest {

    // a plugin with a data folder and no bundled files
    private static Plugin plugin(Path folder) {
        return (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getDataFolder" -> folder.toFile();
                    case "getResource" -> null;
                    case "getLogger" -> Logger.getLogger("test");
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test
    void aTypoOnReloadKeepsTheLastGoodCopy(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("brackets-test.yml");
        Files.writeString(file, "brackets:\n  gold:\n    top-positions: 3\n");
        YamlFile yaml = new YamlFile(plugin(dir), "brackets-test.yml", false);
        assertEquals(3, yaml.yaml().getInt("brackets.gold.top-positions"));

        Files.writeString(file, "brackets:\n  gold:\n    top-positions: [3\n");
        yaml.reload();
        assertEquals(3, yaml.yaml().getInt("brackets.gold.top-positions"));
        assertTrue(YamlFile.broken().contains("brackets-test.yml"));

        Files.writeString(file, "brackets:\n  gold:\n    top-positions: 4\n");
        yaml.reload();
        assertEquals(4, yaml.yaml().getInt("brackets.gold.top-positions"));
        assertFalse(YamlFile.broken().contains("brackets-test.yml"));
    }
}
