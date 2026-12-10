/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import de.nick1st.imm_ptl.events.ReadPortalDataEvent;
import de.nick1st.imm_ptl.events.WritePortalDataEvent;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.common.NeoForge;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalExtension;

import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * What a portal's own mod (or a command) says about ships at it ({@code iprevamped.api.IPShipPortalSettings}): whether
 * ships use it, whether it gets a rim, whether it may be mounted on a ship. Kept in the portal's NBT under
 * {@value #KEY} ({@code {ships:"refuse", rim:"never", mountable:false}}, defaults left out), so it saves with the portal,
 * reaches clients with it and can be set with {@code /portal set_portal_nbt}. Each portal of a cluster has its own copy;
 * the setters write them all, and the face a ship goes through decides.
 */
public final class IPPortalShipSettings {
    public static final String KEY = IPRevampedIds.MOD_ID;

    public enum Ships { ALLOW, IGNORE, REFUSE }

    public enum Rim { AUTO, ALWAYS, NEVER }

    public record Settings(Ships ships, Rim rim, boolean mountable) {
        public static final Settings DEFAULT = new Settings(Ships.ALLOW, Rim.AUTO, true);
    }

    private static final Map<Portal, Settings> SETTINGS = new WeakHashMap<>();

    private IPPortalShipSettings() {
    }

    /** Reads and writes the settings with every portal's NBT (always, so a portal's setting survives a save made without Sable). */
    public static void init() {
        NeoForge.EVENT_BUS.addListener(ReadPortalDataEvent.class, e -> read(e.portal, e.tag));
        NeoForge.EVENT_BUS.addListener(WritePortalDataEvent.class, e -> write(e.portal, e.tag));
    }

    public static Settings of(final Portal portal) {
        synchronized (SETTINGS) {
            return SETTINGS.getOrDefault(portal, Settings.DEFAULT);
        }
    }

    /** Sets {@code settings} on every loaded portal of {@code portal}'s cluster, and resyncs them. */
    public static void setForCluster(final Portal portal, final java.util.function.UnaryOperator<Settings> change) {
        PortalExtension.forClusterPortals(portal, p -> {
            put(p, change.apply(of(p)));
            p.reloadAndSyncToClientNextTick();
        });
    }

    /** Gives {@code to} the settings of {@code from} (a portal made from another: its flipped, reverse or parallel portal). */
    public static void copy(final Portal to, final Portal from) {
        put(to, of(from));
    }

    private static void put(final Portal portal, final Settings settings) {
        synchronized (SETTINGS) {
            if (settings.equals(Settings.DEFAULT)) {
                SETTINGS.remove(portal);
            } else {
                SETTINGS.put(portal, settings);
            }
        }
    }

    private static void read(final Portal portal, final CompoundTag tag) {
        if (!tag.contains(KEY, CompoundTag.TAG_COMPOUND)) {
            put(portal, Settings.DEFAULT);
            return;
        }
        final CompoundTag ours = tag.getCompound(KEY);
        put(portal, new Settings(
                parse(Ships.class, ours.getString("ships"), Ships.ALLOW),
                parse(Rim.class, ours.getString("rim"), Rim.AUTO),
                !ours.contains("mountable") || ours.getBoolean("mountable")));
    }

    private static void write(final Portal portal, final CompoundTag tag) {
        final Settings settings = of(portal);
        if (settings.equals(Settings.DEFAULT)) {
            return;
        }
        final CompoundTag ours = new CompoundTag();
        if (settings.ships() != Ships.ALLOW) {
            ours.putString("ships", settings.ships().name().toLowerCase(Locale.ROOT));
        }
        if (settings.rim() != Rim.AUTO) {
            ours.putString("rim", settings.rim().name().toLowerCase(Locale.ROOT));
        }
        if (!settings.mountable()) {
            ours.putBoolean("mountable", false);
        }
        tag.put(KEY, ours);
    }

    private static <E extends Enum<E>> E parse(final Class<E> type, final String name, final E fallback) {
        if (name.isEmpty()) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, name.toUpperCase(Locale.ROOT));
        } catch (final IllegalArgumentException e) {
            return fallback;
        }
    }
}
