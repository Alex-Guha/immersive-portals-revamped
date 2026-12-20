/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import de.nick1st.imm_ptl.events.ReadPortalDataEvent;
import de.nick1st.imm_ptl.events.WritePortalDataEvent;
import iprevamped.api.IPPortalSettingsAPI.Rim;
import iprevamped.api.ShipUse;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.common.NeoForge;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalExtension;

import java.util.Locale;

/**
 * What a portal's own mod (or a command) says about it ({@code iprevamped.api.IPPortalSettingsAPI}): whether ships use
 * it, whether it gets a rim, whether it may be mounted on a ship, how far away it is drawn. Kept in the portal's NBT
 * under {@value #KEY} ({@code {ships:"refuse", rim:"never", mountable:false, drawRange:500.0}}, defaults left out), so it
 * saves with the portal, reaches clients with it and can be set with {@code /portal set_portal_nbt}. Each portal of a
 * cluster has its own copy; the ship settings' setters write them all, and the face a ship goes through decides. The
 * draw range is set per portal: each face is seen from its own side.
 */
public final class IPPortalShipSettings {
    public static final String KEY = IPRevampedIds.MOD_ID;

    /** {@code drawRange}: blocks, 0 for no limit of the portal's own. */
    public record Settings(ShipUse ships, Rim rim, boolean mountable, double drawRange) {
        public static final Settings DEFAULT = new Settings(ShipUse.ALLOW, Rim.AUTO, true, 0);

        public Settings withShips(final ShipUse ships) {
            return new Settings(ships, rim, mountable, drawRange);
        }

        public Settings withRim(final Rim rim) {
            return new Settings(ships, rim, mountable, drawRange);
        }

        public Settings withMountable(final boolean mountable) {
            return new Settings(ships, rim, mountable, drawRange);
        }

        /** NaN, infinite, zero or negative ranges mean no limit. */
        public Settings withDrawRange(final double drawRange) {
            return new Settings(ships, rim, mountable, validRange(drawRange));
        }
    }

    private IPPortalShipSettings() {
    }

    /** Reads and writes the settings with every portal's NBT (always, so a portal's setting survives a save made without Sable). */
    public static void init() {
        NeoForge.EVENT_BUS.addListener(ReadPortalDataEvent.class, e -> read(e.portal, e.tag));
        NeoForge.EVENT_BUS.addListener(WritePortalDataEvent.class, e -> write(e.portal, e.tag));
    }

    public static Settings of(final Portal portal) {
        final Settings settings = PortalExtension.get(portal).shipSettings;
        return settings == null ? Settings.DEFAULT : settings;
    }

    /** Sets {@code settings} on every loaded portal of {@code portal}'s cluster, and resyncs them. */
    public static void setForCluster(final Portal portal, final java.util.function.UnaryOperator<Settings> change) {
        PortalExtension.forClusterPortals(portal, p -> {
            put(p, change.apply(of(p)));
            p.reloadAndSyncToClientNextTick();
        });
    }

    /** Changes {@code portal}'s settings alone, and resyncs it. */
    public static void set(final Portal portal, final java.util.function.UnaryOperator<Settings> change) {
        put(portal, change.apply(of(portal)));
        portal.reloadAndSyncToClientNextTick();
    }

    /** Gives {@code to} the settings of {@code from} (a portal made from another: its flipped, reverse or parallel portal). */
    public static void copy(final Portal to, final Portal from) {
        put(to, of(from));
    }

    private static void put(final Portal portal, final Settings settings) {
        PortalExtension.get(portal).shipSettings = settings.equals(Settings.DEFAULT) ? null : settings;
    }

    private static void read(final Portal portal, final CompoundTag tag) {
        if (!tag.contains(KEY, CompoundTag.TAG_COMPOUND)) {
            put(portal, Settings.DEFAULT);
            return;
        }
        final CompoundTag ours = tag.getCompound(KEY);
        put(portal, new Settings(
                parse(ShipUse.class, ours.getString("ships"), ShipUse.ALLOW),
                parse(Rim.class, ours.getString("rim"), Rim.AUTO),
                !ours.contains("mountable") || ours.getBoolean("mountable"),
                validRange(ours.getDouble("drawRange"))));
    }

    private static void write(final Portal portal, final CompoundTag tag) {
        final Settings settings = of(portal);
        if (settings.equals(Settings.DEFAULT)) {
            return;
        }
        final CompoundTag ours = new CompoundTag();
        if (settings.ships() != ShipUse.ALLOW) {
            ours.putString("ships", settings.ships().name().toLowerCase(Locale.ROOT));
        }
        if (settings.rim() != Rim.AUTO) {
            ours.putString("rim", settings.rim().name().toLowerCase(Locale.ROOT));
        }
        if (!settings.mountable()) {
            ours.putBoolean("mountable", false);
        }
        if (settings.drawRange() > 0) {
            ours.putDouble("drawRange", settings.drawRange());
        }
        tag.put(KEY, ours);
    }

    private static double validRange(final double range) {
        return Double.isFinite(range) && range > 0 ? range : 0;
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
