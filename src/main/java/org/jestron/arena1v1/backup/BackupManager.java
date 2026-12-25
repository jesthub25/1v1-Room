package org.jestron.arena1v1.backup;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitTask;
import org.jestron.arena1v1.Arena1v1Plugin;
import org.jestron.arena1v1.model.Arena;
import org.jestron.arena1v1.model.Cuboid;
import org.jestron.arena1v1.model.Match;

/**
 * Arena yedekleri.
 * <ul>
 *   <li>Her mac: baslarken arenanin hali alinir, bitince yalnizca degisen bloklar geri konur.
 *       Mac suresince diskte de durur ({@code .aktif}); sunucu cokerse acilista geri yuklenir.</li>
 *   <li>Kalici yedek ({@code .yedek}): yetkili komutla alir ve yukler.</li>
 * </ul>
 * Okuma, karsilastirma ve dosya isleri ayri thread'de; blok koyma ana thread'de tik basina sure siniriyla.
 */
public final class BackupManager {

    /** Bellek icin mutlak ust sinir (hucre basina 2 bayt). */
    static final long HARD_LIMIT = 20_000_000L;
    private static final int CHUNKS_PER_TICK = 2;
    private static final int MAX_PASSES = 4;
    private static final String ACTIVE = ".aktif";
    private static final String SAVED = ".yedek";

