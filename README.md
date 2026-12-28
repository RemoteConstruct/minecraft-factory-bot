# Minecraft factory bot

A bot for Minecraft 1.21.1 (NeoForge) that plays by what it can see: it gathers, crafts, fights, eats, and builds Create machines from a plan. It never looks through walls.

- `bot/src/core` the bot's thinking, without any Minecraft code
- `bot/src/game` the client mod that is its eyes and hands
- `bot/src/test` a small simulated world and its tests
- `bench` the same bot as a server player, without a screen, so a test world runs many times faster than real time

## Test runs

Actions, *Test runs*, *Run workflow*. Each seed gets its own machine. The Minecraft server comes from NeoForge's installer and the mods from Modrinth. Neither is stored in this repository. Starting a run means you accept the [Minecraft EULA](https://aka.ms/MinecraftEULA).
