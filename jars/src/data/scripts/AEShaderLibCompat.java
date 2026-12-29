package data.scripts;

import org.dark.shaders.light.LightData;
import org.dark.shaders.util.ShaderLib;

public class AEShaderLibCompat {

    public static void init() {
        ShaderLib.init();
        LightData.readLightDataCSV("data/lights/arsenalexp_light_data.csv");
    }
}
