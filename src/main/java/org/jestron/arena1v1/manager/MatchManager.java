package org.jestron.arena1v1.manager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.util.BoundingBox;
import org.jestron.arena1v1.Arena1v1Plugin;
import org.jestron.arena1v1.backup.BackupManager;
import org.jestron.arena1v1.config.Settings;
import org.jestron.arena1v1.hook.ClanHook;
import org.jestron.arena1v1.hook.HubThatHook;
import org.jestron.arena1v1.hook.RoseHook;
import org.jestron.arena1v1.model.Arena;
import org.jestron.arena1v1.model.Cuboid;
import org.jestron.arena1v1.model.Match;
import org.jestron.arena1v1.model.MatchState;
import org.jestron.arena1v1.util.ActionBar;
import org.jestron.arena1v1.util.Containers;
import org.jestron.arena1v1.util.Effects;
import org.jestron.arena1v1.util.Text;

/**
 * Tum 1v1 mac mantigi. Tum metotlar ana thread'den cagrilir.
 */
public final class MatchManager {

    public static final long MAX_DOOR_VOLUME = 10_000L;
    private static final long LOBBY_MESSAGE_COOLDOWN_MS = 3000L;

    private final Arena1v1Plugin plugin;
    private final BackupManager backups;
    private final ClanHook clans;
    private final RoseHook rose;
    private final HubThatHook hubThat = new HubThatHook();
    private final Map<String, Match> matches = new HashMap<>();
    private final Map<UUID, Match> playerMatches = new HashMap<>();
    /** Mac sirasinda olen/oldurulen oyuncular: dogunca spawn'a gonderilir. */
    private final Set<UUID> pendingSpawn = new HashSet<>();
    /** Pluginin kendi isinlamalari (teleport engeline takilmasin). */
    private final Set<UUID> internalTeleport = new HashSet<>();
    private final Map<UUID, Long> joinMessageCooldown = new HashMap<>();
    private final Map<UUID, Long> leaveMessageCooldown = new HashMap<>();
    /** Mac sirasinda oyundan cikarken olduruluyor (olum olayi 'cikti' olarak islenir). */
    private final Set<UUID> quitting = new HashSet<>();
    /** Arenadan hile kontrolune alinanlar: kontrol iptal olunca eski yerlerine, yani arenaya geri konmasinlar. */
    private final Set<UUID> takenToControl = new HashSet<>();

    public MatchManager(Arena1v1Plugin plugin, BackupManager backups) {
        this.plugin = plugin;
        this.backups = backups;
        this.clans = new ClanHook(plugin.getLogger());
        this.rose = new RoseHook(plugin.getLogger());
        Effects.init(plugin.getLogger());
    }

    private Settings settings() {
        return plugin.getSettings();
    }

    // ================================================================== sorgular

    public Match getMatch(Player player) {
        return playerMatches.get(player.getUniqueId());
    }

    public Match getMatch(Arena arena) {
        return matches.get(arena.getKey());
    }

    public boolean isBusy(Arena arena) {
        Match match = matches.get(arena.getKey());
        return match != null && match.isBusy();
    }

    public int getPlayerCount(Arena arena) {
        Match match = matches.get(arena.getKey());
        return match == null ? 0 : match.size();
    }

    /** Oyuncu dovuste veya kazanan olarak item toplama asamasinda mi (komutlar engellenir). */
    public boolean isInActiveMatch(Player player) {
        Match match = playerMatches.get(player.getUniqueId());
        return match != null && match.isBusy();
    }

    /** Blogun oldugu yerde suren mac (dovus ya da bitis); yoksa null. */
    public Match getActiveMatchAt(Block block) {
        for (Match match : matches.values()) {
            if (match.isBusy() && match.getArena().getArea().contains(block)) {
                return match;
            }
        }
        return null;
    }

    public boolean hasMatches() {
        return !matches.isEmpty();
    }

    public boolean isInternalTeleport(Player player) {
        return internalTeleport.contains(player.getUniqueId());
    }

