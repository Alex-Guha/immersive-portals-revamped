# Blocks through portals

**API:** [Overview](README.md) · [Ships](ships.md) · [Rendering](rendering.md) · Blocks through portals · [Access](access.md)

Pipes, cables, links, sensors and packets that work across portals. Capabilities need no code; the rest is for parts that find each other their own way.

## Pipes, cables and hoppers (no code)

A portal block (nether-style portals), a portal laid flush on a block face (a portal gun's, the portal wand's) and a dimension stack's floor and ceiling have, facing the part, every sided block capability of the block across the portal, on that block's face towards the portal: a pipe, cable or hopper next to a portal block reaches the block on the other side, whatever it moves (items, fluids, energy, your own capability). Nothing is buffered in the portal. Capabilities are invalidated when the other side changes, so a `BlockCapabilityCache` stays right. A capability you mark non-proxyable (`RegisterCapabilitiesEvent.setNonProxyable`) is not passed through.

The look comes from your block's own model: where it draws an arm towards the portal block (a pipe's arm, a hopper's spout: geometry touching that face, clear of its edges, at most half a block long), the arm is repeated on through the portal. A block without a block entity takes part only in the block tag `immersive_portals_revamped:bridges`; one in `immersive_portals_revamped:no_bridge` never connects through portal blocks. The look is drawn at portal blocks only. Not yet: portals or blocks on ships.

## [`IPPortalNeighbourAPI`](../../src/main/java/iprevamped/api/IPPortalNeighbourAPI.java) (server)

For parts that join the part next to them by looking it up (pipes linked pipe to pipe by block type, chains, wires), not through a capability. Where your part looks up its neighbour on a face, ask `across(level, pos, side)` too: it gives the block past the portal on that face (its level, position, its face towards you, the portal and its `PortalMap`), or null. The face is watched from then on: when the answer changes (a portal lit or broken, its far chunk loaded), both ends get a neighbour update, so rebuild as you do when a neighbour changes. `moving()` means a ship carries one end: ask again each tick.

## [`IPPortalLinkAPI`](../../src/main/java/iprevamped/api/IPPortalLinkAPI.java) (server and client)

For blocks that keep the position of another block (a chain's other end, a target, a paired block) and should keep one through a portal. Keep the far block as a `PortalTarget` (the portal's UUID, the far dimension and position; `save()` and `load(tag)` for NBT) and `resolve(level, near, target)` it when needed: the far level, block, portal and the `PortalMap` from your block's frame to the far block's, or null when the portal is gone or leads elsewhere, either block no longer rides with its side of the portal, or the far block isn't loaded (it is only waiting).

A block's frame is its ship's plot when it is on a Sable ship, else the world: a link holds through a portal mounted on a ship between a block on that ship and a block at the portal's other side (fixed, or on another ship), as their places stay put relative to each other however the ships fly. `between(nearLevel, near, portal, farLevel, far)` gives that map, or null when there is no lasting link (a block on a ship through a portal fixed in the world). `unfold(map, far)` gives the far block seen back through the portal, in your block's frame: keep that offset and your mod's own geometry (lengths, angles, limits) works as if the portal weren't there, when `mapsBlocks(map)` (unscaled, not turned, on the block grid). Create's chain conveyors use it.

## [`IPPortalReachAPI`](../../src/main/java/iprevamped/api/IPPortalReachAPI.java) (server)

For things that reach a distance through anything (wireless links, receivers, range-limited networks). `distance(levelA, a, levelB, b, max)` is the shortest path from `a` to `b`, in a straight line in one level or through one portal (either way through it), when it is at most `max`. `portalsWithin(level, pos, max, to)` lists the portals near a point leading into a level, for a mod that keeps one network per dimension and needs to know which others touch it. Create's redstone links use it.

## [`IPPortalViewersAPI`](../../src/main/java/iprevamped/api/IPPortalViewersAPI.java) (server)

Send your own packet about a block to everyone who sees it, players watching through a portal from another dimension included. `PacketDistributor.sendToPlayersTrackingChunk` misses those:

```java
IPPortalViewersAPI.send(level, blockPos, new MyPayload(...));
```

They get it tagged with the block's dimension: in the client handler, look the block up in `Minecraft.getInstance().level`, not `context.player().level()`. `playersSeeing(level, pos)` and `sendTo(player, level, payload)` are there for mods that keep their own list of recipients.

## [`IPPortalRayAPI`](../../src/main/java/iprevamped/api/IPPortalRayAPI.java) (server and client)

Rays that follow portals into their destination, for sensors and lasers. `Level.clip` goes straight through a portal into the world behind it:

```java
IPPortalRayAPI.Trace trace = IPPortalRayAPI.clip(level, start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null);
BlockState seen = trace.level().getBlockState(trace.block().getBlockPos());
```

Hit locations are on the straight line in your own world, so distances are path lengths; the block is in `trace.level()`. A ray from the part of a ship already through a portal starts in the destination. Mirrors and portals of another scale than 1 are not followed: the ray meets what is behind them, as `Level.clip` would. On a client, the ray ends at a portal whose destination the client has not loaded. If you cast your own ray already, `continueThrough(...)` takes your hit and returns null when it stands.
