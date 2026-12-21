# Play together on a server

For Townsfolk CE 2.0.1, use **Minecraft Java 1.21.1**, **NeoForge 21.1.268** and **Java 21**. Put `townsfolk-ce-2.0.1-mc1.21.1-neoforge.jar` in `mods/` on the server and on every joining client. Use the same build throughout, including when opening a single-player world to LAN.

The network protocol is `26-town-life`. When upgrading from 2.0.0, update the server and all clients together.

## Prepare a world

1. Stop the server. Back up the world, mods and configuration as one set. For an existing installation, read [migration](../migration/2.0.0.md) before the first launch.
2. Check that the server launches through NeoForge. Follow the [client installation steps](installation.md) for each player. Compare the versions of any [optional integrations](../reference/compatibility.md) and their required dependencies.
3. Review the host's [configuration](configuration.md). A new dedicated server can generate the file using a temporary world. Decide whether to convert villagers and structures before starting the main world. For LAN play, the player who opens the world hosts the simulation.
4. Join with two players. Open a **Village Ledger** near the same town hall on each client. Compare the village name and population. Use the [first village guide](first-village.md) if you need a test settlement.

## Who can do what?

| Action | Required access |
| --- | --- |
| Read the ledger | A player with a ledger near the village |
| Set policies, change tax, assign guards or save a route | Charter holder or player in Creative mode, inside the town with the ledger |
| Edit building zones | Charter holder, Creative player or operator of level 2 or above, near the village |
| Use town debug tools | Charter holder, Creative player or permission level 1 or above |
| Change the shared calendar | Permission level 2 or above, or the server console |

An operator playing in Survival still needs the charter to govern. Creative grants management while active. It leaves the current owner's charter and personal retinue in place.

## Change the charter holder

The current holder sneaks and right-clicks the Mayor, then chooses to give up the charter. **This releases the holder's personal guards from service.** The next player must claim the now free town through the Mayor. Survival requires 35 trust points with that Mayor. Creative can claim immediately. Stay within eight blocks while confirming.

## Coordinate changes

- [Shared patrol routes](../gameplay/security/guards.md) affect every guard assigned to them. Agree on one editor at a time. If another player saved a newer revision, reopen the saved route and review it before making further changes.
- Map layers and in-world patrol displays are personal viewing choices. Ask other players to enable their own display when comparing guard behaviour.
- The [calendar](../reference/commands.md) is shared by all villages and dimensions. Coordinate date changes with the other players.

[Connection problems or missing controls](../troubleshooting/README.md)

[Documentation](../README.md) · [Русский](multiplayer.ru.md)
