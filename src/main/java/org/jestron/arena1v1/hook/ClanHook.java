package org.jestron.arena1v1.hook;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

/**
 * ClanSwordPlugin (Klan-KilicEfekt) baglantisi. Derleme bagimliligi yoktur; plugin yoksa
 * herkes yabanci sayilir.
 */
public final class ClanHook {

    public enum Relation {
        /** Aralarinda klan bagi yok. */
        NONE,
        /** Ayni klandalar. */
        SAME,
        /** Dost klanlardalar. */
        ALLY
    }

    private final Logger logger;
    private Plugin resolvedFor;
    private Method getClanManager;
    private Method getAllyManager;
    private Method getPlayerClan;
    private Method getName;
    private Method isAllied;

    public ClanHook(Logger logger) {
        this.logger = logger;
    }

    public boolean isActive() {
        return resolve() != null;
    }

    public Relation relation(UUID a, UUID b) {
        Plugin clan = resolve();
        if (clan == null) {
            return Relation.NONE;
        }
        try {
            Object clans = getClanManager.invoke(clan);
            if (clans == null) {
                return Relation.NONE;
            }
            Object clanA = getPlayerClan.invoke(clans, a);
            Object clanB = clanA == null ? null : getPlayerClan.invoke(clans, b);
            if (clanB == null) {
                return Relation.NONE;
            }
            if (clanA == clanB) {
                return Relation.SAME;
            }
            Object allies = getAllyManager.invoke(clan);
            boolean allied = allies != null
                    && Boolean.TRUE.equals(isAllied.invoke(allies, getName.invoke(clanA), getName.invoke(clanB)));
            return allied ? Relation.ALLY : Relation.NONE;
        } catch (Exception e) {
            fail(e);
            return Relation.NONE;
        }
    }

    private Plugin resolve() {
        Plugin clan = Bukkit.getPluginManager().getPlugin("ClanSwordPlugin");
        if (clan == null || !clan.isEnabled()) {
            return null;
        }
        if (clan != resolvedFor) {
            resolvedFor = clan;
            isAllied = null;
            try {
                getClanManager = clan.getClass().getMethod("getClanManager");
                getAllyManager = clan.getClass().getMethod("getAllyManager");
                getPlayerClan = getClanManager.getReturnType().getMethod("getPlayerClan", UUID.class);
                getName = getPlayerClan.getReturnType().getMethod("getName");
                isAllied = getAllyManager.getReturnType().getMethod("isAllied", String.class, String.class);
            } catch (Exception | LinkageError e) {
                fail(e);
            }
        }
        return isAllied == null ? null : clan;
    }

    private void fail(Throwable t) {
        isAllied = null;
        logger.warning("ClanSwordPlugin baglantisi kurulamadi, klan kontrolu kapali: " + t);
    }
}
