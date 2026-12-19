# 1.2.0-beta.1

**Beta** — new Hyper Drive and Hyperspace dimensions. Back up your world before trying it.
Requires Create: Cosmonautics **26.08.307** or newer.

## New
- **Hyper Drive** (beta): jump the whole ship into **Hyperspace** (1 block = 100 blocks) and back.
  - Control panel (FE, charge, cooldown, destination, JUMP button); sneak + right-click or redstone also jump.
  - Gate opening in front of the ship, rising charge sound, countdown, camera shake, jump flash and shockwaves.
  - Hyperspace HUD with real-space coordinates and effective speed.
  - Exits are lifted out of terrain automatically; barely moving lands you exactly where you started.
- **Deep Hyperspace** (from Cosmonautics' Deep Space, 1 block = 100 km by default):
  - Planet navigator (direction, distance, region of influence) and "exit now → orbit around X".
  - Dropping out places the ship in a safe circular orbit around that body, or back on its old orbit.
  - Cosmonautics Hologram Table works inside Deep Hyperspace.
- **Creative Drive** + **Creative Memory Card**: creative-only, free, instant warp to any coordinate.

## Fixes
- Seated players are no longer dismounted by a warp (#4). Toggle: `reseatRiders`.

## Changes
- The Warp Drive can no longer warp into or out of Hyperspace by default (`warpDriveInHyperspace`).

## Known issues
- Toolgun welds / Drive-By-Wire links are lost on any Sable relocation (upstream, not cosmowarp).
- Cosmonautics silences all sound between y=1000 and y=2000 (its vacuum effect); Deep Space is silent by design.
