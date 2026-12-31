# Table Bots

Tiny robots battle around your real room. An Android AR app (Kotlin, ARCore).

1. Pick a 1, 2 or 3 metre battlefield and put it on the floor or a table top.
2. Walk around it. The phone scans the room into 5 cm squares: tables and sofas become cliffs, bottles and other small things become grassy hills. Tap clear glass to add a hill by hand, because depth cameras cannot see through-glass shapes reliably.
3. Toy-brick forts land on the flat spots, floor and table alike, and two teams of three robots take turns: rocket, bouncy bomb, robot sheep, meteor shower, magnet, laser, party bomb, mega punch. Explosions break forts and dig holes in hills, but never in the real floor or table.
4. Play the computer, a friend, or team up against one giant boss robot. You can name every robot.
5. Every boss you beat gives 10 coins, and the next boss has 500 more HP. Spend coins in the shop on new powers (repair, shield, freeze ray, teleport) and extra uses.
6. Tap **Be the robot** to play in first person inside the scanned world, sitting down if you like. Swipe or turn the phone to look, hold Fire for more power.
7. Hold the phone upright or sideways. Turn it in the menu, or tap **Turn** during a battle.
8. No room to scan? Pick **Random land** on the home page to play in a made-up world, with no camera needed.

**Install:** Releases → `latest` → `tablebots-latest.apk` (needs an ARCore phone).

## Code

| Path | What |
|---|---|
| `core/.../Terrain.kt` | Scan → ground heights, hills, brick forts |
| `core/.../Game.kt` | Turns, physics, weapons, computer player |
| `core/.../Scene.kt`, `Sfx.kt` | 3D shapes and sounds, made from code |
| `app/.../ArRenderer.kt` | ARCore camera, depth, anchor, drawing |
| `app/.../Hud.kt` | Menu, sticks, name tags |

`CORE_ONLY=1 ./gradlew :core:test` tests the game without an Android SDK. `./gradlew :app:assembleRelease` builds the APK.

Signing uses GitHub Actions secrets (`SIGNING_KEYSTORE_B64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`). Without them each build has a throwaway key, so uninstall the old build first.

`docs/table-bots-commercial.mp4` is the commercial. Its battles are recorded from the real game by `Film.kt` (set `FILM_OUT`) in a pretend living room, then drawn by `tools/film`.
