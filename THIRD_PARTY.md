# Third-party software

## Baritone 1.17.0 (Minecraft 1.21.11) and 1.19.0 (Minecraft 26.2)

- Project: https://github.com/cabaletta/baritone
- Authors: leijurv, Brady and contributors
- License: GNU Lesser General Public License v3.0 (see `LICENSE`, and `COPYING.GPL` for the GPL it refers to)
- Source code of the exact versions: https://github.com/cabaletta/baritone/tree/v1.17.0 and
  https://github.com/cabaletta/baritone/tree/v1.19.0

Auto Trader uses Baritone through its public API. The official, unmodified file `baritone-api-fabric-<version>.jar`
is shipped inside the Auto Trader jar at `META-INF/jars/`. It also contains `nether-pathfinder`, which Baritone itself ships.

You may replace it with your own version: Fabric Loader uses the newest compatible Baritone it finds, so putting a
newer (or modified, higher-versioned) build into your `mods` folder is enough. You can also swap the file inside the jar.
