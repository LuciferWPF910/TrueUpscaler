package bighatstudios.trueupscaler.core;

import net.minecraftforge.fml.relauncher.IFMLLoadingPlugin;

import java.util.Map;

/**
 * Registers the one class patch. Runs after Forge has put the runtime names
 * on the game's classes (sorting index above 1000). Forge only, no Mixin.
 */
@IFMLLoadingPlugin.Name("True Upscaler")
@IFMLLoadingPlugin.MCVersion("1.12.2")
@IFMLLoadingPlugin.SortingIndex(1001)
@IFMLLoadingPlugin.TransformerExclusions("bighatstudios.trueupscaler.core.")
public class TrueUpscalerCore implements IFMLLoadingPlugin {

    @Override
    public String[] getASMTransformerClass() {
        return new String[]{"bighatstudios.trueupscaler.core.WorldRenderPatch"};
    }

    @Override
    public String getModContainerClass() {
        return null;
    }

    @Override
    public String getSetupClass() {
        return null;
    }

    @Override
    public void injectData(Map<String, Object> data) {
    }

    @Override
    public String getAccessTransformerClass() {
        return null;
    }
}