    /** RoseAC oyuncuyu hile kontrolune almis mi. */
    public boolean isControlled(Player player) {
        return settings().isRoseEnabled() && rose.isControlled(player.getUniqueId());
    }

    private static boolean isVanished(Player player) {
        for (MetadataValue value : player.getMetadata("vanished")) {
            if (value.asBoolean()) {
                return true;
            }
        }
        return false;
    }

    /** Arenaya girince maca katilmayan ve dolu arenaya girebilen: yetkili, gizli yetkili, izleyici, kontroldeki. */
    public boolean isExempt(Player player) {
        GameMode mode = player.getGameMode();
        return mode != GameMode.SURVIVAL && mode != GameMode.ADVENTURE
                || player.isDead()
                || player.hasPermission("arena.bypass")
                || !player.hasPermission("arena.use")
                || isVanished(player)
                || isControlled(player);
    }

    /**
     * Arenaya neden girilemedigi.
     *
     * @return mesaj anahtari; girilebiliyorsa null
     */
    public String closedReason(Arena arena) {
        if (backups.isRestoring(arena)) {
            return "arena-hazirlaniyor";
        }
        Match match = matches.get(arena.getKey());
        return match == null ? null : match.isBusy() ? "arena-mesgul" : match.isFull() ? "arena-dolu" : null;
    }

    public String describeHooks() {
        return "Klan: " + (clans.isActive() ? "bagli" : "yok")
                + " | RoseAC: " + (rose.isActive() ? "bagli" : "yok")
                + " | HubThat: " + (Bukkit.getPluginManager().isPluginEnabled("HubThat") ? "bagli" : "yok");
    }

    // ================================================================== lobi

    /** Oyuncuyu arenanin bekleme lobisine ekler; ikinci oyuncu geldiginde mac baslar. */
    public void tryJoin(Player player, Arena arena) {
        if (!arena.hasDoor() || Bukkit.getWorld(arena.getWorldName()) == null
                || isExempt(player) || closedReason(arena) != null) {
            return;
        }
        UUID uuid = player.getUniqueId();
        Match current = playerMatches.get(uuid);
        if (current != null) {
            if (current.getArenaKey().equals(arena.getKey()) || current.isBusy()) {
                return;
            }
            leaveLobby(player, current, false);
        }

        Match match = matches.get(arena.getKey());
        if (match == null) {
            match = new Match(arena);
            matches.put(arena.getKey(), match);
            backups.prepare(match);
        }
        match.addPlayer(uuid);
        playerMatches.put(uuid, match);

        if (consumeCooldown(joinMessageCooldown, player)) {
            settings().send(player, "arenaya-katildin", "arena", arena.getName());
        }
        if (match.isFull()) {
            tryStart(match);
        } else {
            settings().send(player, "rakip-bekleniyor", "sayi", String.valueOf(match.size()));
        }
    }

    /** Kapilar kapanmadan ayrilan oyuncuyu lobiden cikarir. */
    public void leaveLobby(Player player, Match match, boolean notifySelf) {
        if (match.isBusy() || !match.hasPlayer(player.getUniqueId())) {
            return;
        }
        detach(match, player.getUniqueId());
        if (match.getState() == MatchState.FRIENDLY) {
            player.resetTitle();
        }
        if (notifySelf && consumeCooldown(leaveMessageCooldown, player)) {
            settings().send(player, "arenadan-ayrildin");
        }
        for (Player other : onlinePlayers(match)) {
            settings().send(other, "oyuncu-ayrildi", "oyuncu", player.getName());
        }
        backToWaiting(match);
    }

    /** Eksik kalan lobi beklemeye doner, bosaldiysa kapanir. */
    private void backToWaiting(Match match) {
        match.cancelTimer();
        for (Player p : onlinePlayers(match)) {
            if (match.getState() == MatchState.FRIENDLY) {
                p.resetTitle();
            }
            settings().send(p, "rakip-bekleniyor", "sayi", String.valueOf(match.size()));
        }
        match.setState(MatchState.WAITING);
        if (match.isEmpty()) {
            close(match);
        }
    }

    private void close(Match match) {
        match.cancelTimer();
        backups.discard(match);
        matches.remove(match.getArenaKey(), match);
    }

