package bighatstudios.trueupscaler;

import net.minecraftforge.common.config.Configuration;

import java.io.File;

/**
 * The player's choices, kept in config/trueupscaler.cfg. The setters save and
 * pass the change on to WorldScaler.
 */
public final class UpscalerSettings {

    /** Share of the screen's width and height that the world is drawn at. */
    public enum Scale {
        QUALITY("Quality", 0.67F),
        BALANCED("Balanced", 0.59F),
        PERFORMANCE("Performance", 0.50F);

        final String label;
        final float  factor;

        Scale(String label, float factor) {
            this.label  = label;
            this.factor = factor;
        }
    }

    /** 0.2 stops is AMD's suggested strength, higher stops are softer. */
    public enum Sharpness {
        OFF("Off", 0.0F),
        LOW("Low", 0.35F),
        MEDIUM("Medium", 0.57F),
        HIGH("High", 0.87F);

        final String label;
        final float  strength;

        Sharpness(String label, float strength) {
            this.label    = label;
            this.strength = strength;
        }
    }

    private static final String CATEGORY = "upscaling";

    private static Configuration config;

    private static boolean   enabled;
    private static Scale     scale     = Scale.QUALITY;
    private static boolean   fsr       = true;
    private static Sharpness sharpness = Sharpness.MEDIUM;

    private UpscalerSettings() {}

    static void load(File file) {
        try {
            config = new Configuration(file);
            enabled   = config.get(CATEGORY, "enabled", false).getBoolean();
            scale     = read(Scale.class, "scale", Scale.QUALITY);
            fsr       = config.get(CATEGORY, "fsr", true).getBoolean();
            sharpness = read(Sharpness.class, "sharpness", Sharpness.MEDIUM);
            if (config.hasChanged()) config.save();
        } catch (RuntimeException e) {
            TrueUpscaler.LOG.error("Reading the settings failed, using the defaults", e);
        }
    }

    public static boolean isEnabled()       { return enabled; }
    public static Scale getScale()          { return scale; }
    public static boolean isFsr()           { return fsr; }
    public static Sharpness getSharpness()  { return sharpness; }

    public static void setEnabled(boolean on) {
        enabled = on;
        if (on) OptiFineCompat.switchOffFastRender();
        changed();
    }

    public static void nextScale() {
        scale = next(Scale.values(), scale);
        changed();
    }

    public static void toggleFsr() {
        fsr = !fsr;
        changed();
    }

    public static void nextSharpness() {
        sharpness = next(Sharpness.values(), sharpness);
        changed();
    }

    private static void changed() {
        WorldScaler.settingsChanged();
        if (config == null) return;
        try {
            config.get(CATEGORY, "enabled", false).set(enabled);
            config.get(CATEGORY, "scale", Scale.QUALITY.name()).set(scale.name());
            config.get(CATEGORY, "fsr", true).set(fsr);
            config.get(CATEGORY, "sharpness", Sharpness.MEDIUM.name()).set(sharpness.name());
            config.save();
        } catch (RuntimeException e) {
            TrueUpscaler.LOG.error("Saving the settings failed", e);
        }
    }

    private static <T extends Enum<T>> T next(T[] all, T now) {
        return all[(now.ordinal() + 1) % all.length];
    }

    private static <T extends Enum<T>> T read(Class<T> type, String key, T fallback) {
        String value = config.get(CATEGORY, key, fallback.name()).getString();
        for (T option : type.getEnumConstants()) {
            if (option.name().equalsIgnoreCase(value)) return option;
        }
        return fallback;
    }
}
