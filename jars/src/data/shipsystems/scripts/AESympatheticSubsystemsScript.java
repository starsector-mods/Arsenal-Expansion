// Adapted from Tartiflette's area buff ship system pattern
package data.shipsystems.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import org.lwjgl.util.vector.Vector2f;
import org.magiclib.util.MagicRender;

import java.awt.Color;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Sympathetic Subsystems (ae_sympatheticsystems) for the Theseus Command Battlecruiser.
 *  - Fleetwide command link (same side, map-wide, non-stacking by max tier):
 *    +2.5% base, +0.5% per linked Clio up to +5.0% at 5 Clios (speed, turn rate,
 *    flux dissipation, shield damage/upkeep, phase activation/upkeep, and CR loss).
 *  - Local dome (950su + 65su per linked Clio, up to 1275su): when >= 1 Clio is linked,
 *    hostile guided missiles entering the dome can overload and detonate (20% -> 40%).
 */
public class AESympatheticSubsystemsScript extends BaseShipSystemScript {

    public static final String SYSTEM_ID = "ae_sympatheticsystems";
    public static final float RANGE = 950f;
    public static final float RANGE_PER_LINKED_CLIO = 65f;
    public static final int MAX_LINKED_CLIOS = 5;
    public static final float FLEET_BASE_PCT = 2.5f;
    public static final float FLEET_STEP_PCT = 0.5f;
    public static final int DETONATE_BASE_PCT = 15;
    public static final int DETONATE_STEP_PCT = 5;
    private static final float RING_SPRITE_RATIO = 512f / 492f;
    private static final float PULSE_START_DIAMETER = 260f;
    private static final Color BOUNDARY_COLOR = new Color(85, 190, 255, 90);
    private static final Color PULSE_COLOR = new Color(105, 210, 255, 55);
    private static final Color LINK_JITTER_COLOR = new Color(100, 205, 255, 115);

    public static final String SHARED_BUFF_KEY = "ae_sympathetic_subsystems_buff";
    private static final String SOURCES_MAP_KEY = "ae_symp_sources_map";
    private static final String BUFF_PREFIX = "sympatheticsubsystems_";
    private static final String STATUS_KEY = "ae_symp_link_status";
    private static final String RING_TIMER_PREFIX = "ae_symp_ring_";
    private static final String PULSE_TIMER_PREFIX = "ae_symp_pulse_";
    private static final String MISSILE_TIMER_PREFIX = "ae_symp_msl_";
    private static final String VIS_RANGE_PREFIX = "ae_symp_vis_range_";

    @SuppressWarnings("unchecked")
    private static Map<ShipAPI, Map<String, Float>> getSourcesMap(CombatEngineAPI engine) {
        Object existing = engine.getCustomData().get(SOURCES_MAP_KEY);
        if (existing instanceof Map) {
            return (Map<ShipAPI, Map<String, Float>>) existing;
        }
        Map<ShipAPI, Map<String, Float>> map = new HashMap<>();
        engine.getCustomData().put(SOURCES_MAP_KEY, map);
        return map;
    }

    public static void applySympatheticBuff(CombatEngineAPI engine, ShipAPI target, String sourceId, int linkedClios) {
        int clamped = Math.max(0, Math.min(MAX_LINKED_CLIOS, linkedClios));
        applySympatheticBuffPct(engine, target, sourceId, FLEET_BASE_PCT + FLEET_STEP_PCT * clamped);
    }

    public static void applySympatheticBuffPct(CombatEngineAPI engine, ShipAPI target, String sourceId, float pct) {
        if (engine == null || target == null || sourceId == null || !target.isAlive()) {
            return;
        }
        Map<ShipAPI, Map<String, Float>> map = getSourcesMap(engine);
        Map<String, Float> sources = map.computeIfAbsent(target, k -> new HashMap<>());
        Float prev = sources.put(sourceId, pct);
        float bestPct = maxPct(sources);
        if (prev == null || Math.abs(prev - pct) > 0.001f || Math.abs(bestPct - pct) < 0.001f) {
            applyBuffStats(target, bestPct);
        }
    }

    public static void removeSympatheticBuff(CombatEngineAPI engine, ShipAPI target, String sourceId) {
        if (engine == null || target == null || sourceId == null) {
            return;
        }
        Map<ShipAPI, Map<String, Float>> map = getSourcesMap(engine);
        Map<String, Float> sources = map.get(target);
        if (sources == null || sources.remove(sourceId) == null) {
            return;
        }
        if (sources.isEmpty()) {
            map.remove(target);
            unapplyBuffStats(target);
        } else {
            applyBuffStats(target, maxPct(sources));
        }
    }

