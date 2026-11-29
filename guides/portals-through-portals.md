# Portals through portals

A guide for anyone who wants to implement portals that pass into other portals and keep working, and send it as pull requests.
The maintainer does not plan to build this, but will review work towards it.
It is an outline: the milestones, the systems each one touches, and the problems the maintainer knows of. It is not a design to follow line by line.

Read [CONTRIBUTING.md](../CONTRIBUTING.md) first for building, testing and pull requests.
Before starting a milestone, open an issue saying how you plan to do it, so the design can be agreed before the work is done.

## What happens today

- A ship carrying portals shatters them before it goes through any portal, by straddling or by a one-step crossing (`IPStraddleSessions`, `IPShipPortalTraversalImpl`, both calling `IPShipPortalAnchors.shatterCarriedPortals`).
- A ship never straddles a portal it carries (`IPShipPortalAnchors.isCarriedBy`).
- A portal moves only by its animation driver (`PortalAnimation`, `PortalAnimationDriver`; ship-mounted portals by `IPShipPortalDriver`). Nothing teleports a portal, and a portal can't cross another one.

## Terms

- **P** is the portal that moves into another portal and **F** is its other end. **Q** is the portal that P moves into.
- **Carrier:** the ship a portal is mounted on.
- **Straddling:** a ship part way through a portal, with its far half drawn and simulated on the other side; a **straddle session** tracks one such ship (`compat.sable_straddle`).
- **Hand-off:** the moment a straddling ship is moved into the other world for good, after which the part still on the near side is the one drawn and simulated through the portal.
- **The cut:** the portal plane where a straddling object is split between the two worlds.
- **A portal's map:** where something entering it comes out, as a rigid transform (and a scale, for scaled portals). P's map and F's map are each other's inverse.
- **Piece:** a part of a portal cut off by another portal's plane and placed on that portal's far side (rule 1 below). Each piece is a portal of its own.
- **Image:** a copy of a physics body on the far side of a portal, placed with the portal's map, so that bodies on the far side collide with it. An image is **clipped** to the portal's side: only the part past the portal plane collides.

## The suggested model

1. P is cut at Q's plane. The part past the plane becomes a new piece, P2, in the world on Q's far side, placed with Q's map. If P and Q are both in the Overworld and lead to the Nether, P2 is in the Nether and so is F: P2 and its partner are a same-dimension pair.
2. F is split to match: F1 leads to the part of P in front of Q, and F2 leads to P2. F2's map is F's map followed by Q's: something entering F2 comes out where it would have come out of P, then goes through Q. The order matters.
3. P and P2 get thin collision edges along the cut, so nothing slips between the pieces at the seam.
4. Every piece is an ordinary moving portal with a continuous history. A new piece grows out of the cut line rather than appearing whole, so IP's teleports through moving portals, which compare a portal's last-tick and this-tick states, work on it unchanged.
5. Pieces can be cut again: a piece past some portal's plane is split by the same rule. This is computed one generation at a time and stopped by a single depth limit, which rendering, pieces and physics share, so no piece is drawn that can't be touched.
6. Objects collide with their own images. A contact that depends on where a moving portal is pushes back on that portal's carrier (see "Self-contact").

