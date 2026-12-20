# API for addon developers

**API:** Overview · [Ships](ships.md) · [Rendering](rendering.md) · [Blocks through portals](blocks-through-portals.md) · [Access](access.md)

Everything another mod may call is in the package [`iprevamped.api`](../../src/main/java/iprevamped/api/). It stays compatible between releases; anything outside it may change in any release. These pages give a short entry and an example per class; the Javadoc of each class has the details (each class name links to its source).

**The API is in beta with 3.0.** Until 3.0 is out of beta (releases named `3.x.y-beta`), names in the package may still change between beta releases; we avoid it where we can, and the [changelog](../../changelog/) says when one does. From the first release without `-beta`, the promise above holds.

## I want to…

| | Page |
|---|---|
| Find where a point of a ship is when part of it is through a portal | [Ships](ships.md#ipstraddleapi-server-and-client) |
| Keep my mod's state on a ship when it crosses a portal | [Ships](ships.md#ipshipcrossingapi-server) |
| Decide which ships may use a portal, or set my portal's ship settings | [Ships](ships.md#shipportalcheckevent-server) |
| Mount a portal of my own on a ship | [Ships](ships.md#ipshipportalsapi-server-and-client) |
| Draw my block entities right on a ship cut by a portal | [Rendering](rendering.md#ipstraddlerenderapi-client) |
| Keep my own world renderer working in views through portals | [Rendering](rendering.md#ipportalrenderapi-client) |
| Connect pipes, cables or hoppers through portals | [Blocks through portals](blocks-through-portals.md#pipes-cables-and-hoppers-no-code) |
| Join my parts to their neighbours, or link blocks, across a portal | [Blocks through portals](blocks-through-portals.md#ipportalneighbourapi-server) |
| Reach a distance through portals (wireless links, networks) | [Blocks through portals](blocks-through-portals.md#ipportalreachapi-server) |
| Send block packets to players watching through a portal | [Blocks through portals](blocks-through-portals.md#ipportalviewersapi-server) |
| Cast rays that follow portals (sensors, lasers) | [Blocks through portals](blocks-through-portals.md#ipportalrayapi-server-and-client) |
| Add portals too big to be entities (thousands of blocks wide) | [Overview](#ipglobalportalsapi-huge-portals) |
| Keep players out of portals or dimensions until they earn them | [Access](access.md) (a mod) or [Access: for modpacks](access.md#for-modpacks-access-rules) (a datapack, no code) |

## Setup

Depend on our jar at compile time only, and on Sable for the ship parts:

```groovy
repositories {
    maven { url "https://cursemaven.com"; content { includeGroup "curse.maven" } }
    maven { url "https://api.modrinth.com/maven"; content { includeGroup "maven.modrinth" } }
}
dependencies {
    compileOnly "curse.maven:immersive-portals-revamped-1735987:10297547" // 3.0.0-beta
    compileOnly "maven.modrinth:sable:fg9dTRz9"                           // Sable 2.0.6
}
```

The last part of our coordinate is a CurseForge file id: the number at the end of the file's page on [CurseForge](https://www.curseforge.com/minecraft/mc-mods/immersive-portals-aeronautics/files) (10297547 is 3.0.0-beta). Our Modrinth project is not approved yet, so take our jar from CurseForge for now. To run your mod with ours in your development client, add the same coordinate to your runs too (the NeoForge MDK's `localRuntime`, or `runtimeOnly`); ships also need Sable and a mod that builds them, such as Create Aeronautics.

Our mod runs without Sable, and so does the API: a call that takes no Sable type (`IPShipCrossingAPI.addListener`, `IPShipPortalsAPI.carrierOf`, `IPStraddleRenderAPI.isDrawn(BlockEntity)`, the access and ray APIs) answers as for a world with no ships, so you need no Sable check of your own around those. Keep Sable's own types out of any class of yours that loads without it: an `IPShipCrossingAPI.Listener` names `ServerSubLevel`, so implement it in a class loaded only with Sable.

Declare us as optional in `neoforge.mods.toml` (mod id `immersive_portals_revamped` since 3.0; up to 2.x it was `ip_aeronautics`, which has no API):

```toml
[[dependencies.yourmod]]
modId = "immersive_portals_revamped"
type = "optional"
versionRange = "[3.0.0-beta,)"
```

Touch our classes only from a class of your own that is loaded when `ModList.get().isLoaded("immersive_portals_revamped")`. For anything added after your lower bound, check `IPRevampedAPI.version()`.

## Versions

[`IPRevampedAPI`](../../src/main/java/iprevamped/api/IPRevampedAPI.java)`.version()` goes up by one whenever something is added to the API; the first release with each version:

| `version()` | First release | What it added |
|---|---|---|
| 1 | 3.0.0-beta | Everything on these pages |

`IPRevampedAPI` also says whether straddling and ship-mounted portals are on (`isStraddlingOn(server)`, `areShipPortalsOn(server)`; server side).

## Sides

Each entry's heading says where it may be called: server, client, or both. "Server" means the logical server's thread (an integrated server included); "client" means the render or client thread. An API called on the wrong side either throws or changes nothing that lasts, as its Javadoc says.

## `PortalMap`: positions through a portal

[`PortalMap`](../../src/main/java/iprevamped/api/PortalMap.java) (server and client) is a map through a portal, scale included, and most of the API hands you one: `mapPoint`, `mapDisplacement` for differences and velocities, `mapDirection` for normals and axes, `mapPose`, `unmap...`, `inverse`, `then`. Displacements are scaled and directions are not: mixing them up shows only at a portal of another scale. `PortalMap.of(portal)` gives a portal's map (it throws for a mirror: a reflection is no turn), `PortalMap.of(origin, dest, rotation, scale)` rebuilds a saved one.

## `IPGlobalPortalsAPI`: huge portals

[`IPGlobalPortalsAPI`](../../src/main/java/iprevamped/api/IPGlobalPortalsAPI.java) (server; `portals` and `isGlobal` on both sides) adds global portals: not entities, but kept per dimension and saved with it, sent to every player there and found by their nearest point. An entity portal reaches only the players near its centre, so use one of these for a portal thousands of blocks wide. Crossing, ships, rims, animation drivers and drawing past the render distance work as with entity portals. Make the portal as usual (a rectangle), then `add(portal)` instead of spawning it; `update(portal)` after changing it with its setters, `remove(portal)` to take it away. Each costs a little every frame and in every entity's collision, so keep to tens per dimension: add them near the players who need them.

## Questions

Ask in the [Discord](https://discord.gg/R6jjbqnThA) or open a [GitHub issue](https://github.com/Alex-Guha/immersive-portals-revamped/issues/new/choose) if your mod needs something the API doesn't have yet. Building, testing and pull requests are in [CONTRIBUTING.md](../../CONTRIBUTING.md).
