package org.jestron.arena1v1.listener;

import java.util.List;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.jestron.arena1v1.Arena1v1Plugin;
import org.jestron.arena1v1.manager.MatchManager;

/**
 * Mac sirasinda kapi bloklarini kirilma/patlama/piston/yanmaya karsi korur ve
 * dovusen oyuncularin binege (tekne, at, vagon) binmesini engeller.
 */
public final class ProtectionListener implements Listener {

    private final Arena1v1Plugin plugin;

    public ProtectionListener(Arena1v1Plugin plugin) {
        this.plugin = plugin;
    }

    private MatchManager matches() {
        return plugin.getMatchManager();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (matches().isActiveDoorBlock(event.getBlock()) && !event.getPlayer().hasPermission("arena.bypass")) {
            event.setCancelled(true);
            plugin.getSettings().send(event.getPlayer(), "kapi-korumali");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        removeDoorBlocks(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        removeDoorBlocks(event.blockList());
    }

    private void removeDoorBlocks(List<Block> blocks) {
        blocks.removeIf(b -> matches().isActiveDoorBlock(b));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        for (Block b : event.getBlocks()) {
            if (matches().isActiveDoorBlock(b)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        for (Block b : event.getBlocks()) {
            if (matches().isActiveDoorBlock(b)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (matches().isActiveDoorBlock(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleEnter(VehicleEnterEvent event) {
        Entity entered = event.getEntered();
        if (entered instanceof Player && matches().isInActiveMatch((Player) entered)) {
            event.setCancelled(true);
        }
    }
}
