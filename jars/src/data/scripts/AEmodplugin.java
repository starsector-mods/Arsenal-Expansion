package data.scripts;

import com.fs.starfarer.api.BaseModPlugin;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.PluginPick;
import com.fs.starfarer.api.campaign.CampaignPlugin;
import com.fs.starfarer.api.combat.MissileAIPlugin;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import data.scripts.ai.PulseRocketAI;
import data.scripts.ai.WillowAi;

public class AEmodplugin extends BaseModPlugin {

    public static final String willow_ID = "ae_willow_pdm";
    public static final String PULSE_ROCKET_ID = "ae_pulse_rocket";

    @Override
    public PluginPick<MissileAIPlugin> pickMissileAI(MissileAPI missile, ShipAPI launchingShip) {
        if (willow_ID.equals(missile.getProjectileSpecId())) {
            return new PluginPick<MissileAIPlugin>(new WillowAi(missile, launchingShip), CampaignPlugin.PickPriority.MOD_SPECIFIC);
        }
        if (PULSE_ROCKET_ID.equals(missile.getProjectileSpecId())) {
            return new PluginPick<MissileAIPlugin>(new PulseRocketAI(missile, launchingShip), CampaignPlugin.PickPriority.MOD_SPECIFIC);
        }
        return null;
    }

    @Override
    public void onApplicationLoad() {
        if (Global.getSettings().getModManager().isModEnabled("shaderLib")) {
            AEShaderLibCompat.init();
        }
    }
}
