package org.jestron.arena1v1.hook;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

/**
 * HubThat'te ayarli yer. HubThat dunya basina bir spawn (spawn.yml) ve sunucu basina bir hub (hub.yml) tutar.
 * Sira: oyuncunun dunyasinin spawn'i, hub, diger dunyalarin spawn'i.
 */
public final class HubThatHook {

    private final CachedFile spawn = new CachedFile("spawn.yml", "spawn");
    private final CachedFile hub = new CachedFile("hub.yml", "hub");

    /** @return ayarli degilse ya da dunyasi yuklu degilse null */
    public Location find(String world) {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("HubThat");
        if (plugin == null || !plugin.isEnabled()) {
            return null;
        }
        ConfigurationSection spawns = spawn.read(plugin.getDataFolder());
        ConfigurationSection hubs = hub.read(plugin.getDataFolder());
        Location found = spawns == null ? null : read(spawns, "." + world);
        if (found == null && hubs != null) {
            found = read(hubs, "");
        }
        ConfigurationSection worlds = spawns == null ? null : spawns.getConfigurationSection("world");
        if (found == null && worlds != null) {
            List<String> names = new ArrayList<>(worlds.getKeys(true));
            for (int i = 0; i < names.size() && found == null; i++) {
                found = read(spawns, "." + names.get(i));
            }
        }
        return found;
    }

    private static Location read(ConfigurationSection s, String end) {
        String name = s.isString("world" + end) ? s.getString("world" + end) : null;
        World world = name == null || name.isEmpty() ? null : Bukkit.getWorld(name);
        if (world == null) {
            return null;
        }
        return new Location(world, s.getDouble("x" + end), s.getDouble("y" + end), s.getDouble("z" + end),
                (float) s.getDouble("yaw" + end), (float) s.getDouble("pitch" + end));
    }

    /** Dosya yalnizca degistiginde yeniden okunur. */
    private static final class CachedFile {
        private final String fileName;
        private final String root;
        private long modified = -1L;
        private long length = -1L;
        private ConfigurationSection section;

        CachedFile(String fileName, String root) {
            this.fileName = fileName;
            this.root = root;
        }

        ConfigurationSection read(File folder) {
            File file = new File(folder, fileName);
            long nowModified = file.lastModified();
            long nowLength = file.length();
            if (nowModified != modified || nowLength != length) {
                modified = nowModified;
                length = nowLength;
                section = file.isFile() ? YamlConfiguration.loadConfiguration(file).getConfigurationSection(root) : null;
            }
            return section;
        }
    }
}
