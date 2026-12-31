package data.shipsystems.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.GuidedMissileAI;
import com.fs.starfarer.api.combat.MissileAIPlugin;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;
import org.magiclib.util.MagicRender;

import java.awt.Color;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ECM Relay Node (ae_ecm_relay) for the Clio ECM Frigate.
 *  - Jams hostile ships within 600su (750su while linked to an active Theseus) using additive
 *    stacking (capped at 5 overlapping Clios):
 *      -9% / -18% / -27% / -36% / -45% weapon & beam turn rate
 *      +12% / +24% / +36% / +48% / +60% max recoil & recoil per shot
 *      -0.09 / -0.18 / -0.27 / -0.36 / -0.45 autofire aim accuracy
 *  - Periodically breaks guidance locks on hostile missiles inside the field and has a chance
 *    to force premature detonation (8% solo, scaling up to 40% with 5 overlapping Clios).
 *  - When an allied ship running Sympathetic Subsystems (Theseus) is active within 2400su,
 *    renders a glowing blue data-link tether, expands the field to 750su, and relays the
 *    non-stacking aura from Clio.
 */
public class AEECMRelayStats extends BaseShipSystemScript {

    public static final String SYSTEM_ID = "ae_ecm_relay";
    public static final float RANGE = 600f;
    public static final float LINKED_RANGE = 750f;
    public static final float RELAY_LINK_RANGE = 2400f;
    private static final float RING_DIAMETER = 1249f;
    private static final float LINKED_RING_DIAMETER = 1561f;
    private static final float PULSE_START_DIAMETER = 140f;
    private static final float PULSE_GROWTH = 1110f;
    private static final float LINKED_PULSE_GROWTH = 1390f;
    private static final float MERGED_HALO_DIAMETER = 260f;

    public static final int MAX_JAM_STACKS = 5;
    private static final float TURN_RATE_PENALTY_PER_STACK = -9f;
    private static final float RECOIL_PENALTY_PER_STACK = 12f;
    private static final float AIM_ACCURACY_FLAT_PER_STACK = -0.09f;

    private static final float MISSILE_DEFLECT_SPEED = 55f;
    public static final float OVERLOAD_DETONATE_CHANCE_PER_STACK = 0.08f;

    private static final Color JAM_BOUNDARY_COLOR = new Color(85, 200, 255, 80);
    private static final Color LINKED_BOUNDARY_COLOR = new Color(110, 215, 255, 100);
    private static final Color JAM_PULSE_COLOR = new Color(95, 210, 255, 52);
    private static final Color JAM_JITTER_COLOR = new Color(90, 210, 255, 95);
    private static final Color TETHER_FRINGE_COLOR = new Color(75, 185, 255, 130);
    private static final Color TETHER_CORE_COLOR = new Color(190, 240, 255, 185);
    private static final Color SPOOF_SPARK_COLOR = new Color(130, 225, 255, 215);
    private static final Color OVERLOAD_FLASH_COLOR = new Color(255, 215, 125, 235);
    private static final Color OVERLOAD_RING_COLOR = new Color(125, 230, 255, 185);
    private static final Vector2f ZERO_VEL = new Vector2f();

    public static final String SHARED_JAM_KEY = "ae_ecm_relay_jam_shared";
    private static final String JAM_SOURCES_MAP_KEY = "ae_ecm_relay_jam_sources";
    private static final String JAMMED_SET_PREFIX = "ae_ecm_relay_enemies_";
    private static final String RELAYED_SET_PREFIX = "ae_ecm_relay_allies_";
    private static final String RING_TIMER_PREFIX = "ae_ecm_relay_ring_";
    private static final String PULSE_TIMER_PREFIX = "ae_ecm_relay_pulse_";
    private static final String SPOOF_TIMER_PREFIX = "ae_ecm_relay_spoof_";
    private static final String SPOOFED_MISSILES_KEY = "ae_ecm_relay_spoofed_global";
    private static final String DET_CHECKED_MISSILES_KEY = "ae_ecm_relay_det_tiers_global";
    private static final String RELAY_SOURCE_SUFFIX = "_relay";