    private final Arena1v1Plugin plugin;
    private final File folder;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "1v1Arena-Yedek");
        t.setDaemon(true);
        return t;
    });
    /** Lobide biri beklerken alinan goruntuler. */
    private final Map<Match, Capture> captures = new HashMap<>();
    private final Map<String, Job> jobs = new HashMap<>();
    /** Dunyasi henuz yuklenmemis geri yuklemeler. */
    private final Map<String, Job> waitingForWorld = new HashMap<>();
    private BukkitTask task;

    public BackupManager(Arena1v1Plugin plugin) {
        this.plugin = plugin;
        this.folder = new File(plugin.getDataFolder(), "yedekler");
    }

    // ------------------------------------------------------------------ sorgular

    /** Arena su an eski haline getiriliyor ya da yedegi aliniyor: kimse giremez. */
    public boolean isRestoring(Arena arena) {
        return isRestoring(arena.getKey());
    }

    public boolean isRestoring(String key) {
        return jobs.containsKey(key) || waitingForWorld.containsKey(key);
    }

    /** Arena yedeklenebilir boyutta mi. */
    public boolean fits(Arena arena) {
        return arena.getArea().volume() <= Math.min(HARD_LIMIT, plugin.getSettings().getBackupMaxBlocks());
    }

    public boolean hasSaved(Arena arena) {
        return file(arena.getKey(), SAVED).isFile();
    }

    private File file(String key, String type) {
        return new File(folder, "arena_" + key + type);
    }

    // ------------------------------------------------------------------ mac

    /** Lobiye ilk oyuncu girdi: goruntu almaya tiklere yayarak baslar. */
    public void prepare(Match match) {
        Arena arena = match.getArena();
        if (!plugin.getSettings().isBackupEnabled() || !fits(arena)) {
            return;
        }
        Cuboid area = clamp(arena.getArea());
        if (area != null) {
            captures.put(match, new Capture(area));
            run();
        }
    }

    /** Lobi dagildi. */
    public void discard(Match match) {
        captures.remove(match);
    }

    /** Beklerken yetkili arenayi duzenledi: goruntu bastan alinir. */
    public void refresh(Match match) {
        if (captures.remove(match) != null) {
            prepare(match);
        }
    }

    /** Mac basliyor; kapi konmadan hemen once cagrilir. */
    public void begin(Match match) {
        Capture capture = captures.remove(match);
        World world = capture == null ? null : Bukkit.getWorld(capture.area.getWorldName());
        if (world == null) {
            return;
        }
        capture.finish(world);
        File active = file(match.getArenaKey(), ACTIVE);
        match.setBackup(CompletableFuture.supplyAsync(() -> {
            ArenaSnapshot snapshot = ArenaSnapshot.encode(capture);
            try {
                snapshot.write(active);
            } catch (IOException e) {
                // Bellekteki kopya yine calisir; yalniz cokme korumasi olmaz
                plugin.getLogger().warning("Mac yedegi diske yazilamadi: " + e.getMessage());
            }
            return snapshot;
        }, worker));
    }

    /** Mac bitti, oyuncular cikarildi: arena eski haline doner. */
    public void restoreAfter(Match match) {
        CompletableFuture<?> backup = match.getBackup();
        if (backup == null) {
            return;
        }
        match.setBackup(null);
        start(match.getArenaKey(), backup.thenApply(s -> (ArenaSnapshot) s), true, null);
    }

    // ------------------------------------------------------------------ komutlar

    /**
     * Kalici yedek alir.
     *
     * @param done 1 basarili, -1 hata
     */
    public void save(Arena arena, IntConsumer done) {
        Cuboid area = clamp(arena.getArea());
        if (area == null) {
            done.accept(-1);
            return;
        }
        Job job = new Job(arena.getKey(), null, false, done);
        job.saving = new Capture(area);
        jobs.put(job.key, job);
        run();
    }

    /**
     * Kalici yedegi yukler.
     *
     * @param done degisen blok sayisi, hata olursa -1
     */
    public void load(Arena arena, IntConsumer done) {
        File saved = file(arena.getKey(), SAVED);
        start(arena.getKey(), CompletableFuture.supplyAsync(() -> read(saved), worker), false, done);
    }

    /** Arena silindi. */
    public void delete(Arena arena) {
        remove(file(arena.getKey(), SAVED));
    }

    // ------------------------------------------------------------------ acilis ve kapanis

    /** Onceki calismada yarida kalan maclarin arenalarini eski haline getirir. */
    public void recover() {
        File[] files = folder.listFiles((dir, name) -> name.startsWith("arena_") && name.endsWith(ACTIVE));
        if (files == null) {
            return;
        }
        for (File f : files) {
            String name = f.getName();
            String key = name.substring("arena_".length(), name.length() - ACTIVE.length());
            plugin.getLogger().info("Yarida kalan mactan sonra arena eski haline getiriliyor: " + key);
            start(key, CompletableFuture.supplyAsync(() -> read(f), worker), true, null);
        }
    }

    public void onWorldLoad(World world) {
        for (Iterator<Job> it = waitingForWorld.values().iterator(); it.hasNext(); ) {
            Job job = it.next();
            if (job.snapshot.area.getWorldName().equals(world.getName())) {
                it.remove();
                jobs.put(job.key, job);
                run();
            }
        }
    }

    /** Suren maclarin yedegi diskte kalir, acilista yuklenir; yazilmasi beklenir. */
    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        captures.clear();
        jobs.clear();
        waitingForWorld.clear();
        worker.shutdown();
        try {
            if (!worker.awaitTermination(15, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Arena yedekleri zamaninda yazilamadi.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------ is

    private static ArenaSnapshot read(File f) {
        try {
            return ArenaSnapshot.read(f);
        } catch (IOException e) {
            throw new CompletionException(f.getName() + ": " + e.getMessage(), e);
        }
    }

    private void remove(File f) {
        worker.execute(() -> {
            try {
                Files.deleteIfExists(f.toPath());
            } catch (IOException e) {
                plugin.getLogger().warning("Yedek dosyasi silinemedi: " + f.getName());
            }
        });
    }

    private void start(String key, CompletableFuture<ArenaSnapshot> source, boolean active, IntConsumer done) {
        jobs.put(key, new Job(key, source, active, done));
        run();
    }

    /** Tik gorevi yalnizca is varken calisir. */
    private void run() {
        if (task == null) {
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        }
    }

    private void tick() {
        for (Iterator<Map.Entry<Match, Capture>> it = captures.entrySet().iterator(); it.hasNext(); ) {
            Capture c = it.next().getValue();
            World world = Bukkit.getWorld(c.area.getWorldName());
            if (world == null) {
                it.remove();
            } else if (!c.isComplete()) {
                c.step(world, CHUNKS_PER_TICK);
            }
        }
        if (!jobs.isEmpty()) {
            long until = System.nanoTime() + plugin.getSettings().getBackupMillisPerTick() * 1_000_000L;
            for (Job job : new ArrayList<>(jobs.values())) {
                try {
                    if (job.advance(until)) {
                        jobs.remove(job.key, job);
                        job.finished();
                    }
                } catch (Exception e) {
                    jobs.remove(job.key, job);
                    Throwable cause = e instanceof CompletionException && e.getCause() != null ? e.getCause() : e;
                    plugin.getLogger().warning("Arena yedegi islenemedi (" + job.key + "): " + cause.getMessage());
                    job.report(-1);
                }
            }
        }
        if (jobs.isEmpty() && allCaptured()) {
            task.cancel();
            task = null;
        }
    }

    private boolean allCaptured() {
        for (Capture c : captures.values()) {
            if (!c.isComplete()) {
                return false;
            }
        }
        return true;
    }

    /** Alani dunyanin yukseklik sinirlarina kirpar; dunya yoksa ya da alan disaridaysa null. */
    private static Cuboid clamp(Cuboid a) {
        World world = Bukkit.getWorld(a.getWorldName());
        if (world == null) {
            return null;
        }
        int bottom = 0;
        try {
            bottom = (Integer) World.class.getMethod("getMinHeight").invoke(world);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 1.16: dunya 0'dan baslar
        }
        int low = Math.max(bottom, a.getMinY());
        int high = Math.min(world.getMaxHeight() - 1, a.getMaxY());
        return low > high ? null
                : new Cuboid(a.getWorldName(), a.getMinX(), low, a.getMinZ(), a.getMaxX(), high, a.getMaxZ());
    }

    /** Bir arenanin geri yuklenmesi ya da kalici yedeginin alinmasi. */
    private final class Job {
        final String key;
        private final CompletableFuture<ArenaSnapshot> source;
        /** Bitince silinecek .aktif dosyasi var mi. */
        private final boolean active;
        private final IntConsumer done;
        private ArenaSnapshot snapshot;
        private Capture saving;
        private CompletableFuture<Void> written;
        private Capture current;
        private CompletableFuture<int[]> comparing;
        private int[] changes;
        private int next;
        private int pass;
        private int changed;

        Job(String key, CompletableFuture<ArenaSnapshot> source, boolean active, IntConsumer done) {
            this.key = key;
            this.source = source;
            this.active = active;
            this.done = done;
        }

        /** @return is bitti mi */
        boolean advance(long until) {
            if (saving != null) {
                return advanceSaving();
            }
            if (snapshot == null) {
                if (!source.isDone()) {
                    return false;
                }
                snapshot = source.join();
            }
            World world = Bukkit.getWorld(snapshot.area.getWorldName());
            if (world == null) {
                current = null;
                comparing = null;
                changes = null;
                jobs.remove(key, this);
                waitingForWorld.put(key, this);
                return false;
            }
            if (changes != null) {
                return apply(world, until);
            }
            if (comparing == null) {
                if (current == null) {
                    current = new Capture(snapshot.area);
                }
                current.step(world, CHUNKS_PER_TICK);
                if (current.isComplete()) {
                    Capture now = current;
                    current = null;
                    comparing = CompletableFuture.supplyAsync(() -> snapshot.diff(now), worker);
                }
                return false;
            }
            if (!comparing.isDone()) {
                return false;
            }
            changes = comparing.join();
            comparing = null;
            next = 0;
            if (changes.length == 0) {
                return true;
            }
            return apply(world, until);
        }

        /** Akan su gibi arada degisenler icin fark kalmayana dek yeniden karsilastirilir. */
        private boolean apply(World world, long until) {
            while (next < changes.length) {
                world.getBlockAt(changes[next], changes[next + 1], changes[next + 2])
                        .setBlockData(snapshot.data(changes[next + 3]), false);
                next += 4;
                if (System.nanoTime() >= until) {
                    return false;
                }
            }
            if (pass == 0) {
                changed = changes.length / 4;
            }
            changes = null;
            return ++pass >= MAX_PASSES;
        }

        private boolean advanceSaving() {
            if (written == null) {
                World world = Bukkit.getWorld(saving.area.getWorldName());
                if (world == null) {
                    throw new IllegalStateException("dunya yuklu degil");
                }
                saving.step(world, CHUNKS_PER_TICK);
                if (saving.isComplete()) {
                    Capture c = saving;
                    File target = file(key, SAVED);
                    written = CompletableFuture.runAsync(() -> {
                        try {
                            ArenaSnapshot.encode(c).write(target);
                        } catch (IOException e) {
                            throw new CompletionException(e);
                        }
                    }, worker);
                }
                return false;
            }
            if (!written.isDone()) {
                return false;
            }
            written.join();
            changed = 1;
            return true;
        }

        void finished() {
            if (active) {
                remove(file(key, ACTIVE));
            }
            report(changed);
        }

        void report(int result) {
            if (done != null) {
                done.accept(result);
            }
        }
    }
}
