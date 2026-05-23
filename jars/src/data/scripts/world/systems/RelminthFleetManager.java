package data.scripts.world.systems;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.DModManager;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.fleets.FleetParamsV3;
import com.fs.starfarer.api.util.Misc;

import java.util.Random;

public class RelminthFleetManager implements EveryFrameScript {

    private final StarSystemAPI system;
    private final SectorEntityToken station;
    private CampaignFleetAPI fleet;

    public RelminthFleetManager(StarSystemAPI system, SectorEntityToken station) {
        this.system = system;
        this.station = station;
    }

    @Override
    public boolean isDone() {
        return false;
    }

    @Override
    public boolean runWhilePaused() {
        return false;
    }

    @Override
    public void advance(float amount) {
        if (Global.getSector().getPlayerFleet() != null && Global.getSector().getPlayerFleet().getContainingLocation() == system) {
            if (!Global.getSector().getMemoryWithoutUpdate().getBoolean("$ae_relminth_entry_seen")) {
                Global.getSector().getCampaignUI().addMessage(
                    "Upon entering the system, you're greeted by a vast ship graveyard — the shattered remains of a valiant yet tragic final battle against the overwhelming might of the Dominion of Man. In this forgotten backwater system, ruined warships drift silently through the void, their doomed stand long erased from the sector's annals.",
                    Misc.getTextColor()
                );
                Global.getSector().getMemoryWithoutUpdate().set("$ae_relminth_entry_seen", true);
            }
        }

        // Ensure asteroid belt and graveyard exist
        if (!system.getMemoryWithoutUpdate().getBoolean("$ae_relminth_graveyard_checked")) {
            SectorEntityToken planet1 = system.getEntityById("relminth_prime");
            if (planet1 != null) {
                // Asteroid Belt
                boolean hasBelt = false;
                if (system.getTerrainCopy() != null) {
                    for (SectorEntityToken terrain : system.getTerrainCopy()) {
                        if ("Relminth Shards".equals(terrain.getName())) {
                            hasBelt = true;
                            break;
                        }
                    }
                }
                if (!hasBelt) {
                    system.addAsteroidBelt(planet1, 150, 600f, 150f, 40, 60, com.fs.starfarer.api.impl.campaign.ids.Terrain.ASTEROID_BELT, "Relminth Shards");
                    SectorEntityToken ring = system.addRingBand(planet1, "misc", "rings_asteroids0", 256f, 2, java.awt.Color.white, 256f, 600f, 50f);
                    ring.setName("Relminth Shards Ring");
                }

                // Remove Station Market if it was added previously
                if (station != null && station.getMarket() != null) {
                    Global.getSector().getEconomy().removeMarket(station.getMarket());
                    station.setMarket(null);
                }

                // Graveyard
                if (system.getEntityById("relminth_debris") == null) {
                    com.fs.starfarer.api.impl.campaign.terrain.DebrisFieldTerrainPlugin.DebrisFieldParams params = new com.fs.starfarer.api.impl.campaign.terrain.DebrisFieldTerrainPlugin.DebrisFieldParams(
                        500f, 1f, 100000f, 0f);
                    params.source = com.fs.starfarer.api.impl.campaign.terrain.DebrisFieldTerrainPlugin.DebrisFieldSource.MIXED;
                    params.baseSalvageXP = 800;
                    SectorEntityToken debris = system.addTerrain(com.fs.starfarer.api.impl.campaign.ids.Terrain.DEBRIS_FIELD, params);
                    debris.setName("Relminth Graveyard");
                    debris.setDiscoverable(true);
                    debris.setCircularOrbit(planet1, 60, 400, 45);
                    debris.setId("relminth_debris");
                    debris.addTag("relminth_graveyard");

                    com.fs.starfarer.api.impl.campaign.terrain.DebrisFieldTerrainPlugin.DebrisFieldParams params2 = new com.fs.starfarer.api.impl.campaign.terrain.DebrisFieldTerrainPlugin.DebrisFieldParams(250f, 0.8f, 100000f, 0f);
                    params2.source = com.fs.starfarer.api.impl.campaign.terrain.DebrisFieldTerrainPlugin.DebrisFieldSource.MIXED;
                    SectorEntityToken debris2 = system.addTerrain(com.fs.starfarer.api.impl.campaign.ids.Terrain.DEBRIS_FIELD, params2);
                    debris2.setName("Relminth Graveyard Debris");
                    debris2.setCircularOrbit(planet1, 75, 420, 50);

                    com.fs.starfarer.api.impl.campaign.terrain.DebrisFieldTerrainPlugin.DebrisFieldParams params3 = new com.fs.starfarer.api.impl.campaign.terrain.DebrisFieldTerrainPlugin.DebrisFieldParams(350f, 0.6f, 100000f, 0f);
                    params3.source = com.fs.starfarer.api.impl.campaign.terrain.DebrisFieldTerrainPlugin.DebrisFieldSource.MIXED;
                    SectorEntityToken debris3 = system.addTerrain(com.fs.starfarer.api.impl.campaign.ids.Terrain.DEBRIS_FIELD, params3);
                    debris3.setName("Relminth Graveyard Debris");
                    debris3.setCircularOrbit(planet1, 30, 380, 40);

                    // Physical Wrecks
                    com.fs.starfarer.api.impl.campaign.DerelictShipEntityPlugin.DerelictShipData tremorData = new com.fs.starfarer.api.impl.campaign.DerelictShipEntityPlugin.DerelictShipData(new com.fs.starfarer.api.impl.campaign.rulecmd.salvage.special.ShipRecoverySpecial.PerShipData("tremor_assault", com.fs.starfarer.api.impl.campaign.rulecmd.salvage.special.ShipRecoverySpecial.ShipCondition.BATTERED, 0f), false);
                    SectorEntityToken wreck1 = system.addCustomEntity("relminth_wreck_1", "Tremor Wreck", com.fs.starfarer.api.impl.campaign.ids.Entities.WRECK, com.fs.starfarer.api.impl.campaign.ids.Factions.NEUTRAL, tremorData);
                    if (wreck1 != null) { wreck1.setCircularOrbit(planet1, 55, 410, 45); wreck1.setDiscoverable(true); wreck1.addTag("relminth_graveyard"); }

                    com.fs.starfarer.api.impl.campaign.DerelictShipEntityPlugin.DerelictShipData kindlingData = new com.fs.starfarer.api.impl.campaign.DerelictShipEntityPlugin.DerelictShipData(new com.fs.starfarer.api.impl.campaign.rulecmd.salvage.special.ShipRecoverySpecial.PerShipData("kindling_cs", com.fs.starfarer.api.impl.campaign.rulecmd.salvage.special.ShipRecoverySpecial.ShipCondition.BATTERED, 0f), false);
                    SectorEntityToken wreck2 = system.addCustomEntity("relminth_wreck_2", "Kindling Wreck", com.fs.starfarer.api.impl.campaign.ids.Entities.WRECK, com.fs.starfarer.api.impl.campaign.ids.Factions.NEUTRAL, kindlingData);
                    if (wreck2 != null) { wreck2.setCircularOrbit(planet1, 65, 390, 45); wreck2.setDiscoverable(true); wreck2.addTag("relminth_graveyard"); }

                    com.fs.starfarer.api.impl.campaign.DerelictShipEntityPlugin.DerelictShipData hailfyreData = new com.fs.starfarer.api.impl.campaign.DerelictShipEntityPlugin.DerelictShipData(new com.fs.starfarer.api.impl.campaign.rulecmd.salvage.special.ShipRecoverySpecial.PerShipData("hailfyre_elite", com.fs.starfarer.api.impl.campaign.rulecmd.salvage.special.ShipRecoverySpecial.ShipCondition.BATTERED, 0f), false);
                    SectorEntityToken wreck3 = system.addCustomEntity("relminth_wreck_3", "Hailfyre Wreck", com.fs.starfarer.api.impl.campaign.ids.Entities.WRECK, com.fs.starfarer.api.impl.campaign.ids.Factions.NEUTRAL, hailfyreData);
                    if (wreck3 != null) { wreck3.setCircularOrbit(planet1, 45, 430, 45); wreck3.setDiscoverable(true); wreck3.addTag("relminth_graveyard"); }
                }
            }
            system.getMemoryWithoutUpdate().set("$ae_relminth_graveyard_checked", true);
        }

        boolean found = false;
        java.util.List<com.fs.starfarer.api.campaign.CampaignFleetAPI> toRemove = new java.util.ArrayList<>();
        for (com.fs.starfarer.api.campaign.CampaignFleetAPI f : system.getFleets()) {
            if (f.getMemoryWithoutUpdate().getBoolean("$ae_relminth_lore_fleet") || f.hasTag("relminth_lore_fleet_tag")) {
                if (!found) {
                    fleet = f;
                    found = true;
                } else {
                    toRemove.add(f);
                }
            }
        }
        for (com.fs.starfarer.api.campaign.CampaignFleetAPI f : toRemove) {
            f.despawn();
            system.removeEntity(f);
        }

        if (!system.getMemoryWithoutUpdate().getBoolean("$ae_relminth_fleet_spawned_once")) {
            if (!found) {
                spawnFleet();
            }
            system.getMemoryWithoutUpdate().set("$ae_relminth_fleet_spawned_once", true);
        }
        
        if (fleet != null && fleet.isAlive()) {
            if (fleet.getCurrentAssignment() == null) {
                SectorEntityToken planet = system.getEntityById("relminth_prime");
                if (planet != null) {
                    fleet.addAssignment(FleetAssignment.ORBIT_PASSIVE, planet, 1000000f, "Holding orbit");
                } else {
                    fleet.addAssignment(FleetAssignment.HOLD, null, 1000000f, "Holding position");
                }
            }
        }
    }

