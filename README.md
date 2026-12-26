![](/screenshots/1.png)

# observable -- see what's lagging your server

This is a spiritual successor to [LagGoggles](https://www.curseforge.com/minecraft/mc-mods/laggoggles) for Minecraft 1.16 - 26.1 (and hopefully later versions). Licensed under MPLv2.

See [CurseForge](https://www.curseforge.com/minecraft/mc-mods/observable) for download links.

## Contribution policy (or: how I'm willing to incorporate AI usage)

I did start using LLMs for 26.1 onwards, frankly because I think they're better than me at following the constant changes in the ecosystem, especially given that I do not have time to prioritize working on this mod over my day job and other responsibilities, but there's a couple of rules I follow that I also mandate other people follow when wanting to contribute to the project:

1. Read, understand, and genuinely think critically about all the code your agent writes. Even though they are quite good at getting things right most of the time, I've still seen several occasions where they cut corners or screw things up subtly. For example, at one point it removed all the vertex buffer building code from the overlay renderer and instead just rendered each block one at a time, which would be unnoticeable in local testing but would destroy performance on larger servers with many entities. (And yes, the correct solution for problems like this is comprehensive automated testing, but man, I just don't have the energy to set that up.)
2. Everything that's not code, including PR messages/comments/README, must still be written by hand. Honestly, this is mainly just a matter of taste and respect for me, 'cause these things are meant for other humans to read, and if you can't even be arsed to write it yourself, then it's hard for me to care about whatever you're contributing. Also, I find this to be a good way to temper the vibes a little bit.

## Development notes

Forge 1.18:

- Forge's class loader changes more-or-less require all dependencies to be modules, and some of my dependencies (particularly `kotlin-imgui`) only have non-module builds. While I have patched in my own classloader (which you can enable by setting the environment variable `O_PATCH_LOADER=true`) to have at least partial functionality in a development environment, some things will still have classloader conflicts. In my opinion, you're better off building it into a jar (which will shade all dependencies into the same module) and running it outside the IDE.

Fabric 1.17:

- To run the mod in a development environment, you currently need to set the environment variable `DEV_ENV=1`.

## Credits

- Lucko's [spark-mappings](https://github.com/lucko/spark-mappings) for the deobfuscation mappings I use in the sampler
