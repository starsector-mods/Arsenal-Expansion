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

        if (fleet == null || !fleet.isAlive() || !system.getFleets().contains(fleet)) {
            spawnFleet();
        } else {
            // Reposition the fleet if it was spawned with an old version and is overlapping the station
            if (!fleet.getMemoryWithoutUpdate().getBoolean("$ae_relminth_repositioned")) {
                SectorEntityToken planet = system.getEntityById("relminth_prime");
                if (planet != null) {
                    fleet.setCircularOrbit(planet, 45f, 600f, 45f);
                } else {
                    fleet.setLocation(station.getLocation().x + 300f, station.getLocation().y + 300f);
                }
                fleet.clearAssignments();
                fleet.addAssignment(FleetAssignment.HOLD, null, 1000000f, "Holding Orbit in Asteroid Field");
                fleet.getMemoryWithoutUpdate().set("$ae_relminth_repositioned", true);
            }

            if (fleet.getCurrentAssignment() == null || !"Holding Orbit in Asteroid Field".equals(fleet.getCurrentAssignment().getCustom())) {
                fleet.clearAssignments();
                fleet.addAssignment(FleetAssignment.HOLD, null, 1000000f, "Holding Orbit in Asteroid Field");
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
        
        fleet.setName("Derelict Formation");
        fleet.setNoFactionInName(true); // Don't show "Relminth Derelict Formation"
        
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
        aiCore.setPortraitSprite(Global.getSettings().getSpriteName("characters", "alpha_core"));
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
            fleet.setCircularOrbit(planet, 45f, 600f, 45f); // Further out than station
        } else {
            fleet.setLocation(station.getLocation().x + 300f, station.getLocation().y + 300f);
        }
        
        fleet.addTag("relminth_lore_fleet_tag");
        system.addEntity(fleet);
        
        fleet.addAssignment(FleetAssignment.HOLD, null, 1000000f, "Holding Orbit in Asteroid Field");
    }
}
