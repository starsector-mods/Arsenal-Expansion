package data.scripts;

import org.dark.shaders.distortion.DistortionShader;
import org.dark.shaders.distortion.RippleDistortion;
import org.dark.shaders.light.LightData;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.util.vector.Vector2f;

public class AEShaderLibCompat {

    private static final Vector2f ZERO_VEL = new Vector2f();

    public static void init() {
        ShaderLib.init();
        LightData.readLightDataCSV("data/lights/arsenalexp_light_data.csv");
    }

    public static void spawnShockwaveRipple(Vector2f loc, float size, float intensity, float lifetime, float fadeOutTime) {
        if (loc == null) {
            return;
        }
        RippleDistortion wave = new RippleDistortion(new Vector2f(loc), ZERO_VEL);
        wave.setSize(size);
        wave.setIntensity(intensity);
        wave.setFrameRate(60f / Math.max(0.1f, lifetime));
        wave.fadeInSize(Math.min(0.18f, lifetime * 0.3f));
        wave.fadeOutIntensity(Math.min(fadeOutTime, lifetime));
        wave.setLifetime(lifetime);
        DistortionShader.addDistortion(wave);
    }
}
