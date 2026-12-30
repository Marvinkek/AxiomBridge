# AxiomBridge

Shows [Axiom](https://axiom.moulberry.com/) block displays to **Bedrock** players, with their size, stretch and tilt.

Bedrock Edition has no block displays. AxiomBridge builds a Bedrock model for every display on your Paper server and
shows it to Bedrock players only. Java players and your world stay as they are.

> **Early version.** The generated models are checked on a server, but not yet confirmed in a real Bedrock client.

## Requirements

- Paper 26.3, Java 25
- [Geyser-Spigot](https://geysermc.org/) with custom content enabled, and [Floodgate](https://geysermc.org/)
- [GeyserDisplayEntity](https://github.com/GeyserExtensionists/GeyserDisplayEntity) (Geyser extension and its pack)

## Setup

1. Put `AxiomBridge.jar` into `plugins/`.
2. Put your Minecraft **client** jar of the same version at `plugins/AxiomBridge/client.jar`. Shapes and textures are
   read from it, this project ships none of Mojang's files.
3. Visit the places with your builds, so their chunks are loaded, then run `/axiombridge build`.
4. Restart the server so Geyser loads the new pack. Run `build` and restart again after you change displays.

`plugins/AxiomBridge/config.yml` has `y-offset` and `yaw-offset` for fine tuning, applied by `/axiombridge reload`.

## Limits

- Only block displays for now. Blocks without a block model (chests, signs, heads) are not shown.
- A display with a right rotation and uneven scale is approximated, Bedrock cubes cannot shear.
- Bedrock players who linked a Java account are not recognised.

## Ideas, not built

- Text displays
- An item for Bedrock players to move, rotate and scale displays

Not affiliated with Axiom, Moulberry, Mojang or GeyserMC.

## License

All rights reserved, see [LICENSE](LICENSE).
