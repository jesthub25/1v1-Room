package org.jestron.arena1v1.listener;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.jestron.arena1v1.Arena1v1Plugin;
import org.jestron.arena1v1.manager.MatchManager;
import org.jestron.arena1v1.model.Arena;
import org.jestron.arena1v1.model.Match;

public final class ArenaListener implements Listener {

    private static final long WARN_COOLDOWN_MS = 2000L;

    private final Arena1v1Plugin plugin;
    private final Map<UUID, Long> warnCooldown = new HashMap<>();

    public ArenaListener(Arena1v1Plugin plugin) {
        this.plugin = plugin;
    }

    private MatchManager matches() {
        return plugin.getMatchManager();
    }

    // ------------------------------------------------------------------ hareket

    /** En sik calisan olay: blok degismediyse hemen cikar, arena chunk dizininden bulunur. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || from.getBlockX() == to.getBlockX()
                && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ()) {
            return;
        }
        Player player = event.getPlayer();
        Match match = matches().getMatch(player);
        if (match != null) {
            if (!match.isBusy()) {
                if (!match.getArena().getArea().contains(to)) {
                    matches().leaveLobby(player, match, true);
                }
            } else if (!match.getArena().getArea().containsHorizontally(to)
                    && match.getArena().getArea().containsHorizontally(from)) {
                // Zaten disaridaysa kilitlenmez; saniyelik kontrol iceri geri koyar
                event.setCancelled(true);
                warn(player, "kacis-yok");
            }
            return;
        }
        Arena arena = plugin.getArenaManager().at(to);
        if (arena == null || !arena.hasDoor() || matches().isExempt(player)) {
            return;
        }
        String closed = matches().closedReason(arena);
        if (closed == null) {
            matches().tryJoin(player, arena);
            return;
        }
        warn(player, closed);
        if (!arena.getArea().contains(from)) {
            event.setCancelled(true);
            return;
        }
        // Iceride kalmis (ornegin giris aninda): disari gonderilir
        later(player, () -> {
            if (arena.getArea().contains(player.getLocation()) && matches().closedReason(arena) != null) {
                matches().teleportToSpawn(player);
            }
        });
    }

    // ------------------------------------------------------------------ isinlanma

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        Location to = event.getTo();
        if (to == null || matches().isInternalTeleport(player)) {
            return;
        }
        Match match = matches().getMatch(player);
        if (match != null) {
            if (matches().isControlled(player)) {
                matches().handleControl(player, match);
            } else if (!match.isBusy()) {
                if (!match.getArena().getArea().contains(to)) {
                    matches().leaveLobby(player, match, true);
                }
            } else if (!match.getArena().getArea().containsForTeleport(to)) {
                event.setCancelled(true);
                warn(player, "kacis-yok");
            }
            return;
        }
        Location instead = matches().redirectAfterControl(player, to);
        if (instead != null) {
            event.setTo(instead);
            return;
        }
        Arena arena = plugin.getArenaManager().at(to);
        if (arena == null || !arena.hasDoor() || matches().isExempt(player)) {
            return;
        }
        String closed = matches().closedReason(arena);
        if (closed != null) {
            event.setCancelled(true);
            warn(player, closed);
            return;
        }
        // Isinlanma tamamlandiktan sonra konum dogrulanarak katilim yapilir
        later(player, () -> {
            if (matches().getMatch(player) == null && arena.getArea().contains(player.getLocation())) {
                matches().tryJoin(player, arena);
            }
        });
    }

    /** Portal ayri bir olaydir: arenaya portal kurup kacilamasin. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        Player player = event.getPlayer();
        if (matches().isInActiveMatch(player) && !matches().isControlled(player)) {
            event.setCancelled(true);
            warn(player, "kacis-yok");
        }
    }

    private void later(Player player, Runnable action) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                action.run();
            }
        });
    }

    private void warn(Player player, String key) {
        long now = System.currentTimeMillis();
        Long last = warnCooldown.get(player.getUniqueId());
        if (last != null && now - last < WARN_COOLDOWN_MS) {
            return;
        }
        warnCooldown.put(player.getUniqueId(), now);
        plugin.getSettings().send(player, key);
    }

    // ------------------------------------------------------------------ olum, giris, cikis

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        matches().handleDeath(event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        Location spawn = matches().consumeRespawnLocation(event.getPlayer());
        if (spawn != null) {
            event.setRespawnLocation(spawn);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        // Bir tick sonra: diger pluginlerin giris isinlamalari tamamlansin
        Player player = event.getPlayer();
        later(player, () -> matches().handleJoin(player));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        warnCooldown.remove(player.getUniqueId());
        plugin.getSelectionManager().clear(player.getUniqueId());
        matches().handleQuit(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldLoad(WorldLoadEvent event) {
        plugin.getBackupManager().onWorldLoad(event.getWorld());
    }
}
