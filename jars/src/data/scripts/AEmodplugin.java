package data.scripts;

import com.fs.starfarer.api.BaseModPlugin;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.PluginPick;
import com.fs.starfarer.api.campaign.CampaignPlugin;
import com.fs.starfarer.api.combat.MissileAIPlugin;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import data.scripts.ai.WillowAi;
import org.dark.shaders.light.LightData;
import org.dark.shaders.util.ShaderLib;

public class AEmodplugin extends BaseModPlugin {

    public static final String willow_ID = "ae_willow_pdm";

    @Override
    public PluginPick<MissileAIPlugin> pickMissileAI(MissileAPI missile, ShipAPI launchingShip) {
        if (willow_ID.equals(missile.getProjectileSpecId())) {
            return new PluginPick<MissileAIPlugin>(new WillowAi(missile, launchingShip), CampaignPlugin.PickPriority.MOD_SPECIFIC);
        }
        return null;
    }

    @Override
    public void onApplicationLoad() {
        if (Global.getSettings().getModManager().isModEnabled("shaderLib")) {
            ShaderLib.init();
            LightData.readLightDataCSV("data/lights/arsenalexp_light_data.csv");
        }
    }
}
