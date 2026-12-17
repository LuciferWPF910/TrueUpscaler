package bighatstudios.trueupscaler;

import net.minecraft.client.Minecraft;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Everything that involves OptiFine, by reflection, so the mod works without it.
 * A field that is missing (another OptiFine version) counts as "off".
 *
 * The only setting changed is Fast Render, and only when the player switches
 * upscaling on: it turns framebuffers off, which upscaling is built on.
 */
final class OptiFineCompat {

    private static final Field FAST_RENDER  = settingsField("ofFastRender");
    private static final Field ANTIALIASING = settingsField("ofAaLevel");
    private static final Field PACK_LOADED  = shadersField("shaderPackLoaded");
    private static final Field RENDER_MUL   = shadersField("configRenderResMul");

    private static final Method UPDATE_BUFFERS = configMethod("updateFramebufferSize");

    private OptiFineCompat() {}

    /** Why OptiFine has switched framebuffers off, or null if it has not. */
    static String framebufferBlocker() {
        try {
            Object settings = Minecraft.getMinecraft().gameSettings;
            if (isFastRenderOn()) {
                return UpscalerSettings.isEnabled() ? "Turn off OptiFine Fast Render (Video Settings > Performance) to use this."
                        : "OptiFine Fast Render is on. Turn upscaling on instead of testing, and it is switched off for you.";
            }
            if (ANTIALIASING != null && ANTIALIASING.getInt(settings) > 0) {
                return "Turn off OptiFine Antialiasing (Video Settings > Quality) to use this.";
            }
        } catch (IllegalAccessException | RuntimeException e) {
            return null;
        }
        return null;
    }

    static boolean isFastRenderOn() {
        try {
            return FAST_RENDER != null && FAST_RENDER.getBoolean(Minecraft.getMinecraft().gameSettings);
        } catch (IllegalAccessException | RuntimeException e) {
            return false;
        }
    }

    /** Does what OptiFine's own button does: change it, then rebuild the framebuffers. */
    static void switchOffFastRender() {
        if (!isFastRenderOn() || UPDATE_BUFFERS == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        try {
            FAST_RENDER.setBoolean(mc.gameSettings, false);
            UPDATE_BUFFERS.invoke(null);
            mc.gameSettings.saveOptions();
            TrueUpscaler.LOG.info("OptiFine Fast Render switched off, as it cannot run with upscaling");
        } catch (ReflectiveOperationException | RuntimeException e) {
            TrueUpscaler.LOG.error("OptiFine Fast Render could not be switched off", e);
        }
    }

    static boolean shaderPackLoaded() {
        try {
            return PACK_LOADED != null && PACK_LOADED.getBoolean(null);
        } catch (IllegalAccessException | RuntimeException e) {
            return false;
        }
    }

    /** A note if OptiFine's own shader render scale is changing the picture too, else null. */
    static String qualityWarning() {
        try {
            if (RENDER_MUL == null || !shaderPackLoaded()) return null;
            float mul = RENDER_MUL.getFloat(null);
            if (Math.abs(mul - 1.0F) < 0.01F) return null;
            String quality = "OptiFine shader Render Quality is " + Math.round(mul * 100.0F) / 100.0F + "x";
            return UpscalerSettings.isEnabled() ? quality + " and stacks with this. Set it to 1x."
                    : quality + ", so the world is already not at full size even with this off.";
        } catch (IllegalAccessException | RuntimeException e) {
            return null;
        }
    }

    private static Field settingsField(String name) {
        try {
            return net.minecraft.client.settings.GameSettings.class.getField(name);
        } catch (NoSuchFieldException | RuntimeException e) {
            return null;
        }
    }

    /** OptiFine's Config class has no package. */
    private static Method configMethod(String name) {
        try {
            Method m = Class.forName("Config", false, OptiFineCompat.class.getClassLoader()).getDeclaredMethod(name);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return null;
        }
    }

    private static Field shadersField(String name) {
        for (String cls : new String[]{"net.optifine.shaders.Shaders", "shadersmod.client.Shaders"}) {
            try {
                Field f = Class.forName(cls, false, OptiFineCompat.class.getClassLoader()).getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
            }
        }
        return null;
    }
}
