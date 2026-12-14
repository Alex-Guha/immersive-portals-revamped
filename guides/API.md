# API for addon developers

Everything another mod may call is in the package [`iprevamped.api`](../src/main/java/iprevamped/api/). It stays compatible between releases; anything outside it may change in any release. The Javadoc of each class has the details.

**The API is in beta with 3.0.** Until 3.0 is out of beta (releases named `3.x.y-beta`), names in the package may still change between beta releases; we avoid it where we can, and the changelog says when one does. From the first release without `-beta`, the promise above holds.

## Setup

Depend on our jar at compile time only, and on Sable for the ship parts:

```groovy
repositories {
    maven { url "https://cursemaven.com"; content { includeGroup "curse.maven" } }
    maven { url "https://api.modrinth.com/maven"; content { includeGroup "maven.modrinth" } }
}
dependencies {
    compileOnly "curse.maven:immersive-portals-aeronautics-1735987:<file id>"
    compileOnly "maven.modrinth:sable:<version id>"
}
```

Our mod runs without Sable, and so does the API: a call that takes no Sable type (`IPShipCrossingAPI.addListener`, `IPShipPortalsAPI.carrierOf`, `IPStraddleRenderAPI.isDrawn(BlockEntity)`, the access and ray APIs) answers as for a world with no ships, so you need no Sable check of your own around those. Keep Sable's own types out of any class of yours that loads without it: an `IPShipCrossingAPI.Listener` names `ServerSubLevel`, so implement it in a class loaded only with Sable.

Declare us as optional in `neoforge.mods.toml` (mod id `immersive_portals_revamped` since 3.0; up to 2.x it was `ip_aeronautics`, which has no API), with the first release that has the API (see [changelog/](../changelog/)) as the lower bound:

```toml
[[dependencies.yourmod]]
modId = "immersive_portals_revamped"
type = "optional"
versionRange = "[<first release with the API>,)"
```

Touch our classes only from a class of your own that is loaded when `ModList.get().isLoaded("immersive_portals_revamped")`. For anything added after your lower bound, check `IPRevampedAPI.version()`.

## What there is

**`IPRevampedAPI`**: the API version, and whether straddling and ship-mounted portals are on (`isStraddlingOn(server)`, `areShipPortalsOn(server)`).

**`IPStraddleAPI`**: a ship part way through a portal (a straddle session). Which portal a point of the ship is past, and where that point is on the other side:

```java
IPStraddleAPI.ShipSession session = IPStraddleAPI.sessionAt(ship, worldPoint);
Level level = session == null ? ship.getLevel() : server.getLevel(session.destDim());
Vec3 there = session == null ? worldPoint : session.map().mapPoint(worldPoint);
```

`sessionsOf(ship)` lists them all. Works on the server and the client; ask again each tick rather than keeping a session.

**`PortalMap`**: a map through a portal, scale included (`mapPoint`, `mapDisplacement` for differences and velocities, `mapDirection` for normals and axes, `mapPose`, `unmap...`, `inverse`, `then`). Displacements are scaled and directions are not: mixing them up shows only at a portal of another scale. `PortalMap.of(portal)` gives a portal's map (not a mirror's: a reflection is no turn), `PortalMap.of(origin, dest, rotation, scale)` rebuilds a saved one.

**`IPStraddleRenderAPI`** (client): a ship part way through a portal is drawn cut at the portal, its far half drawn again in the destination. Block entity renderers drawing into the buffer source they are given are cut for you; for the rest:

- `isProjected(ship)` / `realPose(ship)`: while the ship is drawn in another world (its far half, or seen through a portal), `renderPose()` is the pose there; `realPose` is the one it really has.
- `isDrawn(blockEntity)`: whether to draw a part that should show whole or not at all; `isShipDrawn(ship)`: whether anything of the ship can be seen in this draw.
- `clipped(blockEntity, poseStack, source)`: a buffer source cut the same way, for drawing outside the one you were given.
- `clipPlanes(blockEntity, poseStack)`: the planes to cut at, for a part drawn with your own shader.

