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
        if (fleet == null || !fleet.isAlive() || !system.getFleets().contains(fleet)) {
            spawnFleet();
        } else {
            if (fleet.getCurrentAssignment() == null) {
                fleet.addAssignment(FleetAssignment.ORBIT_PASSIVE, station, 1000000f);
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
        
        fleet.getFleetData().addFleetMember("tremor_assault").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("kindling_cs").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("kindling_lancer").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("hailfyre_elite").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("hailfyre_overdriven").getVariant().addTag(Tags.SHIP_RECOVERABLE);
        fleet.getFleetData().addFleetMember("hailfyre_elite").getVariant().addTag(Tags.SHIP_RECOVERABLE);

        // Ensure commander is on the first ship
        if (fleet.getCommander() != null && !fleet.getFleetData().getMembersListCopy().isEmpty()) {
            fleet.getFleetData().getMembersListCopy().get(0).setCaptain(fleet.getCommander());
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
        
        SectorEntityToken planet = system.getEntityById("relminth_prime");
        if (planet != null) {
            fleet.setCircularOrbit(planet, 50f, 400f, 45f); // Same as station (45 angle, 400 radius, 45 period) but +5 degrees
        } else {
            fleet.setLocation(station.getLocation().x + 40f, station.getLocation().y + 40f);
        }
        
        system.addEntity(fleet);
        
        fleet.addAssignment(FleetAssignment.HOLD, station, 1000000f, "Drifting");
    }
}
