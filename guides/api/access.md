# Access: keeping players out of portals

**API:** [Overview](README.md) · [Ships](ships.md) · [Rendering](rendering.md) · [Blocks through portals](blocks-through-portals.md) · Access

Close dimensions and portals until a player has earned them, for progress-gated packs and mods. A modpack needs no code: [a datapack rule](#for-modpacks-access-rules) does it. A mod listens to our events.

## [`IPPortalAccessAPI`](../../src/main/java/iprevamped/api/IPPortalAccessAPI.java) (server)

Three NeoForge events, posted on the server:

```java
NeoForge.EVENT_BUS.addListener(PortalAccessQueryEvent.class, event -> {
    if (event.target().destination() == Level.NETHER && !hasEarnedTheNether(event.entity())) {
        event.close(Component.literal("The Nether is sealed until you defeat the Warden."));
    }
});
```

- [`PortalAccessQueryEvent`](../../src/main/java/iprevamped/api/PortalAccessQueryEvent.java) is asked ahead (about once a second per player, for every dimension and the kinds of portal near them), so a closed portal is an empty frame to that player and they walk through it; keep listeners cheap and free of side effects. Its [`PortalAccessTarget`](../../src/main/java/iprevamped/api/PortalAccessTarget.java) is a dimension, or a kind of portal (destination, `portalTag`, stack side or not). `PortalAccessTarget.of(portal)` throws for a portal that leads nowhere yet (`getDestDim()` null).
- [`PortalCrossingEvent`](../../src/main/java/iprevamped/api/PortalCrossingEvent.java) is posted once at the actual crossing, with the portal; `cancel(message)` refuses (side effects are fine there, but the player has already started through and is put back once).
- [`PortalCreationEvent`](../../src/main/java/iprevamped/api/PortalCreationEvent.java) is posted when a frame is about to light (nether portals, datapack portal generations); `cancel(message)` leaves the frame unlit.

Where several listeners refuse, the first refusal's message is shown. Call `IPPortalAccessAPI.refresh(player)` when your state changes, rather than waiting for the next poll. `IPPortalAccessAPI.isClosed` answers on both sides: on the server asked now, on a client what the server last sent for the local player.

NeoForge's `EntityTravelToDimensionEvent` is posted at our crossings too, so dimension-lock mods work unchanged.

Ships: a ship about to start through a portal posts `PortalCrossingEvent` (kind `SHIP_RIDER`) and NeoForge's `EntityTravelToDimensionEvent` for each player aboard; any cancel keeps the ship on this side. A ship with nobody aboard keeps to what its crew (the players last aboard) may do: the query is asked for those online, and the last answer of the crossing events while they were aboard is remembered with the ship, so no event is posted for a player who is not crossing.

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
