# Ships and portals

**API:** [Overview](README.md) · Ships · [Rendering](rendering.md) · [Blocks through portals](blocks-through-portals.md) · [Access](access.md)

Sable ships part way through portals, crossing them, and carrying portals of their own. Drawing a ship cut at a portal is on the [Rendering](rendering.md#ipstraddlerenderapi-client) page.

## [`IPStraddleAPI`](../../src/main/java/iprevamped/api/IPStraddleAPI.java) (server and client)

A ship part way through a portal (a straddle session). Which portal a point of the ship is past, and where that point is on the other side:

```java
IPStraddleAPI.ShipSession session = IPStraddleAPI.sessionAt(ship, worldPoint);
Level level = session == null ? ship.getLevel() : server.getLevel(session.destDim());
Vec3 there = session == null ? worldPoint : session.map().mapPoint(worldPoint);
```

`sessionsOf(ship)` lists them all. Ask again each tick rather than keeping a session. `shipsUsing(portal, asExit)` (server) lists the ships part way through a portal, for a mod that waits before closing one.

## [`IPShipCrossingAPI`](../../src/main/java/iprevamped/api/IPShipCrossingAPI.java) (server)

Hooks around a ship's move through a portal, for mods with state on ships. A move loads a new copy of the ship (same UUID, new block entities, maybe another plot), so only what block entities save crosses:

```java
IPShipCrossingAPI.addListener(new IPShipCrossingAPI.Listener() {
    public void beforeMove(IPShipCrossingAPI.ShipMove move) { /* save what must travel */ }
    public void afterMoved(IPShipCrossingAPI.GroupMoved moved) { /* fix links: moved.shifts(), moved.stayed() */ }
    public void moveFailed(IPShipCrossingAPI.ShipMove move, ServerSubLevel restored, BlockPos shift) { /* undo beforeMove */ }
});
```

`move.mapPoint(...)` maps a world position carried with the ship to where it ends up (`mapDisplacement` and `mapDirection` for vectors; a portal of another scale resizes the ship). `afterMoved` comes once per crossing, after every tied ship has moved and taken its new size; a ship that cannot be moved at all (too tall for the destination, no free plot there) gets neither hook. Ships tied by Sable's `getConnectionDependencies` or by a joint cross together; override `tieReach` if your ties hold ships further apart than their own size. Free physics objects (`BoxPhysicsObject` and the like) never cross; the Javadoc says how to carry one yourself. The client gets no hook: it sees the ship removed and one with the same UUID added, so key client state by UUID.

## [`ShipPortalCheckEvent`](../../src/main/java/iprevamped/api/ShipPortalCheckEvent.java) (server)

On the NeoForge bus: decide whether a ship may use a portal, each tick it is near one that our own rules let it use (it is not asked about a portal that already ignores ships, the ship's own portal, or one a player aboard is kept out of). `event.decide(ShipUse.REFUSE)` lets it rest half through but not cross; `ShipUse.IGNORE` makes the portal not exist for it. You can only make the answer stricter. Keep listeners cheap.

## [`IPPortalSettingsAPI`](../../src/main/java/iprevamped/api/IPPortalSettingsAPI.java) (server)

Settings of your portal, saved with it:

- `setShips`, a [`ShipUse`](../../src/main/java/iprevamped/api/ShipUse.java): `ALLOW`, `REFUSE` (ships can rest half through but not cross) or `IGNORE` (they pass as if it weren't there).
- `setRim`: the invisible frame of portals in open air, `AUTO`, `ALWAYS` or `NEVER`.
- `setMountable(false)`: the portal stays off ships when the blocks under it are assembled.
- `setDrawRange(blocks)`: how far away this portal shows its far side, if less than the player's own limit ([Rendering](rendering.md)). Unlike the others it is set on the one portal, not its whole cluster.

Commands can set the same: `/portal set_portal_nbt {immersive_portals_revamped:{ships:"refuse"}}` (`drawRange:500.0` for the range).

## [`IPShipPortalsAPI`](../../src/main/java/iprevamped/api/IPShipPortalsAPI.java) (server and client)

Mount a portal of your own on a ship, so it moves with the ship and is treated as a portal built on one:

```java
String refused = IPShipPortalsAPI.mount(portal, IPShipPortalsAPI.End.NEAR, ship, plotPos,
        PortalManipulation.getPortalOrientationQuaternion(plotAxisW, plotAxisH));
IPShipPortalsAPI.addShatterListener((portal, reason) -> { /* your portal is gone */ });
```

`plotPos` and the axes are in the ship's plot (where its blocks are). `End.FAR` mounts the end the portal leads to. `mount` returns null when the portal is mounted, or the reason it couldn't be (words for a log or a player: don't branch on them). Mounting an end again where it already is does nothing, so you can mount your portals each time you check them; `mountOf` gives the ship and plot pose an end is mounted at. `mount`, `unmount` and the shatter listeners are server side; `carrierOf` (the ship carrying an end), `mountOf` and `isShipMounted` (whether either end of the portal's cluster rides a ship) work on both sides.
