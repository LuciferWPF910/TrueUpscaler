# True Upscaler

FSR 1 upscaling for Minecraft 1.12.2.

## Information

True Upscaler draws the world at a lower resolution and scales it back up to your screen, so your graphics card has less to do. The HUD, inventory and menus are left alone and stay sharp.

It works with or without OptiFine, and with OptiFine shader packs. It is client side only, so you can use it on any server.

It only helps if your graphics card is what is holding your FPS back. That is mostly laptops, and 4K monitors with shaders on.

Originally made for the modpack CinderRPG.

## Links

* [Discord](https://discord.gg/TPnkWRd)
* [Changelog](CHANGELOG.md)

## Installation Instructions

1. Install Minecraft Forge for 1.12.2.
2. Put the True Upscaler jar in your `mods` folder.
3. In game, go to Options > Upscaling (FSR) and turn it on. It is off by default.

## Settings

| Setting | Choices |
|---|---|
| Scale | Quality 67%, Balanced 59%, Performance 50% |
| Method | FSR 1, Basic stretch |
| FSR sharpness | Off, Low, Medium, High |

F7 turns it on and off, F6 changes the scale. Both can be changed in Controls.

## FAQ

**Will it give me more FPS?**
Use "Test it for me" in the settings. It measures your FPS with upscaling off and on, then tells you if it is worth it.

**I turned it on and my FPS stayed the same.**
Your processor is probably the limit, which is common in big modpacks. Leave it off and keep the sharper picture.

**Everything looks blurry.**
Use the Quality scale and try a higher sharpness. The lower your screen resolution, the more you will notice it. If you use shaders, make sure Render Quality is at 1x in the shader options.

**It turned off Fast Render.**
OptiFine's Fast Render can't run together with upscaling, so it is switched off when you turn upscaling on. Antialiasing has to be off too, but you need to do that one yourself.

**Why are name tags and health bars softer?**
They are drawn as part of the world, so they get scaled with it.

**Does it work with portal or mirror mods?**
The view inside the portal or mirror isn't scaled, the rest of the world is.

## Reporting Issues

Please include:

* True Upscaler version
* Forge and OptiFine versions
* Shader pack, if you use one
* Your graphics card and screen resolution
* `latest.log` from the `logs` folder

## Developing Addons

While the world is being drawn, `Minecraft.displayWidth` and `displayHeight` hold the smaller size. Most effects want that. If yours needs the real screen size, use `bighatstudios.trueupscaler.api.UpscalerApi`.

## Custom Builds

Custom builds are not supported, so please test with an official jar before reporting a problem.

1. Clone this repository.
2. Open a command window in the folder and run `gradlew build`. You need Java 8.
3. The jar will be in `build/libs`.

## Credits

Made by BigCat Luci aka Lucifer_WPF (BigHat Studios).

The shaders are adapted from AMD FidelityFX Super Resolution 1, which is under the MIT licence. See [LICENSE-FSR.txt](src/main/resources/LICENSE-FSR.txt).

Not affiliated with AMD, Mojang or Microsoft.
