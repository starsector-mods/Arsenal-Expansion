package data.shipsystems.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.GuidedMissileAI;
import com.fs.starfarer.api.combat.MissileAIPlugin;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;
import org.magiclib.util.MagicRender;

import java.awt.Color;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * ECM Relay Node (ae_ecm_relay) for the Clio ECM Frigate.
 *  - Jams hostile ships within 475su (slower turret tracking, higher recoil, worse autofire aim)
 *    and periodically breaks guidance locks on hostile missiles inside the jamming bubble.
 *  - When an allied ship running Sympathetic Subsystems (Theseus) is active within 2400su,
 *    renders a glowing cyan-gold data-link tether and relays the non-stacking aura from Clio.
 */
public class AEECMRelayStats extends BaseShipSystemScript {

    public static final float RANGE = 475f;
    public static final float RELAY_LINK_RANGE = 2400f;
    private static final float RING_DIAMETER = 989f;
    private static final float PULSE_START_DIAMETER = 130f;
    private static final float PULSE_GROWTH = 860f;

    private static final float TURN_RATE_MULT = 0.75f;
    private static final float RECOIL_MULT = 1.35f;
    private static final float AIM_ACCURACY_MULT = 0.75f;
    private static final float MISSILE_DEFLECT_SPEED = 55f;

    private static final Color JAM_BOUNDARY_COLOR = new Color(85, 200, 255, 80);
    private static final Color LINKED_BOUNDARY_COLOR = new Color(145, 225, 195, 92);
    private static final Color JAM_PULSE_COLOR = new Color(95, 210, 255, 48);
    private static final Color JAM_JITTER_COLOR = new Color(90, 210, 255, 95);
    private static final Color TETHER_FRINGE_COLOR = new Color(85, 215, 255, 120);
    private static final Color TETHER_CORE_COLOR = new Color(255, 230, 125, 165);
    private static final Color SPOOF_SPARK_COLOR = new Color(130, 225, 255, 215);
    private static final Vector2f ZERO_VEL = new Vector2f();

    private static final String JAM_KEY_PREFIX = "ae_ecm_relay_jam_";
    private static final String JAMMED_SET_PREFIX = "ae_ecm_relay_enemies_";
    private static final String RELAYED_SET_PREFIX = "ae_ecm_relay_allies_";
    private static final String RING_TIMER_PREFIX = "ae_ecm_relay_ring_";
    private static final String PULSE_TIMER_PREFIX = "ae_ecm_relay_pulse_";
    private static final String SPOOF_TIMER_PREFIX = "ae_ecm_relay_spoof_";
    private static final String SPOOFED_MISSILES_PREFIX = "ae_ecm_relay_missiles_";
    private static final String RELAY_SOURCE_SUFFIX = "_relay";

    @SuppressWarnings("unchecked")
    private <T> Set<T> getSet(CombatEngineAPI engine, String key) {
        Object existing = engine.getCustomData().get(key);
        if (existing instanceof Set) {
            return (Set<T>) existing;
        }
        Set<T> set = new HashSet<>();
        engine.getCustomData().put(key, set);
        return set;
    }

