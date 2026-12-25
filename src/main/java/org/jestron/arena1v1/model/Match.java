package org.jestron.arena1v1.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.scheduler.BukkitTask;

/**
 * Bir arenadaki tek bir 1v1 oturumu.
 */
public final class Match {

    public static final int MAX_PLAYERS = 2;

    private final Arena arena;
    private final Set<UUID> players = new LinkedHashSet<>();
    private MatchState state = MatchState.WAITING;
    private int remainingSeconds;
    private BukkitTask timerTask;
    /** Mac basinda gercekten yerlestirilen kapi (reload/duzenleme sonrasi dogru alanin temizlenmesi icin). */
    private Cuboid placedDoor;
    /** Dovuscu disariya dusurse geri konacagi son yer. */
    private final Map<UUID, Location> lastInside = new HashMap<>();
    /** Mac baslarken ucusu kapatilanlar; bitince geri verilir. */
    private final Set<UUID> flyers = new HashSet<>();
    /** Mac sirasinda oyuncularin koydugu bloklar. */
    private final Set<Block> placedBlocks = new HashSet<>();
    /** Oyuncularin koydugu sandik, shulker vb. ve sahipleri: mac sonunda icindekiler kaybolmaz. */
    private final Map<Block, UUID> placedContainers = new HashMap<>();
    /** Mac basindaki arena yedegi; yedekleme kapaliysa null. */
    private CompletableFuture<?> backup;
    private long startedAt;

    public Match(Arena arena) {
        this.arena = arena;
    }

    public Arena getArena() {
        return arena;
    }

    public String getArenaKey() {
        return arena.getKey();
    }

    public boolean addPlayer(UUID uuid) {
        return players.size() < MAX_PLAYERS && players.add(uuid);
    }

    public void removePlayer(UUID uuid) {
        players.remove(uuid);
        lastInside.remove(uuid);
    }

    public boolean hasPlayer(UUID uuid) {
        return players.contains(uuid);
    }

    public List<UUID> getPlayers() {
        return new ArrayList<>(players);
    }

    public int size() {
        return players.size();
    }

    public boolean isEmpty() {
        return players.isEmpty();
    }

    public boolean isFull() {
        return players.size() >= MAX_PLAYERS;
    }

    public MatchState getState() {
        return state;
    }

    public void setState(MatchState state) {
        this.state = state;
    }

    /** Kapilar kapali mi (dovus ya da bitis asamasi). */
    public boolean isBusy() {
        return state == MatchState.FIGHTING || state == MatchState.ENDING;
    }

    public int getRemainingSeconds() {
        return remainingSeconds;
    }

    public void setRemainingSeconds(int remainingSeconds) {
        this.remainingSeconds = remainingSeconds;
    }

    public void setTimerTask(BukkitTask timerTask) {
        cancelTimer();
        this.timerTask = timerTask;
    }

    public void cancelTimer() {
        if (timerTask != null) {
            timerTask.cancel();
            timerTask = null;
        }
    }

    public Cuboid getPlacedDoor() {
        return placedDoor;
    }

    public void setPlacedDoor(Cuboid placedDoor) {
        this.placedDoor = placedDoor;
    }

    public Map<UUID, Location> getLastInside() {
        return lastInside;
    }

    public Set<UUID> getFlyers() {
        return flyers;
    }

    public Set<Block> getPlacedBlocks() {
        return placedBlocks;
    }

    public Map<Block, UUID> getPlacedContainers() {
        return placedContainers;
    }

    public CompletableFuture<?> getBackup() {
        return backup;
    }

    public void setBackup(CompletableFuture<?> backup) {
        this.backup = backup;
    }

    public long getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(long startedAt) {
        this.startedAt = startedAt;
    }

    public String getFormattedTime() {
        int s = Math.max(0, remainingSeconds);
        return String.format("%02d:%02d", s / 60, s % 60);
    }
}
