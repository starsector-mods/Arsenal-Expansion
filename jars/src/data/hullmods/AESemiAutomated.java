package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;

/**
 * Semi-Automated (ae_semi_automated) — built-in on the Clio ECM Frigate and Theseus Command Battlecruiser.
 * Crew-assisted automation reduces crew requirements and casualties while sharpening autofire,
 * at the cost of higher monthly maintenance supplies. Pilotable normally without Automated Ships.
 */
public class AESemiAutomated extends BaseHullMod {

    public static final float MIN_CREW_MULT = 0.65f;
    public static final float CREW_LOSS_MULT = 0.75f;
    public static final float AUTOFIRE_AIM_BONUS = 15f;
    public static final float SUPPLIES_MONTH_MULT = 1.15f;

    @Override
    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        stats.getMinCrewMod().modifyMult(id, MIN_CREW_MULT);
        stats.getCrewLossMult().modifyMult(id, CREW_LOSS_MULT);
        stats.getAutofireAimAccuracy().modifyPercent(id, AUTOFIRE_AIM_BONUS);
        stats.getSuppliesPerMonth().modifyMult(id, SUPPLIES_MONTH_MULT);
    }

    @Override
    public String getDescriptionParam(int index, HullSize hullSize) {
        if (index == 0) return "" + Math.round((1f - MIN_CREW_MULT) * 100f) + "%";
        if (index == 1) return "" + Math.round((1f - CREW_LOSS_MULT) * 100f) + "%";
        if (index == 2) return "" + Math.round(AUTOFIRE_AIM_BONUS) + "%";
        if (index == 3) return "" + Math.round((SUPPLIES_MONTH_MULT - 1f) * 100f) + "%";
        return null;
    }
}
