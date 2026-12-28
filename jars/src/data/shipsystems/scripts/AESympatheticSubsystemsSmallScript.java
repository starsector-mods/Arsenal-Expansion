// Adapted from Tartiflette's area buff ship system pattern
package data.shipsystems.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import com.fs.starfarer.api.util.IntervalUtil;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;
import org.magiclib.util.MagicRender;

import java.awt.Color;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class AESympatheticSubsystemsSmallScript extends BaseShipSystemScript {

    private static final float RANGE = 475f;
    private static final float RING_DIAMETER = 1250f;
    private static final String BUFF_PREFIX = "sympatheticsubsystems_small_";
    private static final String RING_TIMER_PREFIX = "ae_symp_small_ring_";

    @SuppressWarnings("unchecked")
    private Set<ShipAPI> getBuffedSet(CombatEngineAPI engine, String buffKey) {
        Object existing = engine.getCustomData().get(buffKey);
        if (existing instanceof Set) {
            return (Set<ShipAPI>) existing;
        }
        Set<ShipAPI> set = new HashSet<>();
        engine.getCustomData().put(buffKey, set);
        return set;
    }

    private IntervalUtil getRingTimer(CombatEngineAPI engine, String timerKey) {
        Object existing = engine.getCustomData().get(timerKey);
        if (existing instanceof IntervalUtil) {
            return (IntervalUtil) existing;
        }
        IntervalUtil timer = new IntervalUtil(0.45f, 0.55f);
        timer.forceIntervalElapsed();
        engine.getCustomData().put(timerKey, timer);
        return timer;
    }

    @Override
    public void apply(MutableShipStatsAPI stats, String id, State state, float effectLevel) {
        if (!(stats.getEntity() instanceof ShipAPI)) {
            return;
        }
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || engine.isPaused()) {
            return;
        }

        ShipAPI ship = (ShipAPI) stats.getEntity();
        String buffKey = BUFF_PREFIX + ship.getId();
        String timerKey = RING_TIMER_PREFIX + ship.getId();

        if (state == State.COOLDOWN || state == State.IDLE) {
            unapply(stats, id);
            return;
        }

        if (state == State.ACTIVE || state == State.IN) {
            IntervalUtil ringTimer = getRingTimer(engine, timerKey);
            ringTimer.advance(engine.getElapsedInLastFrame());
            if (ringTimer.intervalElapsed() && MagicRender.screenCheck(0.1f, ship.getLocation())) {
                MagicRender.objectspace(
                        Global.getSettings().getSprite("AE_fx", "ae_effectcircle1"),
                        ship,
                        new Vector2f(),
                        new Vector2f(),
                        new Vector2f(RING_DIAMETER, RING_DIAMETER),
                        new Vector2f(-100f, -100f),
                        0f,
                        120f,
                        false,
                        new Color(155, 155, 0, 55),
                        true,
                        0.5f,
                        0f,
                        0.5f,
                        true
                );
            }
        }

        if (state == State.ACTIVE) {
            Set<ShipAPI> buffed = getBuffedSet(engine, buffKey);
            List<ShipAPI> nearby = AIUtils.getNearbyAllies(ship, RANGE);
            Set<ShipAPI> current = new HashSet<>(nearby);

            for (ShipAPI affected : current) {
                applyBuff(affected, buffKey);
            }

            buffed.removeIf(s -> {
                if (!current.contains(s)) {
                    unapplyBuff(s, buffKey);
                    return true;
                }
                return false;
            });

            buffed.addAll(current);
        }
    }

    @Override
    public void unapply(MutableShipStatsAPI stats, String id) {
        if (!(stats.getEntity() instanceof ShipAPI)) {
            return;
        }
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null) {
            return;
        }

        ShipAPI ship = (ShipAPI) stats.getEntity();
        String buffKey = BUFF_PREFIX + ship.getId();
        String timerKey = RING_TIMER_PREFIX + ship.getId();

        Object existing = engine.getCustomData().remove(buffKey);
        if (existing instanceof Set) {
            for (Object obj : (Set<?>) existing) {
                if (obj instanceof ShipAPI) {
                    unapplyBuff((ShipAPI) obj, buffKey);
                }
            }
        }
        engine.getCustomData().remove(timerKey);
    }

    private void applyBuff(ShipAPI target, String buffKey) {
        target.setJitter(target, Color.YELLOW, 0.1f, 3, 5);
        MutableShipStatsAPI s = target.getMutableStats();
        s.getMaxSpeed().modifyFlat(buffKey, 15f);
        s.getZeroFluxSpeedBoost().modifyFlat(buffKey, -15f);
        s.getShieldDamageTakenMult().modifyMult(buffKey, 0.9f);
        s.getShieldUpkeepMult().modifyMult(buffKey, 0.75f);
        s.getPhaseCloakActivationCostBonus().modifyMult(buffKey, 0.75f);
        s.getPhaseCloakUpkeepCostBonus().modifyMult(buffKey, 0.8f);
        s.getCRLossPerSecondPercent().modifyMult(buffKey, 0.75f);
    }

    private void unapplyBuff(ShipAPI target, String buffKey) {
        MutableShipStatsAPI s = target.getMutableStats();
        s.getMaxSpeed().unmodify(buffKey);
        s.getZeroFluxSpeedBoost().unmodify(buffKey);
        s.getShieldDamageTakenMult().unmodify(buffKey);
        s.getShieldUpkeepMult().unmodify(buffKey);
        s.getPhaseCloakActivationCostBonus().unmodify(buffKey);
        s.getPhaseCloakUpkeepCostBonus().unmodify(buffKey);
        s.getCRLossPerSecondPercent().unmodify(buffKey);
    }

    @Override
    public StatusData getStatusData(int index, State state, float effectLevel) {
        if (index == 0) {
            return new StatusData("enhancing allies' performance", false);
        }
        return null;
    }
}
