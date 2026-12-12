# ViaBedrockPeaks

ViaBedrockPeaks is the [ViaBedrock](https://github.com/ViaVersionAddons/ViaBedrock) fork used by [ViaFabricPlusPeaks](https://github.com/Peaks2000/ViaFabricPlusPeaks) to connect to Minecraft: Bedrock Edition servers.

The `main` branch carries the translator used by ViaFabricPlusPeaks 6.0.0. It targets Java Edition 26.3 and Bedrock Edition 26.60–26.63. The `peaks/1.26.40-fixes` branch is available for builds that target Bedrock Edition 26.40.
The `experiment/26.4-26.70` branch targets Java Edition 26.4 and Bedrock Edition 26.70 (protocol 2259).

The fork's crafting and creative inventory improvements incorporate ideas from [Exterminate5573/ViaBedrock PR #3](https://github.com/Exterminate5573/ViaBedrock/pull/3).




### Fabric mod (Clientside)[RECOMMENDED]

To use ViaBedrockPeaks with Fabric, download [ViaFabricPlusPeaks](https://github.com/Peaks2000/ViaFabricPlusPeaks/releases).

### Standalone proxy (Serverside / Clientside)
To use ViaBedrockPeaks with a proxy utilise ViaProxyPeaks https://github.com/Peaks2000/ViaProxyPeaks


## Features

Here is an overview of the current and planned features in ViaBedrockPeaks

- [x] Pinging
- [x] Joining
- [x] Xbox Live Auth
- [x] Chat / Commands
- [x] Chunks
- [x] Chunk caching
- [x] Block updates
- [x] Block entities
- [x] Biomes
- [x] Player spawning
- [x] Entity spawning
- [x] Entity interactions
- [x] Basic entity metadata translation
- [x] Entity attributes
- [x] Basic entity mounting
- [x] Player abilities
- [x] Movement
- [ ] Client-Authoritative Inventory
- [ ] Server-Authoritative Inventory
- [x] Basic item data translation
- [x] Basic block breaking
- [x] Basic block placing
- [x] Basic item use
- [x] Respawning and dimension switching
- [x] Form GUIs
- [x] Scoreboard
- [x] Titles
- [x] Bossbar
- [x] Player list
- [x] Command suggestions
- [x] Sounds (No mob sounds yet)
- [x] Particles
- [x] Basic resource pack conversion (Contributions are welcome)

## Optional clientside mods

Below is a list of mods which can be used in combination with ViaBedrock to enhance certain aspects, which would not be possible without client modification:

- [ViaBedrockUtility](https://github.com/Oryxel/ViaBedrockUtility): Adds support for some custom player skins and improves custom entity rendering
- [BedrockSkinUtility](https://github.com/Camotoy/BedrockSkinUtility): Adds support for some custom player skins

## Useful resources

ViaBedrock would not have been possible without the following projects:

- [ViaVersion](https://github.com/ViaVersion/ViaVersion): Provides the base for translating packets
- [CloudburstMC Protocol](https://github.com/CloudburstMC/Protocol): Documentation of the Bedrock Edition protocol
- [PMMP BedrockProtocol](https://github.com/pmmp/BedrockProtocol): Documentation of the Bedrock Edition protocol
- [Mojang Protocol Docs](https://github.com/Mojang/bedrock-protocol-docs): Documentation of the Bedrock Edition protocol
- [CloudburstMC Protocol Docs](https://github.com/CloudburstMC/protocol-docs): Documentation of the Bedrock Edition protocol
- [wiki.vg](https://minecraft.wiki/w/Minecraft_Wiki:Projects/wiki.vg_merge/Bedrock_Protocol): Documentation of the Bedrock Edition protocol
- [mcrputil](https://github.com/valaphee/mcrputil): Documentation of Bedrock Edition resource pack encryption
- [wiki.bedrock.dev](https://wiki.bedrock.dev): Documentation of various technical aspects of Bedrock Edition

Additionally ViaBedrock uses assets and data dumps from other projects: See the `Data Asset Sources.md` file for more information.

## More credits 
Inventory concepts adapted from Exterminate5573/ViaBedrock PR #3

RapiMC for original ViaBedrock https://github.com/ViaVersionAddons/ViaBedrock

Fork-specific provenance and redistributed notices are documented in THIRD_PARTY_NOTICES.md.
