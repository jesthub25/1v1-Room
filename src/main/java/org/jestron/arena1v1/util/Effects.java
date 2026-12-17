package org.jestron.arena1v1.util;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import org.bukkit.Effect;
import org.bukkit.Keyed;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Ses ve efekt oynatma (1.16 - 1.21.x ve ustu).
 * <p>
 * 1.21.3+ surumlerinde {@code Sound} enum olmaktan cikti. Bu sinif sesleri once registry
 * anahtari (string) uzerinden calar; registry yoksa enum sabitine geri duser.
 */
public final class Effects {

    /** Cozumlenemeyen ses icin isaret. */
    private static final Object INVALID = new Object();

    private static Map<String, String> keysByLegacyName;
    private static final Map<String, Object> resolved = new HashMap<>();
    private static Logger logger;

    private Effects() {
    }

    public static void init(Logger pluginLogger) {
        logger = pluginLogger;
        keysByLegacyName = null;
        resolved.clear();
    }

    /** Config'deki ses ismini oyuncuya calar. Bos/gecersiz ise sessizce atlar. */
    public static void playSound(Player player, String configured) {
        if (player == null || configured == null) {
            return;
        }
        String value = configured.trim();
        if (value.isEmpty()) {
            return;
        }
        Object sound = resolved.get(value);
        if (sound == null) {
            sound = resolve(value);
            resolved.put(value, sound);
            if (sound == INVALID && logger != null) {
                logger.warning("Gecersiz ses ismi config'de: " + configured);
            }
        }
        if (sound == INVALID) {
            return;
        }
        try {
            if (sound instanceof String) {
                player.playSound(player.getLocation(), (String) sound, 1.0f, 1.0f);
            } else {
                player.playSound(player.getLocation(), (Sound) sound, 1.0f, 1.0f);
            }
        } catch (Throwable ignored) {
            // ses calinamazsa oyunu etkilememeli
        }
    }

    private static Object resolve(String value) {
        if (value.indexOf('.') >= 0 || value.indexOf(':') >= 0) {
            return value.toLowerCase(Locale.ROOT);
        }
        String legacyName = value.toUpperCase(Locale.ROOT);
        String key = legacyKeys().get(legacyName);
        if (key != null) {
            return key;
        }
        Object constant = enumConstant(legacyName);
        return constant != null ? constant : INVALID;
    }

    /** Eski surumlerde (Sound enum iken) dogrudan enum sabiti. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object enumConstant(String name) {
        try {
            Class<?> soundClass = Class.forName("org.bukkit.Sound");
            if (!soundClass.isEnum()) {
                return null;
            }
            return Enum.valueOf((Class) soundClass, name);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Map<String, String> legacyKeys() {
        if (keysByLegacyName != null) {
            return keysByLegacyName;
        }
        Map<String, String> map = new HashMap<>();
        try {
            Iterable<?> registry = soundRegistry();
            if (registry != null) {
                for (Object entry : registry) {
                    if (!(entry instanceof Keyed)) {
                        continue;
                    }
                    NamespacedKey key = ((Keyed) entry).getKey();
                    String legacyName = key.getKey().replace('.', '_').toUpperCase(Locale.ROOT);
                    map.put(legacyName, key.toString());
                }
            }
        } catch (Throwable ignored) {
            // registry yok/okunamadi: enum yedegi kullanilir
        }
        keysByLegacyName = map;
        return map;
    }

    /** Surume gore SOUND_EVENT (yeni) veya SOUNDS (eski) registry'si; dogrudan alan baglantisi yok. */
    private static Iterable<?> soundRegistry() {
        try {
            Class<?> registryClass = Class.forName("org.bukkit.Registry");
            for (String field : new String[]{"SOUND_EVENT", "SOUNDS"}) {
                try {
                    Object value = registryClass.getField(field).get(null);
                    if (value instanceof Iterable) {
                        return (Iterable<?>) value;
                    }
                } catch (NoSuchFieldException ignored) {
                    // diger ismi dene
                }
            }
        } catch (Throwable ignored) {
            // yok
        }
        return null;
    }

    /** Spawn isinlanma efekti. */
    public static void playEffect(Location location, String effectName) {
        if (location == null || effectName == null || effectName.trim().isEmpty()) {
            return;
        }
        World world = location.getWorld();
        if (world == null) {
            return;
        }
        try {
            Effect effect = Effect.valueOf(effectName.trim().toUpperCase(Locale.ROOT));
            world.playEffect(location, effect, 0);
        } catch (Throwable ignored) {
            // gecersiz efekt veya veri gerektiren efekt: sessizce atla
        }
    }
}