    @SuppressWarnings("unchecked")
    private static Map<ShipAPI, Set<String>> getJamSourcesMap(CombatEngineAPI engine) {
        Object existing = engine.getCustomData().get(JAM_SOURCES_MAP_KEY);
        if (existing instanceof Map) {
            return (Map<ShipAPI, Set<String>>) existing;
        }
        Map<ShipAPI, Set<String>> map = new HashMap<>();
        engine.getCustomData().put(JAM_SOURCES_MAP_KEY, map);
        return map;
    }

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
        float hostRange = isLinked ? AESympatheticSubsystemsScript.getEffectiveRange(engine, host) : 0f;
        boolean mergedInsideHost = isLinked && ship.getLocation() != null && host.getLocation() != null
                && Misc.getDistance(ship.getLocation(), host.getLocation()) <= hostRange * 0.85f;
        float effectiveRange = isLinked ? LINKED_RANGE : RANGE;
        float ringDiameter = mergedInsideHost ? MERGED_HALO_DIAMETER : (isLinked ? LINKED_RING_DIAMETER : RING_DIAMETER);
        float pulseGrowth = isLinked ? LINKED_PULSE_GROWTH : PULSE_GROWTH;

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
                            new Vector2f(ringDiameter, ringDiameter),
                            new Vector2f(mergedInsideHost ? -12f : -50f, mergedInsideHost ? -12f : -50f),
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

            if (!mergedInsideHost) {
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
                                new Vector2f(pulseGrowth, pulseGrowth),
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
            }

