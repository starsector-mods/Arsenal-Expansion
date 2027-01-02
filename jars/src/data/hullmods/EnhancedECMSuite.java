package data.hullmods;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.GuidedMissileAI;
import com.fs.starfarer.api.combat.MissileAIPlugin;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;
import org.magiclib.util.MagicRender;

import java.awt.Color;
import java.util.HashSet;
import java.util.Set;

/**
 * Enhanced ECM Suite (ae_enhanced_ecm) — built-in for the Theseus Command Battlecruiser.
 *
 * Models modern naval EW pillars using verified 0.98.5a-RC10 APIs:
 *  - Electronic Attack (EA): +5% fleet ECM rating (vanilla capital is +4%)
 *  - Electronic Protection (EP/ECCM): -20% enemy ECM range penalty, -25% EMP damage taken
 *  - ESM / ELINT: +50% combat sight radius, +100 campaign sensor strength
 *  - Command Data Link: +40% Command Point recovery while deployed, +3% fleet Nav rating
 *  - DRFM Soft-Kill Pulse: periodically breaks guidance locks on hostile missiles within 500su
 */
public class EnhancedECMSuite extends BaseHullMod {

    public static final float ECM_RATING = 5f;
    public static final float ECM_PENALTY_MULT = 0.8f;
    public static final float EMP_DAMAGE_MULT = 0.75f;
    public static final float SIGHT_RADIUS_PERCENT = 50f;
    public static final float SENSOR_STRENGTH_FLAT = 100f;
    public static final float COMMAND_POINT_BONUS = 0.4f;
    public static final float NAV_RATING = 3f;

    public static final float DRFM_RANGE = 500f;
    private static final float DRFM_MIN_INTERVAL = 0.16f;
    private static final float DRFM_MAX_INTERVAL = 0.22f;
    private static final float DRFM_CUE_COOLDOWN = 1.6f;
    private static final float DRFM_NUDGE_SPEED = 110f;

    private static final String CP_MOD_ID = "ae_enhanced_ecm_cp";
    private static final String DRFM_TIMER_PREFIX = "ae_drfm_timer_";
    private static final String DRFM_CUE_TIME_PREFIX = "ae_drfm_cue_time_";
    private static final String DRFM_SPOOFED_PREFIX = "ae_drfm_spoofed_";

    private static final Color DRFM_PULSE_COLOR = new Color(110, 215, 255, 115);
    private static final Color DRFM_SPARK_COLOR = new Color(165, 235, 255, 230);
    private static final Vector2f ZERO_VEL = new Vector2f();

