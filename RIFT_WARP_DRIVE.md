# Rift Warp Drive

The Rift Warp Drive lets a manually driven Create train jump to the first station ahead. Attach one drive to any carriage before assembling the train. Multiple drives give the same ability as one.

## Build and fuel

Start a sequenced assembly with a Quantum Casing. Deploy a Quantum Mechanism, a Precision Mechanism and an Amethyst Shard in that order, then press the result. Run the sequence twice. This keeps the Rift Remote recipe. Saved remote items and unfinished remotes have registry aliases for the new block item and its assembly component.

Fill mounted fluid tanks on any carriage with Telejuice. The server adds up the available fluid across the train. A successful jump draws **250 mB per carriage** by default, so a four-carriage train needs one bucket. Change `telejuicePerCarriage` in the server config `createteleporters-rift.toml` to adjust the price. Failed and cancelled attempts leave the fuel onboard.

## Drive

1. Take the controls from a seat and accelerate to maximum manual speed with full throttle.
2. Steer through junctions as usual. At top speed, the HUD shows the first station facing your direction. A sparkling purple speed bar and a key prompt indicate that you can request a warp.
3. Press **G** once. You can rebind **Warp Train** in Controls. Keep your speed and steering steady while the destination loads and the rift opens. Slowing down fades the glow and cancels a pending jump.
4. Both tears open together. The leading wheel lands 24 blocks before the station. The train emerges one row of blocks at a time, starting at the end facing the direction of travel. Create handles braking and docking. Release acceleration before pressing it again to depart.

The whole train and its passengers move together when the warp succeeds. The exit stays open until the last row clears it. On longer trains the tear sweeps back along the track to finish the reveal during braking.

## Live rift views

With Immersive Portals installed, the entrance shows the track at the destination and the exit looks back at the departure point. On routes with enough room, the view opens one second before the jump. Keep the throttle up through the preview. Short hops keep the original timing.

The views are temporary. You cannot walk through them or interact with blocks on the other side. The drive rechecks the route and charges fuel only when it moves the train. The purple star field covers the opening while the destination loads, when a live view is unavailable, and when the exit sweeps along a long train.

Live train views default to on. To keep the star field and original timing, set `immersiveRiftViews = false` in the server config `createteleporters-rift.toml`. This setting is independent of the quantum portal compatibility setting.

## When the drive waits

- The route follows your steering, including when driving in reverse. It has no distance cap. A portal track, a one-way signal against you or a dead end ends the search.
- The first station remains the destination even when it is busy. Another train's reservation, an assembling station, an occupied landing or too little approach distance prevents a jump.
- Traffic and red signals can be skipped along the intervening track. The whole train must fit at the exit and throughout the braking section. The server checks signal blocks, train positions, carriage geometry, seat headroom and solid obstructions.
- Destination chunks load briefly on demand. The server checks the route, seats and fuel again before moving the train. If loading times out or the route changes, try again once the prompt returns.

The tears are temporary visual effects. They leave no permanent portal connection. The drive works within a dimension and does not run automatically on schedules.