    private void spawnFleet() {
        FleetParamsV3 params = new FleetParamsV3(
                null,
                station.getLocation(),
                "relminth",
                null,
                com.fs.starfarer.api.impl.campaign.ids.FleetTypes.PATROL_MEDIUM,
                0f, // 0 combat points since we are manually adding ships
                0f, 0f, 0f, 0f, 0f, 0f
        );

        fleet = com.fs.starfarer.api.impl.campaign.fleets.FleetFactoryV3.createFleet(params);
        if (fleet == null) {
            // Fallback if faction 'relminth' doesn't support FleetFactoryV3 generation
            fleet = Global.getFactory().createEmptyFleet("relminth", "relminth_lore_fleet", true);
        } else {
            // Clear randomly generated ships
            fleet.getFleetData().clear();
        }
        
        fleet.setName("Relminth Remnants");
        fleet.setNoFactionInName(true); // Don't show "Relminth Relminth Remnants"
        
        fleet.getFleetData().addFleetMember("tremor_assault").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("torment_strike").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("kindling_cs").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("kindling_lancer").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("hailfyre_elite").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("hailfyre_overdriven").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("hailfyre_elite").getVariant().addTag(Tags.SHIP_RECOVERABLE);

        // Ensure commander is an AI core
        com.fs.starfarer.api.characters.PersonAPI aiCore = Global.getSector().getFaction("relminth").createRandomPerson();
        aiCore.setAICoreId(com.fs.starfarer.api.impl.campaign.ids.Commodities.ALPHA_CORE);
        aiCore.setPortraitSprite("graphics/portraits/portrait_ai2b.png");
        aiCore.setName(new com.fs.starfarer.api.characters.FullName("Custodian", "Core", com.fs.starfarer.api.characters.FullName.Gender.ANY));
        fleet.setCommander(aiCore);

        if (!fleet.getFleetData().getMembersListCopy().isEmpty()) {
            fleet.getFleetData().getMembersListCopy().get(0).setCaptain(aiCore);
        }

        Random rand = new Random();
        for (FleetMemberAPI member : fleet.getFleetData().getMembersListCopy()) {
            DModManager.addDMods(member, true, 5, rand);
        }

        fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_MAKE_NON_HOSTILE, true);
        fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_MAKE_NON_AGGRESSIVE, true);
        fleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_NO_JUMP, true);
        fleet.getMemoryWithoutUpdate().set("$ae_relminth_lore_fleet", true);
        fleet.getMemoryWithoutUpdate().set("$clearCommands_no_remove", true);
        fleet.getMemoryWithoutUpdate().set("$ae_relminth_repositioned", true);
        
        SectorEntityToken planet = system.getEntityById("relminth_prime");
        if (planet != null) {
            fleet.setCircularOrbit(planet, 225f, 600f, 45f); // Behind Relminth Prime
        } else {
            fleet.setLocation(station.getLocation().x + 300f, station.getLocation().y + 300f);
        }
        
        fleet.addTag("relminth_lore_fleet_tag");
        system.addEntity(fleet);
        
        if (planet != null) {
            fleet.addAssignment(FleetAssignment.ORBIT_PASSIVE, planet, 1000000f, "Holding orbit");
        } else {
            fleet.addAssignment(FleetAssignment.HOLD, null, 1000000f, "Holding position");
        }
    }
}
