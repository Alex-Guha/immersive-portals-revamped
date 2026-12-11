/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
/**
 * The public API of Immersive Portals Revamped (mod id {@code immersive_portals_revamped}): everything another mod may
 * call is in this package, and everything outside it may change in any release. Start at
 * {@link iprevamped.api.IPRevampedAPI}.
 *
 * <p>Promises:
 * <ul>
 * <li>A member of this package is not removed or changed in a later release, except as a breaking change named in the
 * changelog; additions raise {@link iprevamped.api.IPRevampedAPI#version()}.</li>
 * <li>Records here are outputs: mods read them and never construct them, so a component added later is not a break.
 * Read them through their accessors, not with record patterns, which a component added later would break.</li>
 * <li>Signatures use only our types and those of Immersive Portals, Minecraft, NeoForge, Sable and JOML.</li>
 * <li>Decisions are events on the NeoForge bus, each with one way to say no and the strictest answer winning: a portal
 * closed ahead of time ({@link iprevamped.api.PortalAccessQueryEvent#close}), a crossing or a portal's creation
 * refused ({@link iprevamped.api.PortalCrossingEvent#cancel}, {@link iprevamped.api.PortalCreationEvent#cancel}), what
 * a ship may do at a portal ({@link iprevamped.api.ShipPortalCheckEvent#decide}). Where a message goes with a refusal,
 * the first refusal's message is shown. Hooks around a ship's move are callbacks, called in a fixed order. A listener or
 * callback that throws is caught and logged once.</li>
 * </ul>
 *
 * <p>To build against it, depend on our jar {@code compileOnly} (and on Sable, for the ship parts), and declare an
 * optional dependency on {@code immersive_portals_revamped} in {@code neoforge.mods.toml}. Touch these classes from one
 * class of your own that is loaded only when {@code ModList.get().isLoaded("immersive_portals_revamped")}.
 */
package iprevamped.api;
