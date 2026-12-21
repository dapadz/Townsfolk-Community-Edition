# Install Townsfolk Community Edition 2.0.1

| Component | Version for this guide |
| --- | --- |
| Minecraft Java Edition | 1.21.1 |
| NeoForge | 21.1.268 |
| Java | 21 |
| Mod file | `townsfolk-ce-2.0.1-mc1.21.1-neoforge.jar` |

**Before opening an existing world**, stop the game or server and back up the world, `mods/` and `config/` together. Read the [migration guide](../migration/2.0.0.md) before upgrading. By default, Townsfolk can replace villagers and adapt village buildings as the world loads.

## Get the mod file

Use the CE JAR listed above. If you have the source tree, run one of these commands from the directory containing `gradlew` with JDK 21 available.

| Environment | Build command |
| --- | --- |
| macOS or Linux | `./gradlew jar` |
| Windows PowerShell | `.\gradlew.bat jar` |

Take the finished JAR from `build/libs/`. The mod ID is `townsfolk`. Keep only one version of it in this instance. Move earlier builds and any other edition with the same ID out of `mods/`.

## Install on a client

1. Set up a Minecraft 1.21.1 instance with NeoForge 21.1.268. Check its game directory in the launcher. A modpack can have a separate directory.
2. Close the game and put the JAR directly in that instance's `mods/` directory. Keep it compressed.
3. Launch the NeoForge profile. At the main menu, open **Mods** and look for **Townsfolk Community Edition**.
4. To keep vanilla villagers and structures, quit before opening the world. Follow [world conversion settings](configuration.md#world) and restart.
5. Create a test world in Creative mode. Search the inventory for **Town Hall Emblem** and **Village Ledger**. Follow [Your first village](first-village.md) to check that the simulation is running.

For a shared world, install the same JAR on the [server and each client](multiplayer.md). Check [compatibility](../reference/compatibility.md) when assembling a modpack.

[If the game fails to start](../troubleshooting/README.md)

[Documentation](../README.md) · [Русский](installation.ru.md)