    private IntervalUtil getTimer(CombatEngineAPI engine, String key, float min, float max, boolean startReady) {
        Object existing = engine.getCustomData().get(key);
        if (existing instanceof IntervalUtil) {
            return (IntervalUtil) existing;
        }
        IntervalUtil timer = new IntervalUtil(min, max);
        if (startReady) {
            timer.forceIntervalElapsed();
        }
        engine.getCustomData().put(key, timer);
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
        String shipId = ship.getId();

        if (!ship.isAlive() || state == State.COOLDOWN || state == State.IDLE) {
            unapply(stats, id);
            return;
        }

        ShipAPI host = AESympatheticSubsystemsScript.findActiveRelayHost(engine, ship, RELAY_LINK_RANGE);
        boolean isLinked = host != null;

        if (state == State.ACTIVE || state == State.IN) {
            float dt = engine.getElapsedInLastFrame();
            IntervalUtil ringTimer = getTimer(engine, RING_TIMER_PREFIX + shipId, 0.85f, 0.95f, true);
            ringTimer.advance(dt);
            if (ringTimer.intervalElapsed() && MagicRender.screenCheck(0.15f, ship.getLocation())) {
                SpriteAPI ring = Global.getSettings().getSprite("AE_fx", "ae_effectcircle1");
                if (ring != null) {
                    MagicRender.objectspace(
                            ring,
                            ship,
                            new Vector2f(),
                            new Vector2f(),
                            new Vector2f(RING_DIAMETER, RING_DIAMETER),
                            new Vector2f(-40f, -40f),
                            0f,
                            24f,
                            false,
                            isLinked ? LINKED_BOUNDARY_COLOR : JAM_BOUNDARY_COLOR,
                            true,
                            0.35f,
                            0.25f,
                            0.55f,
                            true
                    );
                }
            }

            IntervalUtil pulseTimer = getTimer(engine, PULSE_TIMER_PREFIX + shipId, 1.05f, 1.20f, true);
            pulseTimer.advance(dt);
            if (pulseTimer.intervalElapsed() && MagicRender.screenCheck(0.15f, ship.getLocation())) {
                SpriteAPI ripple = Global.getSettings().getSprite("AE_fx", "ae_ring_ripple");
                if (ripple != null) {
                    MagicRender.objectspace(
                            ripple,
                            ship,
                            new Vector2f(),
                            new Vector2f(),
                            new Vector2f(PULSE_START_DIAMETER, PULSE_START_DIAMETER),
                            new Vector2f(PULSE_GROWTH, PULSE_GROWTH),
                            (float) Math.random() * 360f,
                            45f,
                            false,
                            JAM_PULSE_COLOR,
                            true,
                            0.18f,
                            0.12f,
                            0.75f,
                            true
                    );
                }
            }

            if (isLinked) {
                renderRelayTether(engine, ship, host);
            }
        }

        if (state == State.ACTIVE) {
            float dt = engine.getElapsedInLastFrame();
            String jamKey = JAM_KEY_PREFIX + shipId;

            // 1. Jam hostile ships inside 475su
            Set<ShipAPI> jammed = getSet(engine, JAMMED_SET_PREFIX + shipId);
            List<ShipAPI> enemies = AIUtils.getNearbyEnemies(ship, RANGE);
            Set<ShipAPI> currentEnemies = new HashSet<>(enemies);
            for (ShipAPI enemy : currentEnemies) {
                if (enemy != null && enemy.isAlive() && !enemy.isHulk()) {
                    applyJam(enemy, jamKey);
                }
            }
            jammed.removeIf(e -> {
                if (!currentEnemies.contains(e)) {
                    unapplyJam(e, jamKey);
                    return true;
                }
                return false;
            });
            jammed.addAll(currentEnemies);

            // 2. Periodically disrupt guided hostile missiles inside 475su
            IntervalUtil spoofTimer = getTimer(engine, SPOOF_TIMER_PREFIX + shipId, 2.0f, 2.4f, false);
            spoofTimer.advance(dt);
            if (spoofTimer.intervalElapsed()) {
                disruptNearbyMissiles(engine, ship, shipId);
            }

            // 3. Relay active Theseus's Sympathetic Subsystems aura (non-stacking)
            String relaySourceId = shipId + RELAY_SOURCE_SUFFIX;
            Set<ShipAPI> relayed = getSet(engine, RELAYED_SET_PREFIX + shipId);
            Set<ShipAPI> currentAllies = new HashSet<>();
            if (isLinked) {
                currentAllies.addAll(AIUtils.getNearbyAllies(ship, RANGE));
                for (ShipAPI ally : currentAllies) {
                    AESympatheticSubsystemsScript.applySympatheticBuff(engine, ally, relaySourceId);
                }
            }
            relayed.removeIf(a -> {
                if (!currentAllies.contains(a)) {
                    AESympatheticSubsystemsScript.removeSympatheticBuff(engine, a, relaySourceId);
                    return true;
                }
                return false;
            });
            relayed.addAll(currentAllies);
        }
    }