Look up anything on the ship in `blockEntity.getLevel()`, never `Minecraft.getInstance().level`: during these draws that is the other world.

**`IPPortalRenderAPI`** (client): for mods with their own world renderers. A view through a portal runs the far world's whole level rendering again, from a camera behind the far portal, so your hooks run once per view; what breaks is state worked out once per frame from the player's camera or world. `PortalViewEvent.Begin` and `End` come around each view (nested ones inside their outer view): set your per-view state up and restore it there. `currentView()` gives the view being drawn (the portal, depth, world, camera position, clip plane, whether it is mirrored, and its cut: how far the far world is drawn), or null in the player's own view. `drawRange(portal)` and `visibility(portal)` say how far away a portal shows its far side and how much of it is drawn now (it fades out over the last quarter of the range), so a mod drawing the far side itself beyond that range can cross-fade with no gap.

**`IPShipCrossingAPI`**: hooks around a ship's move through a portal, for mods with state on ships. A move loads a new copy of the ship (same UUID, new block entities, maybe another plot), so only what block entities save crosses:

```java
IPShipCrossingAPI.addListener(new IPShipCrossingAPI.Listener() {
    public void beforeMove(IPShipCrossingAPI.ShipMove move) { /* save what must travel */ }
    public void afterMoved(IPShipCrossingAPI.GroupMoved moved) { /* fix links: moved.shifts(), moved.stayed() */ }
    public void moveFailed(IPShipCrossingAPI.ShipMove move, ServerSubLevel restored, BlockPos shift) { /* undo beforeMove */ }
});
```

`move.mapPoint(...)` maps a world position carried with the ship to where it ends up (`mapDisplacement` and `mapDirection` for vectors; a portal of another scale resizes the ship). `afterMoved` comes once per crossing, after every tied ship has moved and taken its new size; a ship that cannot be moved at all (too tall for the destination, no free plot there) gets neither hook. Ships tied by Sable's `getConnectionDependencies` or by a joint cross together; override `tieReach` if your ties hold ships further apart than their own size. Free physics objects (`BoxPhysicsObject` and the like) never cross; the Javadoc says how to carry one yourself.

