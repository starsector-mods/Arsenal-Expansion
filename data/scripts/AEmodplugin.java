// there used to be a disclaimer here that I was bad at mod plugins but actually I'm okay at them now
package data.scripts;

import com.fs.starfarer.api.BaseModPlugin;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.PluginPick;
import com.fs.starfarer.api.campaign.CampaignPlugin;
import com.fs.starfarer.api.combat.MissileAIPlugin;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import data.scripts.ai.WillowAi;
import data.scripts.world.AEGen;
import data.scripts.plugins.AECampaignPluginImpl;
import data.scripts.world.systems.RelminthFleetManager;
import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import org.apache.log4j.Level;
import org.dark.shaders.light.LightData;
import org.dark.shaders.util.ShaderLib;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

import static com.fs.starfarer.api.Global.getSector;

public class AEmodplugin extends BaseModPlugin {

    private static final String AE_SETTINGS = "ae_settings.ini";

    public static final String willow_ID = "willow_pdm";

    public static final boolean isExerelin;

    // check for Nexerelin
    static
    {
        boolean foundExerelin;
        try
        {
            Global.getSettings().getScriptClassLoader().loadClass("data.scripts.world.ExerelinGen");
            foundExerelin = true;
        }
        catch (ClassNotFoundException ex)
        {
            foundExerelin = false;
        }

        isExerelin = foundExerelin;
    }

    // on loading, run the code above.
    public void onGameLoad(boolean newGame) {
        Global.getSector().registerPlugin(new AECampaignPluginImpl());

        // Check if Relminth system exists and add the fleet manager if it's missing.
        // This allows the new fleet management logic to work on existing save files.
        StarSystemAPI relminth = Global.getSector().getStarSystem("Relminth");
        if (relminth != null) {
            boolean hasScript = false;
            for (EveryFrameScript script : relminth.getScripts()) {
                if (script instanceof RelminthFleetManager) {
                    hasScript = true;
                    break;
                }
            }

            if (!hasScript) {
                SectorEntityToken station = null;
                for (SectorEntityToken entity : relminth.getEntitiesWithTag("relminth_research_station")) {
                    station = entity;
                    break;
                }
                if (station != null) {
                    relminth.addScript(new RelminthFleetManager(relminth, station));
                }
            }

            // Retroactively tag the debris field for the graveyard interaction
            SectorEntityToken debris = relminth.getEntityById("relminth_debris");
            if (debris != null && !debris.hasTag("relminth_graveyard")) {
                debris.addTag("relminth_graveyard");
                debris.setName("Relminth Graveyard");
            }
        }
    }

    // on new game, always initialise faction relationships. If the Eyrie is disabled, don't generate it
    public void onNewGame()
    {
        initAE();
    }

    private static void loadAESettings() throws IOException, JSONException {
        JSONObject setting = Global.getSettings().loadJSON(AE_SETTINGS);
    }

    // generate world content
    private static void initAE()
    {
        new AEGen().generate(getSector());
    }

    // override missile AIs with new ones
    @Override
    public PluginPick<MissileAIPlugin> pickMissileAI(MissileAPI missile, ShipAPI launchingShip) {
        switch (missile.getProjectileSpecId()) {
            case willow_ID:
                return new PluginPick<MissileAIPlugin>(new WillowAi(missile, launchingShip), CampaignPlugin.PickPriority.MOD_SPECIFIC);
            default:
        }
        return null;
    }

    // load graphicslib stuff and the settings ini
    public void onApplicationLoad()
    {
        boolean hasGraphicsLib = Global.getSettings().getModManager().isModEnabled("shaderLib");
        if (hasGraphicsLib) {
          ShaderLib.init();
          LightData.readLightDataCSV("data/lights/arsenalexp_light_data.csv");
        }
        try {
            loadAESettings();
        } catch (IOException | JSONException e) {
            Global.getLogger(AEmodplugin.class).log(Level.ERROR, "Failed to load ae_settings.ini" + e.getMessage());
        }
    }
}