            if (isLinked) {
                renderRelayTether(engine, ship, host);
            }
        }

        if (state == State.ACTIVE) {
            float dt = engine.getElapsedInLastFrame();

            // 1. Additive jamming on hostile ships inside effectiveRange (capped at 3 overlapping Clios)
            Set<ShipAPI> jammed = getSet(engine, JAMMED_SET_PREFIX + shipId);
            List<ShipAPI> enemies = AIUtils.getNearbyEnemies(ship, effectiveRange);
            Set<ShipAPI> currentEnemies = new HashSet<>(enemies);
            for (ShipAPI enemy : currentEnemies) {
                if (enemy != null && enemy.isAlive() && !enemy.isHulk()) {
                    applyJamSource(engine, enemy, shipId);
                }
            }
            jammed.removeIf(e -> {
                if (!currentEnemies.contains(e)) {
                    removeJamSource(engine, e, shipId);
                    return true;
                }
                return false;
            });
            jammed.addAll(currentEnemies);

            // 2. Frequently check hostile missiles inside effectiveRange (detTiers & spoofed prevent double-rolling)
            IntervalUtil spoofTimer = getTimer(engine, SPOOF_TIMER_PREFIX + shipId, 0.35f, 0.45f, false);
            spoofTimer.advance(dt);
            if (spoofTimer.intervalElapsed()) {
                disruptNearbyMissiles(engine, ship, effectiveRange);
            }

            // 3. Relay active Theseus's Sympathetic Subsystems aura (non-stacking)
            String relaySourceId = shipId + RELAY_SOURCE_SUFFIX;
            Set<ShipAPI> relayed = getSet(engine, RELAYED_SET_PREFIX + shipId);
            Set<ShipAPI> currentAllies = new HashSet<>();
            if (isLinked) {
                currentAllies.addAll(AIUtils.getNearbyAllies(ship, effectiveRange));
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

    /**
     * Counts active allied Clio relay nodes currently linked to host (within RELAY_LINK_RANGE).
     * Each linked Clio expands the host's Sympathetic Subsystems field by +90su (up to +450su at 5 Clios).
     */
    public static int countActiveLinkedRelays(CombatEngineAPI engine, ShipAPI host) {
        if (engine == null || host == null || host.getLocation() == null) {
            return 0;
        }
        int owner = host.getOwner();
        int count = 0;
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other == host || other.getOwner() != owner || !other.isAlive() || other.isHulk()
                    || other.getLocation() == null) {
                continue;
            }
            ShipSystemAPI sys = other.getSystem();
            if (sys == null || !SYSTEM_ID.equals(sys.getId()) || !sys.isActive()) {
                continue;
            }
            if (Misc.getDistance(other.getLocation(), host.getLocation()) <= RELAY_LINK_RANGE) {
                count++;
            }
        }
        return count;
    }

    private int countActiveRelaysCovering(CombatEngineAPI engine, int owner, Vector2f point) {
        int count = 0;
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other.getOwner() != owner || !other.isAlive() || other.isHulk()
                    || other.getLocation() == null) {
                continue;
            }
            ShipSystemAPI sys = other.getSystem();
            if (sys == null || !SYSTEM_ID.equals(sys.getId()) || !sys.isActive()) {
                continue;
            }
            float otherRange = AESympatheticSubsystemsScript.findActiveRelayHost(engine, other, RELAY_LINK_RANGE) != null
                    ? LINKED_RANGE
                    : RANGE;
            if (Misc.getDistance(other.getLocation(), point) <= otherRange + other.getCollisionRadius()) {
                count++;
            }
        }
        return count;
    }

    @SuppressWarnings("unchecked")
    private Map<MissileAPI, Integer> getDetTierMap(CombatEngineAPI engine) {
        Object existing = engine.getCustomData().get(DET_CHECKED_MISSILES_KEY);
        if (existing instanceof Map) {
            return (Map<MissileAPI, Integer>) existing;
        }
        Map<MissileAPI, Integer> map = new HashMap<>();
        engine.getCustomData().put(DET_CHECKED_MISSILES_KEY, map);
        return map;
    }

    private void disruptNearbyMissiles(CombatEngineAPI engine, ShipAPI ship, float effectiveRange) {
        Set<MissileAPI> spoofed = getSet(engine, SPOOFED_MISSILES_KEY);
        Map<MissileAPI, Integer> detTiers = getDetTierMap(engine);
        spoofed.removeIf(m -> m == null || !engine.isEntityInPlay(m) || m.isExpired());
        detTiers.keySet().removeIf(m -> m == null || !engine.isEntityInPlay(m) || m.isExpired());

        int owner = ship.getOwner();
        float maxDist = effectiveRange + ship.getCollisionRadius();
        for (MissileAPI m : engine.getMissiles()) {
            if (m == null || m.getOwner() == owner || m.isMine() || m.isFlare()
                    || m.isExpired() || m.isFizzling() || m.getLocation() == null) {
                continue;
            }
            if (Misc.getDistance(ship.getLocation(), m.getLocation()) > maxDist) {
                continue;
            }

            // Force early detonation: 8% solo, up to 40% across 5 overlapping Clios.
            // Tracks highest stack tier checked per missile so entering denser overlap rolls once more.
            int activeStacks = Math.min(MAX_JAM_STACKS, countActiveRelaysCovering(engine, owner, m.getLocation()));
            Integer prevObj = detTiers.get(m);
            int prevStacks = prevObj != null ? prevObj : 0;
            if (activeStacks > prevStacks) {
                detTiers.put(m, activeStacks);
                float chance = OVERLOAD_DETONATE_CHANCE_PER_STACK * (activeStacks - prevStacks);
                if (Math.random() < chance) {
                    Vector2f loc = new Vector2f(m.getLocation());
                    engine.removeEntity(m);
                    if (MagicRender.screenCheck(0.2f, loc)) {
                        engine.spawnExplosion(loc, ZERO_VEL, OVERLOAD_FLASH_COLOR, 75f, 0.38f);
                        engine.addHitParticle(loc, ZERO_VEL, 68f, 1.0f, 0.24f, OVERLOAD_FLASH_COLOR);
                        SpriteAPI ring = Global.getSettings().getSprite("AE_fx", "ae_effectcircle1");
                        if (ring != null) {
                            MagicRender.battlespace(
                                    ring,
                                    loc,
                                    new Vector2f(),
                                    new Vector2f(22f, 22f),
                                    new Vector2f(240f, 240f),
                                    0f,
                                    0f,
                                    OVERLOAD_RING_COLOR,
                                    true,
                                    0.02f,
                                    0.04f,
                                    0.22f
                            );
                        }
                    }
                    Global.getSoundPlayer().playSound("explosion_missile", 1.2f, 0.55f, loc, ZERO_VEL);
                    continue;
                }
            }

            // Standard guided missile lock break
            if (!m.isGuided() || spoofed.contains(m)) {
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

    private void applyJamSource(CombatEngineAPI engine, ShipAPI target, String sourceId) {
        Map<ShipAPI, Set<String>> map = getJamSourcesMap(engine);
        Set<String> sources = map.get(target);
        if (sources == null) {
            sources = new HashSet<>();
            map.put(target, sources);
        }
        sources.add(sourceId);
        int stacks = Math.min(MAX_JAM_STACKS, sources.size());
        applyJamStats(target, stacks);
    }

    private void removeJamSource(CombatEngineAPI engine, ShipAPI target, String sourceId) {
        if (target == null) {
            return;
        }
        Map<ShipAPI, Set<String>> map = getJamSourcesMap(engine);
        Set<String> sources = map.get(target);
        if (sources == null) {
            return;
        }
        sources.remove(sourceId);
        if (sources.isEmpty()) {
            map.remove(target);
            unapplyJamStats(target);
        } else {
            applyJamStats(target, Math.min(MAX_JAM_STACKS, sources.size()));
        }
    }

    private void applyJamStats(ShipAPI target, int stacks) {
        float jitterAlpha = Math.min(0.28f, 0.10f + 0.06f * stacks);
        target.setJitter(target, JAM_JITTER_COLOR, jitterAlpha, 2 + stacks, 2.5f + stacks);
        MutableShipStatsAPI s = target.getMutableStats();
        s.getWeaponTurnRateBonus().modifyPercent(SHARED_JAM_KEY, TURN_RATE_PENALTY_PER_STACK * stacks);
        s.getBeamWeaponTurnRateBonus().modifyPercent(SHARED_JAM_KEY, TURN_RATE_PENALTY_PER_STACK * stacks);
        s.getMaxRecoilMult().modifyPercent(SHARED_JAM_KEY, RECOIL_PENALTY_PER_STACK * stacks);
        s.getRecoilPerShotMult().modifyPercent(SHARED_JAM_KEY, RECOIL_PENALTY_PER_STACK * stacks);
        s.getAutofireAimAccuracy().modifyFlat(SHARED_JAM_KEY, AIM_ACCURACY_FLAT_PER_STACK * stacks);
    }

    private void unapplyJamStats(ShipAPI target) {
        MutableShipStatsAPI s = target.getMutableStats();
        s.getWeaponTurnRateBonus().unmodify(SHARED_JAM_KEY);
        s.getBeamWeaponTurnRateBonus().unmodify(SHARED_JAM_KEY);
        s.getMaxRecoilMult().unmodify(SHARED_JAM_KEY);
        s.getRecoilPerShotMult().unmodify(SHARED_JAM_KEY);
        s.getAutofireAimAccuracy().unmodify(SHARED_JAM_KEY);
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
        String relaySourceId = shipId + RELAY_SOURCE_SUFFIX;

        Object jammedObj = engine.getCustomData().remove(JAMMED_SET_PREFIX + shipId);
        if (jammedObj instanceof Set) {
            for (Object obj : (Set<?>) jammedObj) {
                if (obj instanceof ShipAPI) {
                    removeJamSource(engine, (ShipAPI) obj, shipId);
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
    }

    @Override
    public StatusData getStatusData(int index, State state, float effectLevel) {
        if (index == 0) {
            return new StatusData("jamming hostile fire-control", true);
        }
        return null;
    }
}
