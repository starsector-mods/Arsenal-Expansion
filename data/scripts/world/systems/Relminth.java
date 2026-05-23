package data.scripts.world.systems;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI;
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
import com.fs.starfarer.api.impl.campaign.DerelictShipEntityPlugin.DerelictShipData;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.special.ShipRecoverySpecial.PerShipData;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.special.ShipRecoverySpecial.ShipCondition;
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

        // Fleet Generation managed by a separate script
        system.addScript(new RelminthFleetManager(system, station));

        // Asteroid Belt
        system.addAsteroidBelt(planet1, 150, 600f, 150f, 40, 60, Terrain.ASTEROID_BELT, "Relminth Shards");
        system.addRingBand(planet1, "misc", "rings_asteroids0", 256f, 2, Color.white, 256f, 600f, 50f);

        // Debris Field
        DebrisFieldParams params = new DebrisFieldParams(
            500f, // field radius - in pixels
            1f, // density, from 0 to 1
            100000f, // duration in days 
            0f); // days the field will keep generating glowing pieces
        params.source = DebrisFieldSource.MIXED;
        params.baseSalvageXP = 800; // base XP for scavenging in field
        SectorEntityToken debris = system.addTerrain(Terrain.DEBRIS_FIELD, params);
        debris.setName("Relminth Graveyard");
        debris.setDiscoverable(true);
        debris.setCircularOrbit(planet1, 60, 400, 45); // orbit with the station, but slightly offset
        debris.setId("relminth_debris");
        debris.addTag("relminth_graveyard");

        // Additional vast debris fields
        DebrisFieldParams params2 = new DebrisFieldParams(250f, 0.8f, 100000f, 0f);
        params2.source = DebrisFieldSource.MIXED;
        SectorEntityToken debris2 = system.addTerrain(Terrain.DEBRIS_FIELD, params2);
        debris2.setCircularOrbit(planet1, 75, 420, 50);

        DebrisFieldParams params3 = new DebrisFieldParams(350f, 0.6f, 100000f, 0f);
        params3.source = DebrisFieldSource.MIXED;
        SectorEntityToken debris3 = system.addTerrain(Terrain.DEBRIS_FIELD, params3);
        debris3.setCircularOrbit(planet1, 30, 380, 40);

        // Physical Wrecks
        DerelictShipData tremorData = new DerelictShipData(new PerShipData("tremor_assault", ShipCondition.BATTERED, 0f), false);
        SectorEntityToken wreck1 = system.addCustomEntity("relminth_wreck_1", "Tremor Wreck", Entities.WRECK, Factions.NEUTRAL, tremorData);
        if (wreck1 != null) { wreck1.setCircularOrbit(planet1, 55, 410, 45); wreck1.setDiscoverable(true); wreck1.addTag("relminth_graveyard"); }

        DerelictShipData kindlingData = new DerelictShipData(new PerShipData("kindling_cs", ShipCondition.BATTERED, 0f), false);
        SectorEntityToken wreck2 = system.addCustomEntity("relminth_wreck_2", "Kindling Wreck", Entities.WRECK, Factions.NEUTRAL, kindlingData);
        if (wreck2 != null) { wreck2.setCircularOrbit(planet1, 65, 390, 45); wreck2.setDiscoverable(true); wreck2.addTag("relminth_graveyard"); }

        DerelictShipData hailfyreData = new DerelictShipData(new PerShipData("hailfyre_elite", ShipCondition.BATTERED, 0f), false);
        SectorEntityToken wreck3 = system.addCustomEntity("relminth_wreck_3", "Hailfyre Wreck", Entities.WRECK, Factions.NEUTRAL, hailfyreData);
        if (wreck3 != null) { wreck3.setCircularOrbit(planet1, 45, 430, 45); wreck3.setDiscoverable(true); wreck3.addTag("relminth_graveyard"); }


        // Custom jump point closer to the center
        JumpPointAPI jumpPoint = com.fs.starfarer.api.Global.getFactory().createJumpPoint("relminth_jump", "Relminth Jump-point");
        jumpPoint.setCircularOrbit(system.getEntityById("relminth"), 180, 4000f, 200);
        jumpPoint.setRelatedPlanet(planet1);
        jumpPoint.setStandardWormholeToHyperspaceVisual();
        system.addEntity(jumpPoint);

        // Makeshift Warning Beacon
        SectorEntityToken beacon = system.addCustomEntity("relminth_beacon", "Makeshift Warning Beacon", Entities.WARNING_BEACON, Factions.NEUTRAL);
        if (beacon != null) {
            beacon.setCircularOrbitPointingDown(system.getEntityById("relminth"), 180 + 10, 4000f, 200);
            beacon.setCustomDescriptionId("ae_makeshift_warning_beacon");
        }
        
        // Inactive Gate
        SectorEntityToken gate = system.addCustomEntity("relminth_gate", "Relminth Gate", Entities.INACTIVE_GATE, Factions.NEUTRAL);
        if (gate != null) {
            gate.setCircularOrbit(system.getEntityById("relminth"), 270, 4500f, 300);
            gate.addTag("relminth_ruin");
        }
        
        // Makeshift Structures
        SectorEntityToken relay = system.addCustomEntity("relminth_relay", "Makeshift Comm Relay", "ae_relminth_relay", Factions.NEUTRAL);
        if (relay != null) {
            relay.setCircularOrbitPointingDown(system.getEntityById("relminth"), 45, 2500f, 120);
            relay.addTag("relminth_ruin");
            relay.getMemoryWithoutUpdate().set(MemFlags.OBJECTIVE_NON_FUNCTIONAL, true);
        }
        
        SectorEntityToken buoy = system.addCustomEntity("relminth_buoy", "Makeshift Nav Buoy", "ae_relminth_buoy", Factions.NEUTRAL);
        if (buoy != null) {
            buoy.setCircularOrbitPointingDown(system.getEntityById("relminth"), 135, 3200f, 150);
            buoy.addTag("relminth_ruin");
            buoy.getMemoryWithoutUpdate().set(MemFlags.OBJECTIVE_NON_FUNCTIONAL, true);
        }
        
        SectorEntityToken array = system.addCustomEntity("relminth_sensor", "Makeshift Sensor Array", "ae_relminth_array", Factions.NEUTRAL);
        if (array != null) {
            array.setCircularOrbitPointingDown(system.getEntityById("relminth"), 315, 3500f, 180);
            array.addTag("relminth_ruin");
            array.getMemoryWithoutUpdate().set(MemFlags.OBJECTIVE_NON_FUNCTIONAL, true);
        }

        // Generate hyperspace jump points and clean up hyperspace
        system.autogenerateHyperspaceJumpPoints(false, false);
        
        HyperspaceTerrainPlugin plugin = (HyperspaceTerrainPlugin) Misc.getHyperspaceTerrain().getPlugin();
        NebulaEditor editor = new NebulaEditor(plugin);
        float minRadius = plugin.getTileSize() * 2f;
        
        editor.clearArc(system.getLocation().x, system.getLocation().y, 0, minRadius + 3000f, 0, 360f);
        editor.clearArc(system.getLocation().x, system.getLocation().y, 0, minRadius + 3000f, 0, 360f, 0.25f);
    }
}