    private void renderRelayTether(CombatEngineAPI engine, ShipAPI clio, ShipAPI host) {
        if (clio.getLocation() == null || host.getLocation() == null) {
            return;
        }
        SpriteAPI beam = Global.getSettings().getSprite("AE_fx", "ae_link_beam");
        if (beam == null) {
            return;
        }
        Vector2f a = clio.getLocation();
        Vector2f b = host.getLocation();
        Vector2f mid = new Vector2f((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f);
        float dist = Misc.getDistance(a, b);
        if (dist < 10f) {
            return;
        }
        float angle = Misc.getAngleInDegrees(a, b);
        float pulse = 0.78f + 0.22f * (float) Math.sin(engine.getTotalElapsedTime(false) * 6.0);
        Color fringe = Misc.scaleAlpha(TETHER_FRINGE_COLOR, pulse);
        Color core = Misc.scaleAlpha(TETHER_CORE_COLOR, pulse);

        MagicRender.singleframe(beam, mid, new Vector2f(dist, 12f), angle, fringe, true);
        MagicRender.singleframe(beam, mid, new Vector2f(dist, 4.5f), angle, core, true);
    }

    private void disruptNearbyMissiles(CombatEngineAPI engine, ShipAPI ship, String shipId) {
        Set<MissileAPI> spoofed = getSet(engine, SPOOFED_MISSILES_PREFIX + shipId);
        spoofed.removeIf(m -> m == null || !engine.isEntityInPlay(m) || m.isExpired());

        int owner = ship.getOwner();
        float maxDist = RANGE + ship.getCollisionRadius();
        for (MissileAPI m : engine.getMissiles()) {
            if (m == null || m.getOwner() == owner || m.isMine() || m.isFlare()
                    || m.isExpired() || m.isFizzling() || !m.isGuided() || spoofed.contains(m)) {
                continue;
            }
            if (Misc.getDistance(ship.getLocation(), m.getLocation()) > maxDist) {
                continue;
            }
            MissileAIPlugin ai = m.getUnwrappedMissileAI();
            if (ai instanceof GuidedMissileAI) {
                GuidedMissileAI guided = (GuidedMissileAI) ai;
                if (guided.getTarget() != null) {
                    guided.setTarget(null);
                    float deflectAngle = m.getFacing() + (Math.random() < 0.5 ? 90f : -90f);
                    Vector2f nudge = Misc.getUnitVectorAtDegreeAngle(deflectAngle);
                    nudge.scale(MISSILE_DEFLECT_SPEED);
                    if (m.getVelocity() != null) {
                        Vector2f.add(m.getVelocity(), nudge, m.getVelocity());
                    }
                    spoofed.add(m);
                    if (MagicRender.screenCheck(0.15f, m.getLocation())) {
                        engine.addHitParticle(m.getLocation(), ZERO_VEL, 26f, 0.85f, 0.18f, SPOOF_SPARK_COLOR);
                    }
                }
            }
        }
    }

    private void applyJam(ShipAPI target, String jamKey) {
        target.setJitter(target, JAM_JITTER_COLOR, 0.14f, 2, 3f);
        MutableShipStatsAPI s = target.getMutableStats();
        s.getWeaponTurnRateBonus().modifyMult(jamKey, TURN_RATE_MULT);
        s.getBeamWeaponTurnRateBonus().modifyMult(jamKey, TURN_RATE_MULT);
        s.getMaxRecoilMult().modifyMult(jamKey, RECOIL_MULT);
        s.getRecoilPerShotMult().modifyMult(jamKey, RECOIL_MULT);
        s.getAutofireAimAccuracy().modifyMult(jamKey, AIM_ACCURACY_MULT);
    }

    private void unapplyJam(ShipAPI target, String jamKey) {
        if (target == null) {
            return;
        }
        MutableShipStatsAPI s = target.getMutableStats();
        s.getWeaponTurnRateBonus().unmodify(jamKey);
        s.getBeamWeaponTurnRateBonus().unmodify(jamKey);
        s.getMaxRecoilMult().unmodify(jamKey);
        s.getRecoilPerShotMult().unmodify(jamKey);
        s.getAutofireAimAccuracy().unmodify(jamKey);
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
        String shipId = ship.getId();
        String jamKey = JAM_KEY_PREFIX + shipId;
        String relaySourceId = shipId + RELAY_SOURCE_SUFFIX;

        Object jammedObj = engine.getCustomData().remove(JAMMED_SET_PREFIX + shipId);
        if (jammedObj instanceof Set) {
            for (Object obj : (Set<?>) jammedObj) {
                if (obj instanceof ShipAPI) {
                    unapplyJam((ShipAPI) obj, jamKey);
                }
            }
        }

        Object relayedObj = engine.getCustomData().remove(RELAYED_SET_PREFIX + shipId);
        if (relayedObj instanceof Set) {
            for (Object obj : (Set<?>) relayedObj) {
                if (obj instanceof ShipAPI) {
                    AESympatheticSubsystemsScript.removeSympatheticBuff(engine, (ShipAPI) obj, relaySourceId);
                }
            }
        }

        engine.getCustomData().remove(RING_TIMER_PREFIX + shipId);
        engine.getCustomData().remove(PULSE_TIMER_PREFIX + shipId);
        engine.getCustomData().remove(SPOOF_TIMER_PREFIX + shipId);
        engine.getCustomData().remove(SPOOFED_MISSILES_PREFIX + shipId);
    }

    @Override
    public StatusData getStatusData(int index, State state, float effectLevel) {
        if (index == 0) {
            return new StatusData("jamming hostile fire-control", true);
        }
        return null;
    }
}
