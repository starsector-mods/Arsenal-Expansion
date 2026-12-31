package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.impl.campaign.ids.Stats;

/**
 * Passive ECM node bonus (ae_ecm_node) for the Clio ECM Frigate.
 * Hidden everywhere on the hull card so it grants +1% fleet ECM rating with zero UI clutter.
 */
public class AEECMNode extends BaseHullMod {

    public static final float ECM_RATING = 1f;

    @Override
    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        stats.getDynamic().getMod(Stats.ELECTRONIC_WARFARE_FLAT).modifyFlat(id, ECM_RATING);
    }
}
