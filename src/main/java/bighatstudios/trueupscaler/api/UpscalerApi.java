package bighatstudios.trueupscaler.api;

import bighatstudios.trueupscaler.UpscalerScreen;
import bighatstudios.trueupscaler.UpscalerSettings;
import bighatstudios.trueupscaler.WorldScaler;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;

/**
 * For other mods. Client only, render thread only.
 *
 * While the world is being drawn smaller, Minecraft.displayWidth and
 * displayHeight hold the smaller size, so that anything drawn in the world
 * lines up with it. An effect that needs the real screen (to draw something
 * at a fixed size on it, for example) should ask here instead.
 *
 * There is no way to switch upscaling on from here. That is the player's choice.
 */
public final class UpscalerApi {

    /** Goes up when something is added. Nothing is removed or changed. */
    public static final int VERSION = 1;

    private UpscalerApi() {}

    /** True if the player has upscaling switched on. */
    public static boolean isEnabled() {
        return UpscalerSettings.isEnabled();
    }

    /** True only between the start and end of a world that is being drawn smaller. */
    public static boolean isDrawingSmallWorld() {
        return WorldScaler.isActive();
    }

    /** Real screen width in pixels, at any time. */
    public static int getScreenWidth() {
        return WorldScaler.screenWidth();
    }

    /** Real screen height in pixels, at any time. */
    public static int getScreenHeight() {
        return WorldScaler.screenHeight();
    }

    /** The GUI scale and size of the real screen, at any time. */
    public static ScaledResolution getScreenResolution() {
        return WorldScaler.screenResolution();
    }

    /** The settings screen. parent is returned to when it closes, and may be null. */
    public static GuiScreen createSettingsScreen(GuiScreen parent) {
        return new UpscalerScreen(parent);
    }
}
