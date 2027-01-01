package data.missions.surrounded;

import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetGoal;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.impl.campaign.ids.StarTypes;
import com.fs.starfarer.api.mission.FleetSide;
import com.fs.starfarer.api.mission.MissionDefinitionAPI;
import com.fs.starfarer.api.mission.MissionDefinitionPlugin;

public class MissionDefinition implements MissionDefinitionPlugin {

    public void defineMission(MissionDefinitionAPI api) {
	    api.initFleet(FleetSide.PLAYER, "ISS", FleetGoal.ATTACK, false);
		api.initFleet(FleetSide.ENEMY, "ISS", FleetGoal.ATTACK, true);
		
		api.setFleetTagline(FleetSide.PLAYER, "Your fleet");
		api.setFleetTagline(FleetSide.ENEMY, "Sparring fleet");
		
		api.addBriefingItem("Try out ships in the simulator.");
		api.addBriefingItem("Includes Vanquish variants, a Vatinae test carrier (Kindling), and a sparring fleet.");
		
		api.addToFleet(FleetSide.PLAYER, "vanquish_outdated", FleetMemberType.SHIP, true);
		api.addToFleet(FleetSide.PLAYER, "vanquish_elite", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "theseus_assault", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "cavalier_attack", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "tremor_assault", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "torment_strike", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "lustrare_attack", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "keeper_cs", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "kindling_cs", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "hailfyre_elite", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "flourish_attack", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "pigeon_xiv_attack", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "pigeon_strike", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "pigeon_d_attack", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "scrapper_attack", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "scrapper_d_junk", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "clio_Escort", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.PLAYER, "clio_Strike", FleetMemberType.SHIP, false);
		FleetMemberAPI vatinaeCarrier = api.addToFleet(FleetSide.PLAYER, "kindling_cs", FleetMemberType.SHIP, false);
		if (vatinaeCarrier != null && vatinaeCarrier.getVariant() != null) {
			try {
				ShipVariantAPI testVariant = (ShipVariantAPI) vatinaeCarrier.getVariant().clone();
				testVariant.setVariantDisplayName("Vatinae Test");
				testVariant.setWingId(0, "vatinae_wing");
				vatinaeCarrier.setVariant(testVariant, false, false);
			} catch (Exception ignored) {
				// Satisfies Janino's overload/exception resolution on ShipVariantAPI.clone()
			}
		}
		
		api.addToFleet(FleetSide.ENEMY, "dominator_Assault", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.ENEMY, "eagle_Balanced", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.ENEMY, "hammerhead_Balanced", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.ENEMY, "omen_PD", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.ENEMY, "hound_Standard", FleetMemberType.SHIP, false);
		api.addToFleet(FleetSide.ENEMY, "lasher_Assault", FleetMemberType.SHIP, "ISS Poor Sod", false);
		
		float width = 12000f;
		float height = 16000f;
		api.initMap((float)-width/2f, (float)width/2f, (float)-height/2f, (float)height/2f);
		
		float minX = -width/2;
		float minY = -height/2;
		
		api.addNebula(minX + width * 0.5f, minY + height * 0.5f, 2000);

		api.addObjective(minX + width * 0.25f, minY + height * 0.25f, "nav_buoy");
		api.addObjective(minX + width * 0.75f, minY + height * 0.25f, "comm_relay");
		api.addObjective(minX + width * 0.5f, minY + height * 0.75f, "sensor_array");
		
		api.addAsteroidField(0, 0, (float) Math.random() * 360f, width,
								20f, 70f, 100);
								
		api.addPlanet(0, 0, 50f, StarTypes.RED_GIANT, 250f, true);
		api.setBackgroundSpriteName("graphics/backgrounds/background4.jpg");
	}

}