**`ShipPortalCheckEvent`** (NeoForge bus): decide whether a ship may use a portal, each tick it is near one that our own rules let it use (it is not asked about a portal that already ignores ships, the ship's own portal, or one a player aboard is kept out of). `event.decide(ShipUse.REFUSE)` lets it rest half through but not cross; `ShipUse.IGNORE` makes the portal not exist for it. You can only make the answer stricter. Keep listeners cheap.

**`IPPortalViewersAPI`** (server): send your own packet about a block to everyone who sees it, players watching through a portal from another dimension included. `PacketDistributor.sendToPlayersTrackingChunk` misses those:

```java
IPPortalViewersAPI.send(level, blockPos, new MyPayload(...));
```

They get it tagged with the block's dimension: in the client handler, look the block up in `Minecraft.getInstance().level`, not `context.player().level()`. `playersSeeing(level, pos)` and `sendTo(player, level, payload)` are there for mods that keep their own list of recipients.

**`IPPortalRayAPI`**: rays that follow portals into their destination, for sensors and lasers. `Level.clip` goes straight through a portal into the world behind it:

```java
IPPortalRayAPI.Trace trace = IPPortalRayAPI.clip(level, start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null);
BlockState seen = trace.level().getBlockState(trace.block().getBlockPos());
```

Hit locations are on the straight line in your own world, so distances are path lengths; the block is in `trace.level()`. A ray from the part of a ship already through a portal starts in the destination. Mirrors and portals of another scale than 1 are not followed: the ray meets what is behind them, as `Level.clip` would. If you cast your own ray already, `continueThrough(...)` takes your hit and returns null when it stands.

**`IPShipPortalsAPI`**: mount a portal of your own on a ship, so it moves with the ship and is treated as a portal built on one:

```java
String refused = IPShipPortalsAPI.mount(portal, IPShipPortalsAPI.End.NEAR, ship, plotPos,
        PortalManipulation.getPortalOrientationQuaternion(plotAxisW, plotAxisH));
IPShipPortalsAPI.addShatterListener((portal, reason) -> { /* your portal is gone */ });
```

`plotPos` and the axes are in the ship's plot (where its blocks are). `End.FAR` mounts the end the portal leads to. `mount` returns null when the portal is mounted, or the reason it couldn't be (words for a log or a player: don't branch on them). Mounting an end again where it already is does nothing, so you can mount your portals each time you check them; `mountOf` gives the ship and plot pose an end is mounted at. `unmount` and `carrierOf` do what they say; `isShipMounted` is true when either end of the portal's cluster rides a ship.

**`IPPortalSettingsAPI`**: settings of your portal, saved with it: `setShips` (a `ShipUse`: `ALLOW`, `REFUSE`: ships can rest half through but not cross, `IGNORE`: they pass as if it weren't there), `setRim` (the invisible frame of portals in open air: `AUTO`, `ALWAYS`, `NEVER`) and `setMountable(false)` (stays off ships when the blocks under it are assembled). `IPStraddleAPI.shipsUsing(portal, asExit)` lists the ships part way through it, for a mod that waits before closing a portal. Commands can set the same: `/portal set_portal_nbt {immersive_portals_revamped:{ships:"refuse"}}`.

**`IPPortalAccessAPI`**: keep entities out of portals and dimensions, for progress-gated packs and mods. Two NeoForge events (server side):

```java
NeoForge.EVENT_BUS.addListener(PortalAccessQueryEvent.class, event -> {
    if (event.target().destination() == Level.NETHER && !hasEarnedTheNether(event.entity())) {
        event.close(Component.literal("The Nether is sealed until you defeat the Warden."));
    }
});
```

`PortalAccessQueryEvent` is asked ahead (about once a second per player, for every dimension and the kinds of portal near them), so a closed portal is an empty frame to that player and they walk through it; keep listeners cheap and free of side effects. Its `PortalAccessTarget` is a dimension, or a kind of portal (destination, `portalTag`, stack side or not). `PortalCrossingEvent` is posted once at the actual crossing, with the portal; `cancel(message)` refuses (side effects are fine there, but the player has already started through and is put back once). Where several listeners refuse, the first refusal's message is shown. Call `IPPortalAccessAPI.refresh(player)` when your state changes, rather than waiting for the next poll. `PortalCreationEvent` is posted when a frame is about to light (nether portals, datapack portal generations); `cancel(message)` leaves the frame unlit. NeoForge's `EntityTravelToDimensionEvent` is posted at our crossings too, so dimension-lock mods work unchanged. A ship about to start through a portal posts `PortalCrossingEvent` (kind `SHIP_RIDER`) and NeoForge's event for each player aboard; any cancel keeps the ship on this side. A ship with nobody aboard keeps to what its crew (the players last aboard) may do: the query is asked for those online, and the last answer of the crossing events while they were aboard is remembered with the ship, so no event is posted for a player who is not crossing.

## Pipes, cables and hoppers through portals

No code needed either. A portal block (nether-style portals), a portal laid flush on a block face (a portal gun's, the portal wand's) and a dimension stack's floor and ceiling have, facing the part, every sided block capability of the block across the portal, on that block's face towards the portal: a pipe, cable or hopper next to a portal block reaches the block on the other side, whatever it moves (items, fluids, energy, your own capability). Nothing is buffered in the portal. Capabilities are invalidated when the other side changes, so a `BlockCapabilityCache` stays right. A capability you mark non-proxyable (`RegisterCapabilitiesEvent.setNonProxyable`) is not passed through.

The look comes from your block's own model: where it draws an arm towards the portal block (a pipe's arm, a hopper's spout: geometry touching that face, clear of its edges, at most half a block long), the arm is repeated on through the portal. A block without a block entity takes part only in the block tag `immersive_portals_revamped:bridges`; one in `immersive_portals_revamped:no_bridge` never connects through portal blocks. The look is drawn at portal blocks only. Not yet: portals or blocks on ships.

**`IPPortalNeighbourAPI`** (server): for parts that join the part next to them by looking it up (pipes linked pipe to pipe by block type, chains, wires), not through a capability. Where your part looks up its neighbour on a face, ask `across(level, pos, side)` too: it gives the block past the portal on that face (its level, position, its face towards you, the portal and its `PortalMap`), or null. The face is watched from then on: when the answer changes (a portal lit or broken, its far chunk loaded), both ends get a neighbour update, so rebuild as you do when a neighbour changes. `moving()` means a ship carries one end: ask again each tick.

**`IPPortalReachAPI`** (server): for things that reach a distance through anything (wireless links, receivers, range-limited networks). `distance(levelA, a, levelB, b, max)` is the shortest path from `a` to `b`, in a straight line in one level or through one portal (either way through it), when it is at most `max`. `portalsWithin(level, pos, max, to)` lists the portals near a point leading into a level, for a mod that keeps one network per dimension and needs to know which others touch it. Create's redstone links use it.

**`IPPortalLinkAPI`** (server and client): for blocks that keep the position of another block (a chain's other end, a target, a paired block) and should keep one through a portal. Keep the far block as a `PortalTarget` (the portal's UUID, the far dimension and position; `save()` and `load(tag)` for NBT) and `resolve(level, near, target)` it when needed: the far level, block, portal and the `PortalMap` from your block's frame to the far block's, or null when the portal is gone or leads elsewhere, either block no longer rides with its side of the portal, or the far block isn't loaded (it is only waiting). A block's frame is its ship's plot when it is on a Sable ship, else the world: a link holds through a portal mounted on a ship between a block on that ship and a block at the portal's other side (fixed, or on another ship), as their places stay put relative to each other however the ships fly; `between(nearLevel, near, portal, farLevel, far)` gives that map, or null when there is no lasting link (a block on a ship through a portal fixed in the world). `unfold(map, far)` gives the far block seen back through the portal, in your block's frame: keep that offset and your mod's own geometry (lengths, angles, limits) works as if the portal weren't there, when `mapsBlocks(map)` (unscaled, not turned, on the block grid). Create's chain conveyors use it.

## For modpacks: access rules

No code needed: a datapack file `data/<namespace>/immersive_portals_revamped/access/<name>.json` closes a dimension, a dimension stack's floor or ceiling, or one portal generation until a requirement holds:

```json
{
  "target": { "dimension": "minecraft:the_nether" },
  "gates": ["create", "enter"],
  "unlock": { "advancement": "minecraft:nether/obtain_blaze_rod" },
  "message": "The Nether stays sealed until you have a blaze rod."
}
```

- `target`: `{"dimension": "<id>"}`, `{"stack_side": {"dimension": "<id>", "side": "floor"|"ceiling"}}` or `{"generation": "<id>"}` (for example `imm_ptl:intrinsic_nether_portal`). A dimension rule never applies inside that dimension.
- `gates`: `enter` (crossing) and `create` (lighting a frame); both by default, a stack side has only `enter`.
- `unlock`: `{"advancement": "<id>"}`, `{"tag": "<name>"}` (`/tag <player> add <name>`), `{"flag": "<name>"}` (a world flag, the same for everyone), or `all`/`any`/`not` of those. Without it, closed for good.
- `entities`: `players` (the default; `all` for a stack side) or `all` (items, mobs and projectiles go by the player they belong to, else by world flags alone). `message`: a string or a text component. `bypass`: `creative_and_spectator` (default) or `none`.

A ship goes through only if every player seated on it or standing on it may; otherwise the portal is not there for it. A closed stack floor or ceiling is solid for whoever it is closed for, and a ship refused there is held at it.

Commands (permission 2, so quest rewards and functions can use them): `/immersive_portals_revamped access flag set|clear|list <name>`, `access rules` (loaded rules and files that failed), `access check <player>` (what is closed for them and what is missing). To open something for everyone on an event, give a custom advancement `"rewards": {"function": ...}` running `access flag set`.

## Questions

Ask in the [Discord](https://discord.gg/R6jjbqnThA) or open a [GitHub issue](../../../issues/new/choose) if your mod needs something the API doesn't have yet.