The hardest case follows from rules 1 and 5 together: **a portal going into its own other end.** The part of P past F comes out of P itself, so P grows a piece out of its own face. That piece's map is P's map applied twice; the next generation's, three times; and so on. Depending on the angle at which P goes in, this ends after one piece, makes a pinwheel of pieces, or does not end until the depth limit.
[optozorax](https://www.youtube.com/@optozorax_en)'s videos show what portals through portals, and portals through themselves, look like.

## Milestones

Each milestone should be playable and testable on its own. Put each behind a config option until it is solid.
Except for milestone 6, a milestone should not change anything for players who never put a portal through a portal.
Each one ends with what "done" means; the scenarios to try for it are under "Pull requests".

The order goes from still to moving, and from rendering and teleports to physics. Milestone 4 is optional. Milestone 6 can be built at any point, but milestone 7 needs it.

### 1. Carried portals survive a crossing

The carrier's portals close while it straddles a portal, go with it into the new world at the hand-off, then open again. No pieces yet: this is the smallest change players notice.

- Systems: `IPShipPortalAnchors` (the cluster's holder and its drivers), the four entities of a cluster and their links (`BreakablePortalEntity`, `PortalExtension`), `IPShipPortalBrokenLinks`, the shatter calls above, the one-step crossing (`IPShipPortalTraversalImpl`), Create parts joined through the portal (`compat.portal_pieces`, `IPCreatePortalPieces`).
- Issues:
  - The two ship-side entities have to be recreated in the new world, F has to lead there, and the cluster's links have to be rebuilt.
  - A cluster's syncs reach clients in no fixed order.
  - Something half through P when it closes needs a rule: finish its crossing or push it back out.
  - Nether portals keep the 8:1 relation between their two ends, and carrying P into the Nether changes that.
  - A Create shaft, belt or pipe through P has to break or be kept.
- Done when: a carrier crosses a portal both ways, by straddling and by a one-step crossing, and its portals open on the far side with the same pair of ends and their links, with nothing that was in them lost or duplicated.

### 2. A still portal across another still portal

A portal lit or placed across another portal's plane, with nothing moving. This is where pieces, the split of F, the seam edges and the composed maps are built and tested, without motion making every bug harder to read.

- Systems:
  - portal shapes (`PortalShape`, `SpecialFlatPortalShape`), or a clip plane on the portal itself, which may be cheaper;
  - portal rendering (`MyGameRenderer`, `PortalRenderer`, `RendererUsingStencil`, and `IPPortalChain` for the clip planes of nested views); with a shader pack, the clip planes our Sodium and Iris patches add;
  - teleports (`ServerTeleportationManager`, `ClientTeleportationManager`), portal collision (`CollisionHelper`), chunk loading around portals (`ChunkVisibility`).
- Issues:
  - IP gives a portal one destination world. A split F needs either one entity per piece or a portal with several destinations.
  - A piece is a nested view inside another view: the number of views grows with every layer.
  - Distant Horizons, Voxy and Flywheel each have their own path for drawing through portals.
- Done when: looking, walking and throwing items through P, P2, F1 and F2 all end up where a straight line through the portals would, and nothing slips through the seam.

### 3. A still portal across its own other end

P and F placed so that P crosses F's plane, with nothing moving. The part of P past F comes out of P itself, so the pieces' maps are P's map applied twice, three times and so on. This is the hardest case from "The suggested model", built while it can still be read frame by frame.

- Systems: those of milestone 2, plus the depth limit (rule 5) that rendering, pieces and physics share.
- Issues:
  - Depending on the angle, this ends after one piece, makes a pinwheel, or runs to the depth limit. All three have to work.
  - Views and pieces multiply with each generation. Set the limit's default from the frame rate and tick time at the worst angle.
  - Whatever is drawn at the last generation must also be touchable, and nothing past the limit may be either.
- Done when: all three outcomes can be built, look right through P and F, and an entity going through any piece ends up where that piece's map says.

### 4. An animated portal across a still portal (optional)

P is moved across Q by its animation driver (`PortalAnimation`, `PortalAnimationDriver`). This is milestone 2 in motion, without Sable or the physics library, so the problems of moving pieces show up apart from the problems of physics. Skipping it puts all of them in milestone 5.

- Systems: the animation driver and how a portal's motion reaches clients; IP's teleports through moving portals (`ServerTeleportationManager`, `ClientTeleportationManager`), which compare a portal's last-tick and this-tick states.
- Issues:
  - Pieces have to grow out of the cut line with a continuous history (rule 4). This milestone is where that is tested.
  - A piece growing over an entity teleports it by that piece's map (see "Entities").
  - Pieces that change shape every tick have to reach clients smoothly.
- Done when: P slides across Q at walking speed and faster without flicker, and an entity standing still, walking with it or walking against it ends up where it would have if the uncut P had swept over it.

### 5. A portal on a moving ship straddling a still portal

P is on a carrier that straddles Q. Pieces are updated every tick from the carrier's pose. For P, they replace milestone 1's closing: P stays open while its carrier straddles Q, cut at Q's plane.

- Systems:
  - straddling (`IPStraddleController`, `IPStraddleSessions`, `IPStraddleCut`, `IPMountedStraddle`, the client side in `compat.sable_straddle.client`);
  - the physics library (`natives/rapier/src/moving_portals.rs`: images of bodies through moving portals, each tied to its carrier, and the regions they are clipped to; `RapierExt` and `IPPhysicsBackend` on the Java side);
  - everything that maps through a session (`IPPortalSimilarity`): entity collision, raycasts, interaction, seats, particles, the physics staff (`IPPhysicsStaffPortals`).
- Issues:
  - An image is anchored to one carrier through one portal (`AnchorMode`). An object near F now needs an image at P and, when that image is past Q, an image of the image clipped by both planes.
  - The client sees the carrier at its render pose, behind the server, and its pieces have to follow that pose, not the server's.
  - P's far end loads chunks around the carrier's position, and that is now two positions.
- Done when: a carrier straddles Q at speed with P open the whole way; bodies and entities near F collide with what is seen through P and its pieces; and at the hand-off the pieces become P again on the far side, with nothing jumping.

### 6. Moving portals push back on their carriers

Today a contact through a moving portal moves the object, but not the carrier whose pose sets the portal's map. Here every such contact pushes back on the carrier as well (see "Self-contact"). No portal goes through another one in this milestone.

- **This changes play for the ship-mounted portals that exist today**, the one milestone that does. Give it its own config option, off by default until the maintainer decides otherwise.
- Systems: the physics library (`natives/rapier/src/moving_portals.rs`, `RapierExt`, `IPPhysicsBackend`); see "Physics tests" for which contacts may change.
- Issues:
  - Rapier's contact constraints join two bodies. A contact through a moving portal involves three: the object, the body on the far side, and the carrier.
  - Rigid contacts let one wedged block stop a ship of any size.
- Done when: a box squeezed between a ship's portal and a wall on the far side stops the ship, as it would between the ship's hull and the wall, and contacts that don't go through a moving portal stay bit-identical.

### 7. Feedback while moving

P going into F while its carrier moves, and P going into a portal on another moving ship. Here the depth limit does real work.

- Systems: those of milestones 3 and 5, with milestone 6's pushback.
- Issues:
  - A carrier in a loop through its own portal must not hand off (see "Hand-off when the map depends on the ship").
  - A body that fills a loop that is getting shorter meets itself (see "Self-contact").
  - Between two moving ships, Q's map changes every tick too, so an image through a piece depends on two carriers through two portals. `AnchorMode::BetweenCarriers` ties an image to two carriers, but through a single portal.
  - Players and mobs caught in a closing loop need their own rule (see "Self-contact").
- Done when: a carrier can push its own portal into F and pull it back out with nothing jumping at any point; the depth limit stops it before the pieces run out; and a loop closing on a body stops the carrier rather than pushing the body through itself.

## Problems to solve along the way

### Self-contact

An object in a loop shorter than itself has nowhere to go. Take two pairs A|B and C|D, laid out so that going out of B leads into C and out of D into A. Push A towards D and the loop gets shorter. An object filling it meets itself, and A has to stop.

- Self-contact should be an ordinary non-penetration contact whose two ends are the same body. Solved that way it only removes energy, so a body can't push itself along. Portals don't conserve momentum, though, so the body's momentum can change.
- Rapier never makes contacts between colliders of the same body, and its contact constraints join two bodies. A contact whose gap depends on a moving portal involves three: the object, the body on the far side (possibly the object again), and the carrier whose pose sets the map.
- Portals here push back on their carriers, which the physics today never does. That has to hold for every contact through a moving portal, not only self-contact, or cases like a box squeezed between a ship's portal and a wall on the far side behave differently from a loop.
- Rigid contacts let one wedged block stop a ship of any size. That is correct, but players may not expect it.
- Each extra generation of pieces makes the constraints stiffer, so expect jitter before the solver settles.
- Players and mobs are not physics bodies and can't stop a carrier. One caught in a closing loop needs its own rule: crush damage like a piston, or being pushed out.

### Hand-off when the map depends on the ship

A normal hand-off is invisible because the portal's map doesn't change when the ship moves. When a ship carries P and goes into F, P's map is built from the ship's own pose. Handing the ship off moves P with it, so the map changes and everything seen through P jumps: after the hand-off the map is the old one applied twice. A carrier in a loop through its own portal should not hand off; it keeps straddling for as long as it is in. When it goes so deep that its real body would leave the cut, it has to be blocked or stopped by the depth limit.

### Entities

IP moves an entity through a portal when its motion in a tick crosses the portal, relative to the portal's own motion. With pieces that are ordinary moving portals with a history (rule 4), most of this follows:

- An entity crosses whichever piece its motion reaches first and takes that piece's map, as at any portal.
- A piece growing over an entity teleports it by that piece's map. That gives the same result as the original portal sweeping over the entity on the other side of the cut, so it needs no special case.
- The seam edges (rule 3) keep entities off the cut line, where they would otherwise be teleported back and forth every tick.
- A deep piece moves an entity by its map applied many times in one step. That is correct but surprising; the depth limit caps it.

### Physics tests

The maintainer's headless tests compare the physics against stock Sable to the last digit. Contacts and bodies that have nothing to do with these portals must stay bit-identical: add new terms only to contacts that go through a moving portal, as today the portal's velocity is given (as a Rapier surface velocity) only to images seen through a moving portal.
These tests need the maintainer's private test world and scripts, so they run only in this repository, not on a fork or a pull request: the maintainer runs them on your branch before merging and tells you which results changed. Any change under `natives/` means rebuilding the physics library for all six platforms (`natives/README.md`).

### Other mods that hook our classes

Some addons hook the straddle-session and ship-portal classes this work changes: see the `hooks` check in [CONTRIBUTING.md](../CONTRIBUTING.md).

### Saves

Pieces are derived from the portals and carriers, so don't save them. A world saved mid-crossing should load with the portals whole and work out the pieces again.

## Pull requests

Send one milestone, or one part of a milestone, per pull request. For each, say which scenarios you tried. Useful ones, by milestone:

1. A carrier with a portal flying through a Nether portal at speed, both ways, by straddling and by a one-step crossing; a player and a mob standing in P while it crosses; looking through F while P crosses.
2. Looking, walking, throwing items and flying a ship through each piece and through F1 and F2; standing on the seam.
3. The three angles (one piece, a pinwheel, to the depth limit), at the highest and lowest depth limit.
4. An entity standing still, walking with P and walking against it while P slides across Q, at several speeds.
5. A carrier straddling Q at speed with a player standing in P; looking through F while it straddles; two players on a server, one on each side of Q.
6. A box between a ship's portal and a wall on the far side; a ship pressing its portal into a pile of loose blocks; the same with the option off, unchanged from before.
7. A carrier pushing its portal into F and pulling it back out; a loop closing on a block, a player and a mob.

For every milestone, try single player and a server, with and without a shader pack, and a world saved and reloaded in the middle of the scenario.