    private static boolean consumeCooldown(Map<UUID, Long> cooldowns, Player player) {
        long now = System.currentTimeMillis();
        Long last = cooldowns.get(player.getUniqueId());
        if (last != null && now - last < LOBBY_MESSAGE_COOLDOWN_MS) {
            return false;
        }
        cooldowns.put(player.getUniqueId(), now);
        return true;
    }

    // ================================================================== mac baslangici

    private void tryStart(Match match) {
        // Baslamadan once iki oyuncunun da gercekten arenada ve uygun durumda oldugunu dogrula
        for (UUID uuid : match.getPlayers()) {
            Player p = Bukkit.getPlayer(uuid);
            if (p == null || isExempt(p) || !match.getArena().getArea().contains(p.getLocation())) {
                detach(match, uuid);
            }
        }
        if (!match.isFull()) {
            backToWaiting(match);
            return;
        }
        ClanHook.Relation relation = relation(match);
        if (relation == ClanHook.Relation.NONE) {
            startFight(match);
        } else {
            startFriendly(match, relation);
        }
    }

    private ClanHook.Relation relation(Match match) {
        List<UUID> two = match.getPlayers();
        return !settings().isClanEnabled() || two.size() < 2
                ? ClanHook.Relation.NONE : clans.relation(two.get(0), two.get(1));
    }