    private static float maxPct(Map<String, Float> sources) {
        float best = 0f;
        for (float pct : sources.values()) {
            if (pct > best) best = pct;
        }
        return best;
    }

    /**
     * Effective aura range including merged extension from active linked Clios (+65su each, max +325su at 5 Clios).
     */
    public static float getEffectiveRange(CombatEngineAPI engine, ShipAPI host) {
        int linked = AEECMRelayStats.countActiveLinkedRelays(engine, host);
        return RANGE + Math.min(MAX_LINKED_CLIOS, linked) * RANGE_PER_LINKED_CLIO;
    }

    /**
     * Returns the nearest allied ship within maxDist actively running Sympathetic Subsystems,
     * used by Clio's ECM Relay Node to extend the aura forward.
     */
    public static ShipAPI findActiveRelayHost(CombatEngineAPI engine, ShipAPI relayShip, float maxDist) {
        if (engine == null || relayShip == null) {
            return null;
        }
        int owner = relayShip.getOwner();
        ShipAPI best = null;
        float bestDist = Float.MAX_VALUE;
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other == relayShip || other.getOwner() != owner
                    || !other.isAlive() || other.isHulk()) {
                continue;
            }
            ShipSystemAPI sys = other.getSystem();
            if (sys == null || !SYSTEM_ID.equals(sys.getId()) || !sys.isActive()) {
                continue;
            }
            float dist = Misc.getDistance(relayShip.getLocation(), other.getLocation());
            if (dist <= maxDist && dist < bestDist) {
                bestDist = dist;
                best = other;
            }
        }
        return best;
    }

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

    private IntervalUtil getTimer(CombatEngineAPI engine, String timerKey, float minInterval, float maxInterval) {
        Object existing = engine.getCustomData().get(timerKey);
        if (existing instanceof IntervalUtil) {
            return (IntervalUtil) existing;
        }
        IntervalUtil timer = new IntervalUtil(minInterval, maxInterval);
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
        String sourceId = ship.getId();
        String buffKey = BUFF_PREFIX + sourceId;
        String timerKey = RING_TIMER_PREFIX + sourceId;
        String pulseKey = PULSE_TIMER_PREFIX + sourceId;

        if (!ship.isAlive() || state == State.COOLDOWN || state == State.IDLE) {
            unapply(stats, id);
            return;
        }

        float dt = engine.getElapsedInLastFrame();
        int linkedClios = Math.min(MAX_LINKED_CLIOS, AEECMRelayStats.countActiveLinkedRelays(engine, ship));
        float effectiveRange = RANGE + linkedClios * RANGE_PER_LINKED_CLIO;
        String visRangeKey = VIS_RANGE_PREFIX + sourceId;
        Object prevRangeObj = engine.getCustomData().get(visRangeKey);
        float visRange = prevRangeObj instanceof Float ? (Float) prevRangeObj : effectiveRange;
        visRange += (effectiveRange - visRange) * (1f - (float) Math.exp(-5.0 * dt));
        engine.getCustomData().put(visRangeKey, visRange);

        float ringDiameter = visRange * 2f * RING_SPRITE_RATIO;
        float pulseGrowth = (visRange * 2f - PULSE_START_DIAMETER) * 1.04f;
        float alphaScale = Math.max(0f, Math.min(1f, effectLevel));

        if (state == State.ACTIVE || state == State.IN || state == State.OUT) {
            IntervalUtil ringTimer = getTimer(engine, timerKey, 0.85f, 0.95f);
            ringTimer.advance(dt);
            if (ringTimer.intervalElapsed() && alphaScale > 0.05f && MagicRender.screenCheck(0.15f, ship.getLocation())) {
                SpriteAPI boundarySprite = Global.getSettings().getSprite("AE_fx", "ae_effectcircle1");
                if (boundarySprite != null) {
                    MagicRender.objectspace(
                            boundarySprite,
                            ship,
                            new Vector2f(),
                            new Vector2f(),
                            new Vector2f(ringDiameter, ringDiameter),
                            new Vector2f(-60f, -60f),
                            0f,
                            18f,
                            false,
                            Misc.scaleAlpha(BOUNDARY_COLOR, alphaScale),
                            true,
                            0.35f,
                            0.25f,
                            0.55f,
                            true
                    );
                }
            }

            IntervalUtil pulseTimer = getTimer(engine, pulseKey, 1.05f, 1.20f);
            pulseTimer.advance(dt);
            if (pulseTimer.intervalElapsed() && alphaScale > 0.05f && MagicRender.screenCheck(0.15f, ship.getLocation())) {
                SpriteAPI pulseSprite = Global.getSettings().getSprite("AE_fx", "ae_ring_ripple");
                if (pulseSprite != null) {
                    float startAngle = (float) Math.random() * 360f;
                    MagicRender.objectspace(
                            pulseSprite,
                            ship,
                            new Vector2f(),
                            new Vector2f(),
                            new Vector2f(PULSE_START_DIAMETER, PULSE_START_DIAMETER),
                            new Vector2f(pulseGrowth, pulseGrowth),
                            startAngle,
                            35f,
                            false,
                            Misc.scaleAlpha(PULSE_COLOR, alphaScale),
                            true,
                            0.18f,
                            0.12f,
                            0.75f,
                            true
                    );
                }
            }
        }

        if (state == State.ACTIVE) {
            float fleetPct = FLEET_BASE_PCT + FLEET_STEP_PCT * linkedClios;
            if (ship == engine.getPlayerShip()) {
                ShipSystemAPI sys = ship.getSystem();
                String icon = sys != null ? sys.getSpecAPI().getIconSpriteName() : null;
                String title = sys != null ? sys.getDisplayName() : "Sympathetic Subsystems";
                String pctStr = (fleetPct == Math.floor(fleetPct))
                        ? String.valueOf((int) fleetPct)
                        : String.format("%.1f", fleetPct);
                String msg;
                if (linkedClios >= 1) {
                    int chancePct = DETONATE_BASE_PCT + DETONATE_STEP_PCT * linkedClios;
                    msg = "Fleetwide +" + pctStr + "% | " + linkedClios + " Clio(s) - " + chancePct + "% guided overload";
                } else {
                    msg = "Fleetwide +" + pctStr + "% | Link Clios for missile overload";
                }
                engine.maintainStatusForPlayerShip(STATUS_KEY, icon, title, msg, false);
            }
            Set<ShipAPI> buffed = getBuffedSet(engine, buffKey);
            int owner = ship.getOwner();
            Set<ShipAPI> current = new HashSet<>();
            for (ShipAPI other : engine.getShips()) {
                if (other == null || other == ship || other.getOwner() != owner
                        || !other.isAlive() || other.isHulk()
                        || other.isFighter() || other.isDrone() || other.isShuttlePod()) {
                    continue;
                }
                current.add(other);
                applySympatheticBuff(engine, other, sourceId, linkedClios);
                if (other.getLocation() != null && ship.getLocation() != null
                        && Misc.getDistance(ship.getLocation(), other.getLocation()) <= effectiveRange + other.getCollisionRadius()) {
                    other.setJitter(other, LINK_JITTER_COLOR, 0.14f, 2, 3.0f);
                }
            }

            buffed.removeIf(s -> {
                if (!current.contains(s)) {
                    removeSympatheticBuff(engine, s, sourceId);
                    return true;
                }
                return false;
            });

            buffed.addAll(current);

            if (linkedClios >= 1) {
                IntervalUtil mslTimer = getTimer(engine, MISSILE_TIMER_PREFIX + sourceId, 0.12f, 0.18f);
                mslTimer.advance(dt);
                if (mslTimer.intervalElapsed()) {
                    overloadHostileMissiles(engine, ship, effectiveRange, linkedClios);
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void overloadHostileMissiles(CombatEngineAPI engine, ShipAPI ship, float range, int linkedClios) {
        Object o = engine.getCustomData().get(AEECMRelayStats.DET_TIERS_KEY);
        Map<MissileAPI, Integer> detTiers;
        if (o instanceof Map) {
            detTiers = (Map<MissileAPI, Integer>) o;
        } else {
            detTiers = new HashMap<>();
            engine.getCustomData().put(AEECMRelayStats.DET_TIERS_KEY, detTiers);
        }
        Object so = engine.getCustomData().get(AEECMRelayStats.SPOOFED_KEY);
        Set<MissileAPI> spoofed;
        if (so instanceof Set) {
            spoofed = (Set<MissileAPI>) so;
        } else {
            spoofed = new HashSet<>();
            engine.getCustomData().put(AEECMRelayStats.SPOOFED_KEY, spoofed);
        }
        detTiers.keySet().removeIf(m -> m == null || !engine.isEntityInPlay(m) || m.isExpired());
        spoofed.removeIf(m -> m == null || !engine.isEntityInPlay(m) || m.isExpired());

        int owner = ship.getOwner();
        float maxDist = range + ship.getCollisionRadius();
        int chancePct = DETONATE_BASE_PCT + DETONATE_STEP_PCT * linkedClios; // 20% at 1 Clio, +5% each up to 40% at 5
        for (MissileAPI m : engine.getMissiles()) {
            if (m == null || m.getOwner() == owner || !m.isGuided() || m.isMine() || m.isFlare()
                    || m.isExpired() || m.isFizzling() || m.getLocation() == null
                    || "ae_pulse_rocket".equals(m.getProjectileSpecId())
                    || Misc.getDistance(ship.getLocation(), m.getLocation()) > maxDist) {
                continue;
            }
            int prevPct = detTiers.getOrDefault(m, 0);
            if (chancePct > prevPct) {
                detTiers.put(m, chancePct);
                if (Math.random() < (chancePct - prevPct) * 0.01f) {
                    AEECMRelayStats.detonateMissile(engine, ship, m);
                    continue;
                }
            }
            AEECMRelayStats.spoofMissile(engine, ship, m, spoofed, LINK_JITTER_COLOR, 110f);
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
        String sourceId = ship.getId();
        String buffKey = BUFF_PREFIX + sourceId;
        String timerKey = RING_TIMER_PREFIX + sourceId;
        String pulseKey = PULSE_TIMER_PREFIX + sourceId;

        Object existing = engine.getCustomData().remove(buffKey);
        if (existing instanceof Set) {
            for (Object obj : (Set<?>) existing) {
                if (obj instanceof ShipAPI) {
                    removeSympatheticBuff(engine, (ShipAPI) obj, sourceId);
                }
            }
        }
        engine.getCustomData().remove(timerKey);
        engine.getCustomData().remove(pulseKey);
        engine.getCustomData().remove(MISSILE_TIMER_PREFIX + sourceId);
        engine.getCustomData().remove(VIS_RANGE_PREFIX + sourceId);
    }

    private static void applyBuffStats(ShipAPI target, float pct) {
        float mult = 1f - pct * 0.01f;
        MutableShipStatsAPI s = target.getMutableStats();
        s.getMaxSpeed().modifyPercent(SHARED_BUFF_KEY, pct);
        s.getMaxTurnRate().modifyPercent(SHARED_BUFF_KEY, pct);
        s.getFluxDissipation().modifyPercent(SHARED_BUFF_KEY, pct);
        s.getShieldDamageTakenMult().modifyMult(SHARED_BUFF_KEY, mult);
        s.getShieldUpkeepMult().modifyMult(SHARED_BUFF_KEY, mult);
        s.getPhaseCloakActivationCostBonus().modifyMult(SHARED_BUFF_KEY, mult);
        s.getPhaseCloakUpkeepCostBonus().modifyMult(SHARED_BUFF_KEY, mult);
        s.getCRLossPerSecondPercent().modifyMult(SHARED_BUFF_KEY, mult);
    }

    private static void unapplyBuffStats(ShipAPI target) {
        MutableShipStatsAPI s = target.getMutableStats();
        s.getMaxSpeed().unmodify(SHARED_BUFF_KEY);
        s.getMaxTurnRate().unmodify(SHARED_BUFF_KEY);
        s.getFluxDissipation().unmodify(SHARED_BUFF_KEY);
        s.getShieldDamageTakenMult().unmodify(SHARED_BUFF_KEY);
        s.getShieldUpkeepMult().unmodify(SHARED_BUFF_KEY);
        s.getPhaseCloakActivationCostBonus().unmodify(SHARED_BUFF_KEY);
        s.getPhaseCloakUpkeepCostBonus().unmodify(SHARED_BUFF_KEY);
        s.getCRLossPerSecondPercent().unmodify(SHARED_BUFF_KEY);
    }

    @Override
    public StatusData getStatusData(int index, State state, float effectLevel) {
        if (index == 0) {
            return new StatusData("broadcasting fleet command link", false);
        }
        return null;
    }
}
