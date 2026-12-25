package org.jestron.arena1v1.listener;

import java.util.List;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.jestron.arena1v1.Arena1v1Plugin;
import org.jestron.arena1v1.manager.MatchManager;
import org.jestron.arena1v1.model.Arena;
import org.jestron.arena1v1.model.Match;
import org.jestron.arena1v1.util.Containers;

/**
 * Bloklar ve disaridan mudahale. Mac varken: kapi bozulmaz, dovusculer yalniz arenanin icine dokunur, disaridaki
 * dovuscuye vuramaz, su ve patlama disari tasmaz. Mac yokken: arenaya yalniz yetkili dokunur.
 */
public final class ProtectionListener implements Listener {

    private final Arena1v1Plugin plugin;

    public ProtectionListener(Arena1v1Plugin plugin) {
        this.plugin = plugin;
    }

    private MatchManager matches() {
        return plugin.getMatchManager();
    }

    /**
     * Oyuncunun bloga dokunmasini denetler, yasaksa olayi iptal eder.
     *
     * @return dovuscuyse ve izinliyse maci; olay iptal edildiyse ya da oyuncu macta degilse null
     */
    private Match touch(Player player, Block block, Cancellable event) {
        MatchManager mm = matches();
        Match own = mm.getMatch(player);
        if (own != null && own.isBusy()) {
            if (own.getArena().getArea().contains(block) && !mm.isActiveDoorBlock(block)) {
                return own;
            }
            deny(player, event, mm.isActiveDoorBlock(block) ? "kapi-korumali" : "arena-disi");
            return null;
        }
        if (mm.hasMatches() && mm.isActiveDoorBlock(block)) {
            deny(player, event, "kapi-korumali");
            return null;
        }
        Arena arena = plugin.getArenaManager().at(block);
        if (arena == null || !arena.hasDoor()) {
            return null;
        }
        Match match = mm.getMatch(arena);
        boolean admin = player.hasPermission("arena.admin");
        if (match != null && match.isBusy() || plugin.getBackupManager().isRestoring(arena)
                || !admin && plugin.getSettings().isProtectArenas()) {
            deny(player, event, "arena-korumali");
        } else if (match != null) {
            plugin.getBackupManager().refresh(match);
        }
        return null;
    }

    private void deny(Player player, Cancellable event, String key) {
        event.setCancelled(true);
        plugin.getSettings().send(player, key);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        Match match = touch(event.getPlayer(), block, event);
        if (match == null || match.getPlacedBlocks().contains(block)) {
            return;
        }
        boolean restored = match.getBackup() != null;
        if (!plugin.getSettings().isBreakArenaBlocks() || restored && Containers.hasData(block.getType())) {
            deny(event.getPlayer(), event, "blok-korumali");
        } else if (restored) {
            // Mac sonunda geri gelecek blok item verirse sonsuz kaynak olur
            event.setDropItems(false);
            event.setExpToDrop(0);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBroken(BlockBreakEvent event) {
        Match match = matches().hasMatches() ? matches().getMatch(event.getPlayer()) : null;
        if (match != null) {
            match.getPlacedBlocks().remove(event.getBlock());
            match.getPlacedContainers().remove(event.getBlock());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        touch(event.getPlayer(), event.getBlock(), event);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlaced(BlockPlaceEvent event) {
        Match match = matches().hasMatches() ? matches().getMatch(event.getPlayer()) : null;
        if (match == null || !match.isBusy()) {
            return;
        }
        Block block = event.getBlock();
        match.getPlacedBlocks().add(block);
        if (event instanceof BlockMultiPlaceEvent) {
            for (BlockState replaced : ((BlockMultiPlaceEvent) event).getReplacedBlockStates()) {
                match.getPlacedBlocks().add(replaced.getBlock());
            }
        }
        if (match.getBackup() != null && Containers.isStorage(block.getType())) {
            match.getPlacedContainers().put(block, event.getPlayer().getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        touch(event.getPlayer(), event.getBlockClicked().getRelative(event.getBlockFace()), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        touch(event.getPlayer(), event.getBlockClicked(), event);
    }

    // ------------------------------------------------------------------ patlama, sivi, piston, yangin

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (filterExplosion(event.getBlock(), event.blockList())) {
            event.setYield(0f);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        if (filterExplosion(event.getLocation().getBlock(), event.blockList())) {
            event.setYield(0f);
        }
    }

    /** @return patlama arenanin geri gelecek bloklarini kiriyor, item dusmemeli */
    private boolean filterExplosion(Block source, List<Block> blocks) {
        Match match = matches().hasMatches() ? matches().getActiveMatchAt(source) : null;
        if (match == null) {
            // Disaridan ya da bos arenadan gelen patlama: hicbir arenaya, hicbir kapali kapiya dokunmaz
            boolean protect = plugin.getSettings().isProtectArenas();
            blocks.removeIf(b -> {
                Arena arena = plugin.getArenaManager().at(b);
                return arena != null && arena.hasDoor() && (protect || matches().isBusy(arena))
                        || matches().hasMatches() && matches().isActiveDoorBlock(b);
            });
            return false;
        }
        boolean restored = match.getBackup() != null;
        blocks.removeIf(b -> !match.getArena().getArea().contains(b) || matches().isActiveDoorBlock(b)
                || !match.getPlacedBlocks().contains(b)
                && (!plugin.getSettings().isBreakArenaBlocks() || restored && Containers.hasData(b.getType())));
        for (Block b : blocks) {
            match.getPlacedContainers().remove(b);
        }
        return restored && blocks.stream().anyMatch(b -> !match.getPlacedBlocks().contains(b));
    }

    /** Arenada dokulen su ve lav disari akmaz. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent event) {
        if (!matches().hasMatches()) {
            return;
        }
        Match match = matches().getActiveMatchAt(event.getBlock());
        if (match != null && !match.getArena().getArea().contains(event.getToBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        protectDoor(event.getBlocks(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        protectDoor(event.getBlocks(), event);
    }

    private void protectDoor(List<Block> blocks, Cancellable event) {
        if (!matches().hasMatches()) {
            return;
        }
        for (Block b : blocks) {
            if (matches().isActiveDoorBlock(b)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (matches().hasMatches() && matches().isActiveDoorBlock(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ oyuncular

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleEnter(VehicleEnterEvent event) {
        Entity entered = event.getEntered();
        if (entered instanceof Player && matches().isInActiveMatch((Player) entered)) {
            event.setCancelled(true);
        }
    }

    /** Dovusculer yalniz birbirine vurabilir: disaridan ok atilamaz, disariya da vurulamaz. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!matches().hasMatches() || !(event.getEntity() instanceof Player)) {
            return;
        }
        Player attacker = attacker(event.getDamager());
        if (attacker == null || attacker.equals(event.getEntity())) {
            return;
        }
        Match own = matches().getMatch(attacker);
        Match other = matches().getMatch((Player) event.getEntity());
        if (own != other && (own != null && own.isBusy() || other != null && other.isBusy())) {
            event.setCancelled(true);
        }
    }

    private static Player attacker(Entity damager) {
        Object source = damager;
        if (damager instanceof Projectile) {
            source = ((Projectile) damager).getShooter();
        } else if (damager instanceof TNTPrimed) {
            source = ((TNTPrimed) damager).getSource();
        } else if (damager instanceof AreaEffectCloud) {
            source = ((AreaEffectCloud) damager).getSource();
        }
        return source instanceof Player ? (Player) source : null;
    }
}
