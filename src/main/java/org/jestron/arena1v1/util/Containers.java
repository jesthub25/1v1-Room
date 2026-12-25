package org.jestron.arena1v1.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.ShulkerBox;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;

/** Icinde veri tutan bloklar: sandik, shulker, tabela vb. */
public final class Containers {

    private static final Set<Material> STORAGE = EnumSet.noneOf(Material.class);
    private static final Set<Material> WITH_DATA = EnumSet.noneOf(Material.class);
    private static final String[] STORAGE_NAMES = {"SHULKER_BOX", "BARREL", "HOPPER", "DISPENSER", "DROPPER",
        "FURNACE", "SMOKER", "BREWING_STAND", "CRAFTER"};
    private static final String[] DATA_NAMES = {"_SIGN", "_BANNER", "_HEAD", "_SKULL", "LECTERN", "JUKEBOX", "BEACON",
        "SPAWNER", "BEE_NEST", "BEEHIVE", "COMMAND_BLOCK", "STRUCTURE_BLOCK", "ENCHANTING_TABLE", "CONDUIT",
        "CAMPFIRE", "BOOKSHELF", "DECORATED_POT", "VAULT", "SHELF"};

    static {
        for (Material m : Material.values()) {
            String name = m.name();
            if (name.startsWith("LEGACY_") || !m.isBlock()) {
                continue;
            }
            if (endsWithAny(name, STORAGE_NAMES) || name.endsWith("CHEST") && m != Material.ENDER_CHEST) {
                STORAGE.add(m);
                WITH_DATA.add(m);
            } else if (m != Material.BOOKSHELF && endsWithAny(name, DATA_NAMES)) {
                WITH_DATA.add(m);
            }
        }
    }

    private Containers() {
    }

    private static boolean endsWithAny(String name, String[] ends) {
        for (String end : ends) {
            if (name.endsWith(end)) {
                return true;
            }
        }
        return false;
    }

    /** Oyuncunun esyasini tutabilen blok mu. */
    public static boolean isStorage(Material material) {
        return STORAGE.contains(material);
    }

    /** Blok hali disinda verisi olan (icerik, yazi, desen) blok mu; yedek bu veriyi tutmaz. */
    public static boolean hasData(Material material) {
        return WITH_DATA.contains(material);
    }

    /** Blogu kaldirir; kendisini ve icindekileri item olarak dondurur. Artik sandik degilse bos. */
    public static List<ItemStack> take(Block block) {
        if (!isStorage(block.getType())) {
            return Collections.emptyList();
        }
        BlockState state = block.getState();
        if (!(state instanceof Container)) {
            return Collections.emptyList();
        }
        List<ItemStack> out = new ArrayList<>();
        ItemStack self = new ItemStack(block.getType());
        Inventory inside = state instanceof Chest
                ? ((Chest) state).getBlockInventory() : ((Container) state).getInventory();
        ItemMeta meta = self.getItemMeta();
        if (meta != null) {
            if (state instanceof ShulkerBox && meta instanceof BlockStateMeta) {
                // Shulker icindekilerle birlikte tek item kalir
                ((BlockStateMeta) meta).setBlockState(state);
            }
            String name = ((Container) state).getCustomName();
            if (name != null) {
                meta.setDisplayName(name);
            }
            self.setItemMeta(meta);
        }
        out.add(self);
        if (!(state instanceof ShulkerBox)) {
            for (ItemStack item : inside.getContents()) {
                if (item != null && item.getType() != Material.AIR) {
                    out.add(item.clone());
                }
            }
        }
        inside.clear();
        block.setType(Material.AIR, false);
        return out;
    }
}
