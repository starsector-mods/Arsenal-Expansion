package data.scripts.world.systems;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.DModManager;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.ids.Entities;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.FleetTypes;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.ids.StarTypes;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.ids.Terrain;
import com.fs.starfarer.api.impl.campaign.procgen.NebulaEditor;
import com.fs.starfarer.api.impl.campaign.terrain.DebrisFieldTerrainPlugin.DebrisFieldParams;
import com.fs.starfarer.api.impl.campaign.terrain.DebrisFieldTerrainPlugin.DebrisFieldSource;
import com.fs.starfarer.api.impl.campaign.terrain.HyperspaceTerrainPlugin;
import com.fs.starfarer.api.util.Misc;

import java.awt.Color;
import java.util.Random;

public class Relminth {

    public void generate(SectorAPI sector) {
        // Create the system
        StarSystemAPI system = sector.createStarSystem("Relminth");
        system.getLocation().set(-20000, 0); // Far left edge
        system.setBackgroundTextureFilename("graphics/backgrounds/background4.jpg");

        // Create the star
        PlanetAPI relminthStar = system.initStar("relminth", // id in data/campaign/star_systems.csv
                StarTypes.BROWN_DWARF, // id in data/campaign/star_systems.csv
                300f, // radius (in pixels at default zoom)
                500); // corona radius, from star edge

        system.setLightColor(new Color(255, 180, 150)); // light color in entire system, affects all entities

        // Planet
        PlanetAPI planet1 = system.addPlanet("relminth_prime", relminthStar, "Relminth Prime", "barren-bombarded", 0, 150f, 3000f, 150f);
        
        com.fs.starfarer.api.campaign.econ.MarketAPI market = Global.getFactory().createMarket("relminth_prime_market", planet1.getName(), 0);
        market.setPrimaryEntity(planet1);
        market.setPlanetConditionMarketOnly(true);
        market.addCondition(Conditions.RUINS_SCATTERED);
        market.addCondition(Conditions.NO_ATMOSPHERE);
        market.addCondition(Conditions.METEOR_IMPACTS);
        planet1.setMarket(market);

        // Research Station
        SectorEntityToken station = system.addCustomEntity("relminth_station", "Derelict Relminth Facility", Entities.STATION_RESEARCH, "relminth");
        station.setCircularOrbitPointingDown(planet1, 45, 400, 45);
        station.setCustomDescriptionId("derelict_research_station");
        station.setDiscoverable(true);
        station.getMemoryWithoutUpdate().set("$abandoned_station", true);
        station.addTag("relminth_research_station");

        // Fleet Generation
        CampaignFleetAPI fleet = Global.getFactory().createEmptyFleet(Factions.DERELICT, FleetTypes.PATROL_SMALL, true);
        fleet.setName("Automated Defenses");
        
        fleet.getFleetData().addFleetMember("tremor_assault").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("kindling_cs").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("kindling_lancer").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("hailfyre_elite").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("hailfyre_overdriven").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("hailfyre_elite").getVariant().addTag(Tags.SHIP_RECOVERABLE);

        Random rand = new Random();
        for (FleetMemberAPI member : fleet.getFleetData().getMembersListCopy()) {
            DModManager.addDMods(member, true, 5, rand);
        }

        fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_MAKE_NON_HOSTILE, true);
        fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_MAKE_NON_AGGRESSIVE, true);
        fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_NO_JUMP, true);
        fleet.getMemoryWithoutUpdate().set("$ae_relminth_lore_fleet", true);
        
        system.addEntity(fleet);
        // At generation, the station is at (0,0). Set fleet to the planet's radius so it doesn't burn up in the star!
        fleet.setLocation(3000f, 0f); 
        fleet.addAssignment(FleetAssignment.ORBIT_AGGRESSIVE, station, 1000000f);

        // Asteroid Belt
        system.addAsteroidBelt(planet1, 150, 600f, 150f, 40, 60, Terrain.ASTEROID_BELT, "Relminth Shards");
        system.addRingBand(planet1, "misc", "rings_asteroids0", 256f, 2, Color.white, 256f, 600f, 50f);

        // Debris Field
        DebrisFieldParams params = new DebrisFieldParams(
            300f, // field radius - in pixels
            1f, // density, from 0 to 1
            100000f, // duration in days 
            0f); // days the field will keep generating glowing pieces
        params.source = DebrisFieldSource.MIXED;
        params.baseSalvageXP = 500; // base XP for scavenging in field
        SectorEntityToken debris = system.addTerrain(Terrain.DEBRIS_FIELD, params);
        debris.setDiscoverable(true);
        debris.setCircularOrbit(planet1, 45, 400, 45); // orbit with the station
        debris.setId("relminth_debris");

        // Generate hyperspace jump points and clean up hyperspace
        system.autogenerateHyperspaceJumpPoints(true, true);
        
        HyperspaceTerrainPlugin plugin = (HyperspaceTerrainPlugin) Misc.getHyperspaceTerrain().getPlugin();
        NebulaEditor editor = new NebulaEditor(plugin);
        float minRadius = plugin.getTileSize() * 2f;
        
        editor.clearArc(system.getLocation().x, system.getLocation().y, 0, minRadius + 3000f, 0, 360f);
        editor.clearArc(system.getLocation().x, system.getLocation().y, 0, minRadius + 3000f, 0, 360f, 0.25f);
    }
}
