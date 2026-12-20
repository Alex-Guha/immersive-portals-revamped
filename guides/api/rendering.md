# Rendering

**API:** [Overview](README.md) · [Ships](ships.md) · Rendering · [Blocks through portals](blocks-through-portals.md) · [Access](access.md)

For mods that draw: block entities on ships cut by a portal, and mods with their own world renderers seen through portals.

## [`IPStraddleRenderAPI`](../../src/main/java/iprevamped/api/IPStraddleRenderAPI.java) (client)

A ship part way through a portal is drawn cut at the portal, its far half drawn again in the destination. Block entity renderers drawing into the buffer source they are given are cut for you; for the rest:

- `isProjected(ship)` / `realPose(ship)`: while the ship is drawn in another world (its far half, or seen through a portal), `renderPose()` is the pose there; `realPose` is the one it really has.
- `isDrawn(blockEntity)`: whether to draw a part that should show whole or not at all; `isShipDrawn(ship)`: whether anything of the ship can be seen in this draw.
- `clipped(blockEntity, poseStack, source)`: a buffer source cut the same way, for drawing outside the one you were given.
- `clipPlanes(blockEntity, poseStack)`: the planes to cut at, for a part drawn with your own shader.

Look up anything on the ship in `blockEntity.getLevel()`, never `Minecraft.getInstance().level`: during these draws that is the other world.

## [`IPPortalRenderAPI`](../../src/main/java/iprevamped/api/IPPortalRenderAPI.java) (client)

For mods with their own world renderers. A view through a portal runs the far world's whole level rendering again, from a camera behind the far portal, so your hooks run once per view; what breaks is state worked out once per frame from the player's camera or world.

- [`PortalViewEvent`](../../src/main/java/iprevamped/api/PortalViewEvent.java)`.Begin` and `End` come around each view (nested ones inside their outer view): set your per-view state up and restore it there.
- `currentView()` gives the view being drawn (the portal, depth, world, camera position, clip plane, whether it is mirrored, and its cut: how far the far world is drawn), or null in the player's own view.
- `drawRange(portal)` and `visibility(portal)` say how far away a portal shows its far side and how much of it is drawn now (it fades out over the last quarter of the range), so a mod drawing the far side itself beyond that range can cross-fade with no gap. [`IPPortalSettingsAPI`](../../src/main/java/iprevamped/api/IPPortalSettingsAPI.java)`.setDrawRange` (server) gives a portal a range of its own, shorter than the player's, where your own drawing takes over.