    @Override
    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        stats.getDynamic().getMod(Stats.ELECTRONIC_WARFARE_FLAT).modifyFlat(id, ECM_RATING);
        stats.getDynamic().getMod(Stats.ELECTRONIC_WARFARE_PENALTY_MULT).modifyMult(id, ECM_PENALTY_MULT);
        stats.getEmpDamageTakenMult().modifyMult(id, EMP_DAMAGE_MULT);
        stats.getSightRadiusMod().modifyPercent(id, SIGHT_RADIUS_PERCENT);
        stats.getSensorStrength().modifyFlat(id, SENSOR_STRENGTH_FLAT);
        stats.getDynamic().getMod(Stats.COORDINATED_MANEUVERS_FLAT).modifyFlat(id, NAV_RATING);
    }

    @Override
    public void advanceInCombat(ShipAPI ship, float amount) {
        if (Global.LOADING_SAVE || Global.CODEX_TOOLTIP_MODE || ship == null) {
            return;
        }
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || engine.isPaused()) {
            return;
        }

        // Command data link: +40% Command Point recovery while alive and deployed
        if (ship.isAlive() && !ship.isHulk() && !ship.isRetreating() && ship.getOwner() == 0) {
            ship.getMutableStats().getDynamic().getMod(Stats.COMMAND_POINT_RATE_FLAT)
                    .modifyFlat(CP_MOD_ID, COMMAND_POINT_BONUS);
        } else {
            ship.getMutableStats().getDynamic().getMod(Stats.COMMAND_POINT_RATE_FLAT)
                    .unmodify(CP_MOD_ID);
        }

        if (!ship.isAlive() || ship.isHulk() || ship.getFluxTracker().isOverloadedOrVenting() || engine.isCombatOver()) {
            return;
        }

        String timerKey = DRFM_TIMER_PREFIX + ship.getId();
        IntervalUtil timer = getTimer(engine, timerKey);
        timer.advance(amount);
        if (!timer.intervalElapsed()) {
            return;
        }

        String spoofedKey = DRFM_SPOOFED_PREFIX + ship.getId();
        Set<MissileAPI> spoofed = getSpoofedSet(engine, spoofedKey);
        spoofed.removeIf(m -> m == null || !engine.isEntityInPlay(m) || m.isExpired());

        int owner = ship.getOwner();
        float maxDist = DRFM_RANGE + ship.getCollisionRadius();
        boolean triggeredAny = false;

        for (MissileAPI m : engine.getMissiles()) {
            if (m == null || m.getOwner() == owner || m.isMine() || m.isFlare()
                    || m.isExpired() || m.isFizzling() || !m.isGuided()
                    || "ae_pulse_rocket".equals(m.getProjectileSpecId())) {
                continue;
            }
            if (Misc.getDistance(ship.getLocation(), m.getLocation()) > maxDist) {
                continue;
            }

            // Re-clear lock and veer outward each check so vanilla GuidedMissileAI cannot re-lock immediately
            MissileAIPlugin ai = m.getUnwrappedMissileAI();
            if (ai instanceof GuidedMissileAI) {
                GuidedMissileAI guided = (GuidedMissileAI) ai;
                boolean firstSpoof = spoofed.add(m);
                if (guided.getTarget() != null || firstSpoof) {
                    guided.setTarget(null);
                    float toShip = Misc.getAngleInDegrees(m.getLocation(), ship.getLocation());
                    float side = MathUtils.getShortestRotation(toShip, m.getFacing()) >= 0f ? 1f : -1f;
                    m.setFacing(m.getFacing() + side * (firstSpoof ? 24f : 12f));
                    Vector2f nudge = Misc.getUnitVectorAtDegreeAngle(m.getFacing() + side * 65f);
                    nudge.scale(firstSpoof ? DRFM_NUDGE_SPEED : DRFM_NUDGE_SPEED * 0.65f);
                    if (m.getVelocity() != null) {
                        Vector2f.add(m.getVelocity(), nudge, m.getVelocity());
                    }
                    if (firstSpoof) {
                        triggeredAny = true;
                        if (MagicRender.screenCheck(0.15f, m.getLocation())) {
                            engine.addHitParticle(m.getLocation(), ZERO_VEL, 34f, 0.9f, 0.22f, DRFM_SPARK_COLOR);
                        }
                    }
                }
            }
        }

        if (triggeredAny) {
            float now = engine.getTotalElapsedTime(false);
            String cueKey = DRFM_CUE_TIME_PREFIX + ship.getId();
            Object lastObj = engine.getCustomData().get(cueKey);
            float lastCue = lastObj instanceof Float ? (Float) lastObj : -999f;
            if (now - lastCue >= DRFM_CUE_COOLDOWN) {
                engine.getCustomData().put(cueKey, now);
                Global.getSoundPlayer().playSound("ui_neutrino_detector_ping", 1.2f, 0.45f, ship.getLocation(), ZERO_VEL);
                if (MagicRender.screenCheck(0.2f, ship.getLocation())) {
                    SpriteAPI ripple = Global.getSettings().getSprite("AE_fx", "ae_ring_ripple");
                    if (ripple != null) {
                        MagicRender.objectspace(
                                ripple,
                                ship,
                                new Vector2f(),
                                new Vector2f(),
                                new Vector2f(220f, 220f),
                                new Vector2f(1150f, 1150f),
                                MathUtils.getRandomNumberInRange(0f, 360f),
                                30f,
                                false,
                                DRFM_PULSE_COLOR,
                                true,
                                0.08f,
                                0.08f,
                                0.55f,
                                true
                        );
                    }
                }
            }
        }
    }

    private IntervalUtil getTimer(CombatEngineAPI engine, String key) {
        Object existing = engine.getCustomData().get(key);
        if (existing instanceof IntervalUtil) {
            return (IntervalUtil) existing;
        }
        IntervalUtil timer = new IntervalUtil(DRFM_MIN_INTERVAL, DRFM_MAX_INTERVAL);
        engine.getCustomData().put(key, timer);
        return timer;
    }

    @SuppressWarnings("unchecked")
    private Set<MissileAPI> getSpoofedSet(CombatEngineAPI engine, String key) {
        Object existing = engine.getCustomData().get(key);
        if (existing instanceof Set) {
            return (Set<MissileAPI>) existing;
        }
        Set<MissileAPI> set = new HashSet<>();
        engine.getCustomData().put(key, set);
        return set;
    }

    @Override
    public String getDescriptionParam(int index, HullSize hullSize) {
        if (index == 0) return "" + (int) ECM_RATING + "%";
        if (index == 1) return "" + Math.round((1f - ECM_PENALTY_MULT) * 100f) + "%";
        if (index == 2) return "" + Math.round((1f - EMP_DAMAGE_MULT) * 100f) + "%";
        if (index == 3) return "" + (int) SIGHT_RADIUS_PERCENT + "%";
        if (index == 4) return "" + (int) SENSOR_STRENGTH_FLAT;
        if (index == 5) return "" + Math.round(COMMAND_POINT_BONUS * 100f) + "%";
        if (index == 6) return "" + (int) NAV_RATING + "%";
        if (index == 7) return "" + (int) DRFM_RANGE;
        return null;
    }

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        if (ship == null || ship.getHullSpec() == null || ship.getVariant() == null) {
            return false;
        }
        return "ae_theseus".equals(ship.getHullSpec().getBaseHullId()) && !ship.getVariant().hasHullMod("ecm");
    }

    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        if (ship != null && ship.getVariant() != null && ship.getVariant().hasHullMod("ecm")) {
            return "Incompatible with ECM Package";
        }
        return "Exclusive to the Theseus Command Battlecruiser";
    }
}