    private void startTimer(Match match) {
        match.setTimerTask(Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(match), 20L, 20L));
    }

    private void startFight(Match match) {
        match.setState(MatchState.FIGHTING);
        match.setStartedAt(System.currentTimeMillis());
        match.setRemainingSeconds(settings().getMatchDuration());
        backups.begin(match);
        placeDoor(match);

        String time = match.getFormattedTime();
        for (Player p : onlinePlayers(match)) {
            match.getLastInside().put(p.getUniqueId(), p.getLocation());
            if (settings().isDisableFlight() && p.getAllowFlight()) {
                match.getFlyers().add(p.getUniqueId());
                p.setFlying(false);
                p.setAllowFlight(false);
                p.setFallDistance(0f);
            }
            sendTitle(p, settings().raw("baslik-basladi"), settings().raw("altbaslik-basladi", "sure", time), 10, 70, 20);
            settings().send(p, "arena-basladi");
            Effects.playSound(p, settings().getSound("kapi-kapanma"));
            Effects.playSound(p, settings().getSound("arena-baslama"));
        }
        startTimer(match);
    }

    // ================================================================== ayni klan / dost klan

    private void startFriendly(Match match, ClanHook.Relation relation) {
        match.setState(MatchState.FRIENDLY);
        match.setRemainingSeconds(settings().getClanLeaveSeconds());
        for (Player p : onlinePlayers(match)) {
            settings().send(p, relation == ClanHook.Relation.SAME ? "klan-ayni" : "klan-dost",
                    "saniye", String.valueOf(match.getRemainingSeconds()));
        }
        showFriendly(match, relation);
        startTimer(match);
    }

    private void showFriendly(Match match, ClanHook.Relation relation) {
        int left = match.getRemainingSeconds();
        String title = settings().raw(relation == ClanHook.Relation.SAME ? "baslik-klan-ayni" : "baslik-klan-dost");
        String subtitle = settings().raw("altbaslik-klan", "saniye", String.valueOf(left));
        for (Player p : onlinePlayers(match)) {
            sendTitle(p, title, subtitle, 0, 30, 5);
            if (left <= 10) {
                Effects.playSound(p, settings().getSound("klan-sayac"));
            }
        }
    }

    private void tickFriendly(Match match) {
        for (Player p : onlinePlayers(match)) {
            if (isExempt(p) || !match.getArena().getArea().contains(p.getLocation())) {
                leaveLobby(p, match, true);
                return;
            }
        }
        ClanHook.Relation relation = relation(match);
        if (relation == ClanHook.Relation.NONE) {
            // Bu arada biri klandan ayrildi: artik rakipler
            match.cancelTimer();
            onlinePlayers(match).forEach(Player::resetTitle);
            startFight(match);
            return;
        }
        match.setRemainingSeconds(match.getRemainingSeconds() - 1);
        if (match.getRemainingSeconds() > 0) {
            showFriendly(match, relation);
            return;
        }
        List<Player> both = onlinePlayers(match);
        for (UUID uuid : match.getPlayers()) {
            detach(match, uuid);
        }
        close(match);
        for (Player p : both) {
            p.resetTitle();
            settings().send(p, "klan-sure-doldu");
            pendingSpawn.add(p.getUniqueId());
            kill(p);
            if (!p.isDead()) {
                // Baska bir eklenti olumu engelledi: yine de odada kalamaz
                pendingSpawn.remove(p.getUniqueId());
                teleportToSpawn(p);
            }
        }
    }

    private void kill(Player player) {
        try {
            player.setHealth(0.0D);
        } catch (RuntimeException e) {
            plugin.getLogger().warning(player.getName() + " oldurulemedi: " + e);
        }
    }

    // ================================================================== saniyede bir

    private void tick(Match match) {
        if (matches.get(match.getArenaKey()) != match) {
            match.cancelTimer();
            return;
        }
        if (match.getState() == MatchState.FRIENDLY) {
            tickFriendly(match);
            return;
        }
        if (!match.isBusy()) {
            match.cancelTimer();
            return;
        }
        for (Player p : onlinePlayers(match)) {
            if (isControlled(p)) {
                handleControl(p, match);
                return;
            }
            keepInside(match, p);
        }
        match.setRemainingSeconds(match.getRemainingSeconds() - 1);
        int left = match.getRemainingSeconds();
        if (match.getState() == MatchState.ENDING) {
            if (left <= 0) {
                finish(match, false);
                return;
            }
            String bar = settings().raw("cubuk-toplama", "sure", match.getFormattedTime());
            onlinePlayers(match).forEach(p -> ActionBar.send(p, bar));
            return;
        }
        if (left <= 0) {
            timeUp(match);
            return;
        }
        String time = match.getFormattedTime();
        String bar = Text.colorize((left <= 60 ? "&c" : left <= 300 ? "&e" : "&a") + "&l" + time);
        for (Player p : onlinePlayers(match)) {
            if (!ActionBar.send(p, bar) && left % 60 == 0) {
                settings().send(p, "kalan-sure", "sure", time);
            }
            if (left <= 10) {
                sendTitle(p, Text.colorize("&c&l" + left), settings().raw("altbaslik-son-saniyeler"), 0, 20, 0);
            }
        }
    }

    /** Olaylara takilmadan disari cikmis dovuscuyu (baska eklenti, istemci hatasi) iceri geri koyar. */
    private void keepInside(Match match, Player player) {
        if (player.isDead()) {
            return;
        }
        Location now = player.getLocation();
        if (match.getArena().getArea().containsHorizontally(now)) {
            match.getLastInside().put(player.getUniqueId(), now);
            return;
        }
        Location back = match.getLastInside().get(player.getUniqueId());
        if (back != null) {
            player.setFallDistance(0f);
            teleport(player, back);
            settings().send(player, "kacis-yok");
        }
    }

    private void timeUp(Match match) {
        match.setState(MatchState.ENDING);
        int delay = settings().getDrawDoorDelay();
        for (Player p : onlinePlayers(match)) {
            sendTitle(p, settings().raw("baslik-sure-doldu"), settings().raw("altbaslik-sure-doldu"), 10, 70, 20);
            settings().send(p, "sure-doldu");
            if (delay > 0) {
                settings().send(p, "arena-cooldown", "saniye", String.valueOf(delay));
            }
            Effects.playSound(p, settings().getSound("arena-bitis"));
        }
        endIn(match, delay);
    }

    // ================================================================== mac sonu

    /** Bir oyuncu dovus sirasinda elendi (oldu / cikti). */
    private void eliminate(Match match, Player loser, boolean quit) {
        UUID loserId = loser.getUniqueId();
        detach(match, loserId);
        dropContainers(match, loserId);

        if (quit) {
            for (Player p : onlinePlayers(match)) {
                settings().send(p, "oyuncu-cikti", "oyuncu", loser.getName());
            }
        } else {
            settings().send(loser, "oyuncu-oldu", "oyuncu", loser.getName());
            for (Player p : onlinePlayers(match)) {
                settings().send(p, "oyuncu-oldu", "oyuncu", loser.getName());
            }
            settings().send(loser, "kaybettin");
            sendTitle(loser, settings().raw("baslik-kaybettin"), settings().raw("altbaslik-kaybettin"), 10, 60, 20);
            Effects.playSound(loser, settings().getSound("oyuncu-oldu"));
        }

        match.setState(MatchState.ENDING);

        Player winner = null;
        for (Player p : onlinePlayers(match)) {
            if (!p.isDead()) {
                winner = p;
                break;
            }
        }
        if (winner == null) {
            finish(match, false);
            return;
        }

        int wait = settings().getWinnerWait();
        String waitText = String.valueOf(wait);
        if (quit) {
            settings().send(winner, "rakip-cikti");
        }
        settings().send(winner, "arena-bitti", "kazanan", winner.getName());
        settings().send(loser, "arena-bitti", "kazanan", winner.getName());
        settings().send(winner, "kazandin", "saniye", waitText);
        if (wait > 0) {
            settings().send(winner, "arena-cooldown", "saniye", waitText);
        }
        sendTitle(winner, settings().raw("baslik-kazandin"), settings().raw("altbaslik-kazandin", "saniye", waitText), 10, 70, 20);
        Effects.playSound(winner, settings().getSound("kazanma"));
        Effects.playSound(winner, settings().getSound("arena-bitis"));
        endIn(match, wait);
    }

    /** Bitis asamasi; suresini saniyelik gorev sayar. */
    private void endIn(Match match, int seconds) {
        match.setRemainingSeconds(seconds);
        if (seconds <= 0) {
            finish(match, false);
        } else {
            startTimer(match);
        }
    }

    /**
     * Kapilari acar, kalan oyunculari spawn'a gonderir, maci kapatir ve arenayi eski haline getirir.
     *
     * @param hubFirst once HubThat spawn'i denensin mi
     */
    private void finish(Match match, boolean hubFirst) {
        match.cancelTimer();
        if (!matches.remove(match.getArenaKey(), match)) {
            return;
        }
        backups.discard(match);
        removeDoor(match);
        for (UUID uuid : match.getPlayers()) {
            detach(match, uuid);
            Player p = Bukkit.getPlayer(uuid);
            if (p == null) {
                continue;
            }
            if (!hubFirst) {
                settings().send(p, "kapilar-acildi");
            }
            p.setFallDistance(0f);
            teleportToSpawn(p, hubFirst);
            if (match.getFlyers().contains(uuid)) {
                p.setAllowFlight(true);
            }
        }
        returnContainers(match);
        if (match.getBackup() != null) {
            clearEntities(match);
        }
        backups.restoreAfter(match);
    }

    /** Kaybedenin koydugu sandik ve shulkerlar, icindekilerle kazanana kalir. */
    private void dropContainers(Match match, UUID owner) {
        match.getPlacedContainers().entrySet().removeIf(e -> {
            if (!e.getValue().equals(owner)) {
                return false;
            }
            Block block = e.getKey();
            for (ItemStack item : Containers.take(block)) {
                block.getWorld().dropItemNaturally(block.getLocation(), item);
            }
            return true;
        });
    }

    /** Arena eski haline donmeden, konulmus sandik ve shulkerlar sahibine geri verilir. */
    private void returnContainers(Match match) {
        for (Map.Entry<Block, UUID> e : match.getPlacedContainers().entrySet()) {
            Block block = e.getKey();
            Player owner = Bukkit.getPlayer(e.getValue());
            for (ItemStack item : Containers.take(block)) {
                if (owner == null || owner.isDead()) {
                    block.getWorld().dropItemNaturally(block.getLocation(), item);
                    continue;
                }
                for (ItemStack left : owner.getInventory().addItem(item).values()) {
                    owner.getWorld().dropItemNaturally(owner.getLocation(), left);
                }
            }
        }
        match.getPlacedContainers().clear();
    }

    /** Mac sirasinda ortaya cikan ok, TNT, kristal gibi varliklar; istenirse yerdeki itemler de. */
    private void clearEntities(Match match) {
        Cuboid a = match.getArena().getArea();
        World world = Bukkit.getWorld(a.getWorldName());
        if (world == null) {
            return;
        }
        long age = (System.currentTimeMillis() - match.getStartedAt()) / 50L + 20L;
        BoundingBox box = new BoundingBox(a.getMinX(), a.getMinY(), a.getMinZ(),
                a.getMaxX() + 1.0, a.getMaxY() + 1.0, a.getMaxZ() + 1.0);
        for (Entity e : world.getNearbyEntities(box)) {
            boolean fromMatch = e instanceof Projectile || e instanceof TNTPrimed || e instanceof FallingBlock
                    || e instanceof AreaEffectCloud || e instanceof EnderCrystal;
            if (fromMatch && e.getTicksLived() <= age || settings().isClearItems() && e instanceof Item) {
                e.remove();
            }
        }
    }

    /** Yetkili tarafindan veya arena silinirken mac zorla bitirilir (berabere). */
    public void forceEnd(Match match, boolean notify) {
        if (notify) {
            for (Player p : onlinePlayers(match)) {
                settings().send(p, "mac-bitirildi", "arena", match.getArena().getName());
            }
        }
        if (match.isBusy()) {
            finish(match, false);
            return;
        }
        // Bekleme lobisi: sadece dagit, isinlama yok
        for (UUID uuid : match.getPlayers()) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null && match.getState() == MatchState.FRIENDLY) {
                p.resetTitle();
            }
            detach(match, uuid);
        }
        close(match);
    }

    // ================================================================== olaylar

    /**
     * Oyuncu hile kontrolune alindi. Kendisine dokunulmaz (can, esya, konum); mac biter ve rakibi
     * HubThat spawn'ina gonderilir.
     */
    public void handleControl(Player player, Match match) {
        UUID uuid = player.getUniqueId();
        takenToControl.add(uuid);
        if (!match.isBusy()) {
            leaveLobby(player, match, false);
            return;
        }
        detach(match, uuid);
        match.cancelTimer();
        match.setState(MatchState.ENDING);
        for (Player other : onlinePlayers(match)) {
            settings().send(other, "kontrol-mac-bitti", "oyuncu", player.getName());
        }
        // RoseAC'nin isinlama olayi icinden cagrilabilir: rakip ayri tikte gonderilir
        Bukkit.getScheduler().runTask(plugin, () -> finish(match, true));
    }

    /**
     * Kontrolu biten oyuncunun ilk isinlanmasi. Kontrol iptal edilince RoseAC onu alindigi yere,
     * yani arenanin icine geri koyar.
     *
     * @return oraya degil buraya gitmeli; karisilmayacaksa null
     */
    public Location redirectAfterControl(Player player, Location to) {
        if (takenToControl.isEmpty() || !takenToControl.contains(player.getUniqueId()) || isControlled(player)) {
            return null;
        }
        takenToControl.remove(player.getUniqueId());
        return plugin.getArenaManager().at(to) == null ? null : spawnFor(player, true);
    }

    public void handleDeath(Player player) {
        UUID uuid = player.getUniqueId();
        Match match = playerMatches.get(uuid);
        if (match == null) {
            return;
        }
        if (!match.isBusy()) {
            leaveLobby(player, match, false);
            return;
        }
        pendingSpawn.add(uuid);
        if (match.getState() == MatchState.FIGHTING) {
            eliminate(match, player, quitting.contains(uuid));
            return;
        }
        // Bitis asamasinda (kazanan item toplarken / berabere beklerken) olen oyuncu sadece cikarilir
        detach(match, uuid);
        if (match.isEmpty()) {
            finish(match, false);
        }
    }

    public void handleQuit(Player player) {
        UUID uuid = player.getUniqueId();
        joinMessageCooldown.remove(uuid);
        leaveMessageCooldown.remove(uuid);
        takenToControl.remove(uuid);
        Match match = playerMatches.get(uuid);
        if (match == null) {
            return;
        }
        if (!match.isBusy()) {
            leaveLobby(player, match, false);
            return;
        }
        if (isControlled(player)) {
            handleControl(player, match);
            takenToControl.remove(uuid);
            return;
        }
        if (match.getState() == MatchState.FIGHTING) {
            if (settings().isKillOnQuit() && !player.isDead()) {
                // Itemler arenaya dussun: olum olayi uzerinden kayip akisi calisir
                quitting.add(uuid);
                kill(player);
                quitting.remove(uuid);
            }
            if (playerMatches.get(uuid) == match) {
                // Olum gerceklesmedi (iptal edildi / ayar kapali): hukmen maglubiyet
                teleportToSpawn(player);
                eliminate(match, player, true);
            }
            return;
        }
        detach(match, uuid);
        teleportToSpawn(player);
        if (match.isEmpty()) {
            finish(match, false);
        }
    }

    /** Oyuncu dogarken spawn'a gonderilmesi gerekiyorsa hedef konumu dondurur, yoksa null. */
    public Location consumeRespawnLocation(Player player) {
        if (!pendingSpawn.remove(player.getUniqueId()) || isControlled(player)) {
            return null;
        }
        return spawnFor(player, false);
    }

    /** Sunucuya girdiginde: bekleyen spawn isinlamasi varsa uygula, dolu arenada dogduysa cikar. */
    public void handleJoin(Player player) {
        if (isControlled(player)) {
            return;
        }
        if (!player.isDead() && pendingSpawn.remove(player.getUniqueId())) {
            teleportToSpawn(player);
            return;
        }
        Arena arena = plugin.getArenaManager().at(player.getLocation());
        if (arena == null || !arena.hasDoor() || getMatch(player) != null || isExempt(player)) {
            return;
        }
        String closed = closedReason(arena);
        if (closed != null) {
            settings().send(player, closed);
            teleportToSpawn(player);
        }
    }

    /** Blok, mac sirasinda kapali olan bir kapinin parcasi mi. */
    public boolean isActiveDoorBlock(Block block) {
        for (Match match : matches.values()) {
            Cuboid door = match.getPlacedDoor();
            if (door != null && match.isBusy() && door.contains(block)) {
                return true;
            }
        }
        return false;
    }

    // ================================================================== yonetim

    /** Arena silinmeden/yeniden yuklenmeden once ilgili maci kapatir. */
    public void endMatchFor(Arena arena) {
        Match match = matches.get(arena.getKey());
        if (match != null) {
            forceEnd(match, true);
        }
    }

    /** Reload sonrasi artik var olmayan arenalardaki maclari ve butun lobileri kapatir. */
    public void validateAfterReload() {
        for (Match match : new ArrayList<>(matches.values())) {
            if (!match.isBusy() || plugin.getArenaManager().get(match.getArena().getName()) == null) {
                forceEnd(match, match.isBusy());
            }
        }
    }

    /** Plugin acilisinda bos arenalarin kapilarini acar (cokme sonrasi kalan bloklar). */
    public void openAllIdleDoors() {
        for (Arena arena : plugin.getArenaManager().getArenas()) {
            if (arena.hasDoor() && !isBusy(arena)) {
                fill(arena.getDoor(), Material.AIR);
            }
        }
    }

    public void shutdown() {
        for (Match match : new ArrayList<>(matches.values())) {
            try {
                forceEnd(match, false);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Mac kapatilirken hata: " + match.getArena().getName() + " (" + e + ")");
            }
        }
        matches.clear();
        playerMatches.clear();
        internalTeleport.clear();
        joinMessageCooldown.clear();
        leaveMessageCooldown.clear();
        quitting.clear();
        takenToControl.clear();
    }

    // ================================================================== yardimcilar

    private void detach(Match match, UUID uuid) {
        match.removePlayer(uuid);
        playerMatches.remove(uuid, match);
    }

    private List<Player> onlinePlayers(Match match) {
        List<Player> list = new ArrayList<>(2);
        for (UUID uuid : match.getPlayers()) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null) {
                list.add(p);
            }
        }
        return list;
    }

    /** /1v1 setspawn, HubThat, ana dunyanin spawn'i; {@code hubFirst} ise once HubThat. Hic dunya yoksa null. */
    public Location spawnFor(Player player, boolean hubFirst) {
        Location own = settings().getConfiguredSpawn();
        if (own != null && !hubFirst) {
            return own;
        }
        Location hub = settings().isHubThatEnabled() ? hubThat.find(player.getWorld().getName()) : null;
        if (hub != null) {
            return hub;
        }
        if (own != null) {
            return own;
        }
        List<World> worlds = Bukkit.getWorlds();
        return worlds.isEmpty() ? null : worlds.get(0).getSpawnLocation().add(0.5, 0, 0.5);
    }

    public void teleportToSpawn(Player player) {
        teleportToSpawn(player, false);
    }

    private void teleportToSpawn(Player player, boolean hubFirst) {
        if (player.isDead()) {
            pendingSpawn.add(player.getUniqueId());
            return;
        }
        Location target = spawnFor(player, hubFirst);
        if (target == null) {
            return;
        }
        teleport(player, target);
        if (settings().isTeleportEffect()) {
            Effects.playEffect(player.getLocation(), settings().getTeleportEffectName());
        }
    }

    private void teleport(Player player, Location target) {
        UUID uuid = player.getUniqueId();
        internalTeleport.add(uuid);
        try {
            player.leaveVehicle();
            // Sirtinda yolcu (oyuncu, evcil hayvan) olan isinlanamaz
            player.eject();
            player.teleport(target);
        } catch (RuntimeException e) {
            plugin.getLogger().warning(player.getName() + " isinlanamadi: " + e);
        } finally {
            internalTeleport.remove(uuid);
        }
    }

    private void placeDoor(Match match) {
        Arena arena = match.getArena();
        if (arena.hasDoor()) {
            match.setPlacedDoor(arena.getDoor());
            fill(arena.getDoor(), parseDoorMaterial(arena.getDoorMaterial()));
        }
    }

    private void removeDoor(Match match) {
        if (match.getPlacedDoor() != null) {
            fill(match.getPlacedDoor(), Material.AIR);
        }
    }

    private static void fill(Cuboid region, Material material) {
        World world = Bukkit.getWorld(region.getWorldName());
        if (world == null) {
            return;
        }
        for (int x = region.getMinX(); x <= region.getMaxX(); x++) {
            for (int y = region.getMinY(); y <= region.getMaxY(); y++) {
                for (int z = region.getMinZ(); z <= region.getMaxZ(); z++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (block.getType() != material) {
                        block.setType(material, false);
                    }
                }
            }
        }
    }

    /** Kapi icin uygun blok mu: gercek, kati, yercekimsiz blok. */
    public static Material parseValidDoorMaterial(String name) {
        if (name == null) {
            return null;
        }
        String clean = name.trim().toUpperCase(Locale.ROOT);
        if (clean.startsWith("MINECRAFT:")) {
            clean = clean.substring("MINECRAFT:".length());
        }
        if (clean.isEmpty() || clean.startsWith("LEGACY_")) {
            return null;
        }
        Material material = Material.matchMaterial(clean);
        if (material == null) {
            return null;
        }
        return isValidDoorMaterial(material) ? material : null;
    }

    public static boolean isValidDoorMaterial(Material material) {
        if (material == null || material.name().startsWith("LEGACY_")) {
            return false;
        }
        return material.isBlock() && !material.isAir() && material.isSolid() && !material.hasGravity();
    }

    private static Material parseDoorMaterial(String name) {
        Material material = parseValidDoorMaterial(name);
        return material != null ? material : Material.IRON_BARS;
    }

    private static void sendTitle(Player player, String title, String subtitle, int fadeIn, int stay, int fadeOut) {
        player.sendTitle(title, subtitle, fadeIn, stay, fadeOut);
    }
}
