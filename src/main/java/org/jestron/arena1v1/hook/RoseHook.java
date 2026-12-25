package org.jestron.arena1v1.hook;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

/**
 * RoseAC baglantisi: oyuncu su an hile kontrolunde (SS) mi. RoseAC oturumu, oyuncuyu isinlamadan
 * once acar; bu yuzden isinlanma olayi sirasinda sorulunca dogru cevap verir.
 */
public final class RoseHook {

    private final Logger logger;
    private Plugin resolvedFor;
    private Method controls;
    private Method of;

    public RoseHook(Logger logger) {
        this.logger = logger;
    }

    public boolean isActive() {
        return resolve() != null;
    }

    public boolean isControlled(UUID player) {
        Plugin rose = resolve();
        if (rose == null) {
            return false;
        }
        try {
            Object all = controls.invoke(rose);
            return all != null && of.invoke(all, player) != null;
        } catch (Exception e) {
            fail(e);
            return false;
        }
    }

    private Plugin resolve() {
        Plugin rose = Bukkit.getPluginManager().getPlugin("RoseAC");
        if (rose == null || !rose.isEnabled()) {
            return null;
        }
        if (rose != resolvedFor) {
            resolvedFor = rose;
            of = null;
            try {
                controls = rose.getClass().getMethod("controls");
                of = controls.getReturnType().getMethod("of", UUID.class);
            } catch (Exception | LinkageError e) {
                fail(e);
            }
        }
        return of == null ? null : rose;
    }

    private void fail(Throwable t) {
        of = null;
        logger.warning("RoseAC baglantisi kurulamadi (RoseAC surumu eski olabilir), kontrol takibi kapali: " + t);
    }
}
