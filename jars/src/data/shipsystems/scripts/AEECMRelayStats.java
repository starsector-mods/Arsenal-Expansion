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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ECM Relay Node (ae_ecm_relay) for the Clio ECM Frigate.
 *  - Detached (standalone): projects a 600su jamming & missile-disruption field using additive
 *    stacking (capped at 5 overlapping Clios):
 *      -6% / -12% / -18% / -24% / -30% weapon & beam turn rate
 *      +8% / +16% / +24% / +32% / +40% max recoil & recoil per shot
 *      -0.06 / -0.12 / -0.18 / -0.24 / -0.30 autofire aim accuracy
 *      5% -> 25% chance to force hostile missiles to detonate early (safe visual burst)
 *  - Attached (within 1600su of an active Theseus): Clio drops its own main aura entirely,
 *    renders a tight relay halo and blue data-link tether, and channels its power into
 *    expanding Theseus's Sympathetic Subsystems aura (+65su per Clio, up to 1275su at 5).
 */
public class AEECMRelayStats extends BaseShipSystemScript {

    public static final String SYSTEM_ID = "ae_ecm_relay";
    public static final float RANGE = 600f;
    public static final float RELAY_LINK_RANGE = 1600f;
    public static final int MAX_JAM_STACKS = 5;
    public static final float OVERLOAD_DETONATE_CHANCE_PER_STACK = 0.05f;
    public static final String SHARED_JAM_KEY = "ae_ecm_relay_jam_shared";

    private static final String ENGINE_STATE_KEY = "ae_ecm_relay_state";

    private static final float RING_DIAMETER = 1249f;
    private static final float RING_SHRINK_DETACHED = -50f;
    private static final float RING_SHRINK_LINKED = -12f;
    private static final float PULSE_START_DIAMETER = 140f;
    private static final float PULSE_GROWTH = 1110f;
    private static final float MERGED_HALO_DIAMETER = 220f;
    private static final float LINK_BLEND_SPEED = 6.0f;

    private static final float TURN_RATE_PENALTY_PER_STACK = -6f;
    private static final float RECOIL_PENALTY_PER_STACK = 8f;
    private static final float AIM_ACCURACY_FLAT_PER_STACK = -0.06f;
    private static final float MISSILE_DEFLECT_SPEED = 55f;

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

    private static final class EngineState {
        final Map<String, RelayState> relays = new HashMap<>();
        final Map<ShipAPI, Set<String>> jamSources = new HashMap<>();
        final Set<MissileAPI> spoofedMissiles = new HashSet<>();
        final Map<MissileAPI, Integer> detTiers = new HashMap<>();
    }

    private static final class RelayState {
        final Set<ShipAPI> jammedEnemies = new HashSet<>();
        final IntervalUtil ringTimer = readyTimer(0.85f, 0.95f);
        final IntervalUtil pulseTimer = readyTimer(1.05f, 1.20f);
        final IntervalUtil spoofTimer = new IntervalUtil(0.35f, 0.45f);
        float linkBlend;
        boolean blendInitialized;
        ShipAPI lastHost;
    }

    private static IntervalUtil readyTimer(float min, float max) {
        IntervalUtil timer = new IntervalUtil(min, max);
        timer.forceIntervalElapsed();
        return timer;
    }

    private static EngineState getEngineState(CombatEngineAPI engine) {
        Object existing = engine.getCustomData().get(ENGINE_STATE_KEY);
        if (existing instanceof EngineState) {
            return (EngineState) existing;
        }
        EngineState state = new EngineState();
        engine.getCustomData().put(ENGINE_STATE_KEY, state);
        return state;
    }

    private static RelayState getRelayState(EngineState es, String shipId) {
        RelayState rs = es.relays.get(shipId);
        if (rs == null) {
            rs = new RelayState();
            es.relays.put(shipId, rs);
        }
        return rs;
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
        if (!ship.isAlive() || state == State.COOLDOWN || state == State.IDLE) {
            unapply(stats, id);
            return;
        }

        float dt = engine.getElapsedInLastFrame();
        String shipId = ship.getId();
        EngineState es = getEngineState(engine);
        RelayState rs = getRelayState(es, shipId);

        ShipAPI host = AESympatheticSubsystemsScript.findActiveRelayHost(engine, ship, RELAY_LINK_RANGE);
        boolean isLinked = host != null;

        float easeBlend = updateLinkBlend(rs, host, dt);
        float sysAlpha = clamp01(effectLevel);
        if (state == State.ACTIVE || state == State.IN || state == State.OUT) {
            renderAura(engine, ship, rs, easeBlend, sysAlpha, dt);
        }

        if (state != State.ACTIVE) {
            return;
        }

        if (isLinked) {
            // Attached to Theseus: Clio drops its own main aura and feeds Theseus's radius instead
            clearJammedEnemies(es, rs, shipId);
            return;
        }

        updateJammingAura(engine, es, rs, ship, shipId, dt);
    }

    private float updateLinkBlend(RelayState rs, ShipAPI host, float dt) {
        boolean isLinked = host != null;
        float target = isLinked ? 1f : 0f;
        if (!rs.blendInitialized) {
            rs.linkBlend = target;
            rs.blendInitialized = true;
        } else {
            rs.linkBlend += (target - rs.linkBlend) * (1f - (float) Math.exp(-LINK_BLEND_SPEED * dt));
            if (rs.linkBlend < 0.005f) rs.linkBlend = 0f;
            if (rs.linkBlend > 0.995f) rs.linkBlend = 1f;
        }

        if (isLinked) {
            rs.lastHost = host;
        } else if (rs.linkBlend <= 0.01f || (rs.lastHost != null && (!rs.lastHost.isAlive() || rs.lastHost.isHulk()))) {
            rs.lastHost = null;
        }

        float t = rs.linkBlend;
        return t * t * (3f - 2f * t);
    }

    private void renderAura(CombatEngineAPI engine, ShipAPI ship, RelayState rs, float easeBlend, float sysAlpha, float dt) {
        float ringDia = lerp(RING_DIAMETER, MERGED_HALO_DIAMETER, easeBlend);
        float shrink = lerp(RING_SHRINK_DETACHED, RING_SHRINK_LINKED, easeBlend);
        Color ringColor = Misc.scaleAlpha(lerpColor(JAM_BOUNDARY_COLOR, LINKED_BOUNDARY_COLOR, easeBlend), sysAlpha);

        rs.ringTimer.advance(dt);
        if (rs.ringTimer.intervalElapsed() && sysAlpha > 0.05f && MagicRender.screenCheck(0.15f, ship.getLocation())) {
            SpriteAPI ring = Global.getSettings().getSprite("AE_fx", "ae_effectcircle1");
            if (ring != null) {
                MagicRender.objectspace(
                        ring, ship, new Vector2f(), new Vector2f(),
                        new Vector2f(ringDia, ringDia),
                        new Vector2f(shrink, shrink),
                        0f, 24f, false, ringColor, true,
                        0.35f, 0.25f, 0.55f, true
                );
            }
        }

        float pulseAlpha = (1f - easeBlend) * sysAlpha;
        if (pulseAlpha > 0.05f) {
            rs.pulseTimer.advance(dt);
            if (rs.pulseTimer.intervalElapsed() && MagicRender.screenCheck(0.15f, ship.getLocation())) {
                SpriteAPI ripple = Global.getSettings().getSprite("AE_fx", "ae_ring_ripple");
                if (ripple != null) {
                    MagicRender.objectspace(
                            ripple, ship, new Vector2f(), new Vector2f(),
                            new Vector2f(PULSE_START_DIAMETER, PULSE_START_DIAMETER),
                            new Vector2f(PULSE_GROWTH, PULSE_GROWTH),
                            (float) Math.random() * 360f, 45f, false,
                            Misc.scaleAlpha(JAM_PULSE_COLOR, pulseAlpha), true,
                            0.18f, 0.12f, 0.75f, true
                    );
                }
            }
        }

        float tetherAlpha = easeBlend * sysAlpha;
        if (rs.lastHost != null && tetherAlpha > 0.02f) {
            renderRelayTether(engine, ship, rs.lastHost, tetherAlpha);
        }
    }

    private void renderRelayTether(CombatEngineAPI engine, ShipAPI clio, ShipAPI host, float alpha) {
        if (clio.getLocation() == null || host.getLocation() == null) {
            return;
        }
        SpriteAPI beam = Global.getSettings().getSprite("AE_fx", "ae_link_beam");
        if (beam == null) {
            return;
        }
        Vector2f a = clio.getLocation();
        Vector2f b = host.getLocation();
        float dist = Misc.getDistance(a, b);
        if (dist < 10f) {
            return;
        }
        Vector2f mid = new Vector2f((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f);
        float angle = Misc.getAngleInDegrees(a, b);
        float pulse = (0.78f + 0.22f * (float) Math.sin(engine.getTotalElapsedTime(false) * 6.0)) * alpha;

        MagicRender.singleframe(beam, mid, new Vector2f(dist, 12f), angle, Misc.scaleAlpha(TETHER_FRINGE_COLOR, pulse), true);
        MagicRender.singleframe(beam, mid, new Vector2f(dist, 4.5f), angle, Misc.scaleAlpha(TETHER_CORE_COLOR, pulse), true);
    }

    private void updateJammingAura(CombatEngineAPI engine, EngineState es, RelayState rs, ShipAPI ship, String shipId, float dt) {
        Set<ShipAPI> currentEnemies = new HashSet<>();
        for (ShipAPI enemy : AIUtils.getNearbyEnemies(ship, RANGE)) {
            if (enemy != null && enemy.isAlive() && !enemy.isHulk()) {
                currentEnemies.add(enemy);
                applyJamSource(es, enemy, shipId);
            }
        }
        rs.jammedEnemies.removeIf(e -> {
            if (!currentEnemies.contains(e)) {
                removeJamSource(es, e, shipId);
                return true;
            }
            return false;
        });
        rs.jammedEnemies.addAll(currentEnemies);

        rs.spoofTimer.advance(dt);
        if (rs.spoofTimer.intervalElapsed()) {
            disruptNearbyMissiles(engine, es, ship);
        }
    }

    /**
     * Counts active allied Clio relay nodes currently linked to host (within RELAY_LINK_RANGE).
     * Each linked Clio expands the host's Sympathetic Subsystems field by +65su (up to +325su at 5 Clios).
     */
    public static int countActiveLinkedRelays(CombatEngineAPI engine, ShipAPI host) {
        if (engine == null || host == null || host.getLocation() == null) {
            return 0;
        }
        int owner = host.getOwner();
        int count = 0;
        for (ShipAPI other : engine.getShips()) {
            if (other != host && isActiveRelay(other, owner)
                    && Misc.getDistance(other.getLocation(), host.getLocation()) <= RELAY_LINK_RANGE) {
                count++;
            }
        }
        return count;
    }

    private static boolean isActiveRelay(ShipAPI ship, int owner) {
        if (ship == null || ship.getOwner() != owner || !ship.isAlive() || ship.isHulk() || ship.getLocation() == null) {
            return false;
        }
        ShipSystemAPI sys = ship.getSystem();
        return sys != null && SYSTEM_ID.equals(sys.getId()) && sys.isActive();
    }

    private static List<ShipAPI> collectDetachedRelays(CombatEngineAPI engine, int owner) {
        List<ShipAPI> detached = new ArrayList<>();
        for (ShipAPI other : engine.getShips()) {
            if (isActiveRelay(other, owner)
                    && AESympatheticSubsystemsScript.findActiveRelayHost(engine, other, RELAY_LINK_RANGE) == null) {
                detached.add(other);
            }
        }
        return detached;
    }

    private static int countCoveringRelays(List<ShipAPI> detachedRelays, Vector2f point) {
        int count = 0;
        for (ShipAPI relay : detachedRelays) {
            if (Misc.getDistance(relay.getLocation(), point) <= RANGE + relay.getCollisionRadius()) {
                count++;
                if (count >= MAX_JAM_STACKS) {
                    return MAX_JAM_STACKS;
                }
            }
        }
        return count;
    }

    private void disruptNearbyMissiles(CombatEngineAPI engine, EngineState es, ShipAPI ship) {
        es.spoofedMissiles.removeIf(m -> m == null || !engine.isEntityInPlay(m) || m.isExpired());
        es.detTiers.keySet().removeIf(m -> m == null || !engine.isEntityInPlay(m) || m.isExpired());

        int owner = ship.getOwner();
        float maxDist = RANGE + ship.getCollisionRadius();
        List<ShipAPI> detachedRelays = null;

        for (MissileAPI m : engine.getMissiles()) {
            if (m == null || m.getOwner() == owner || m.isMine() || m.isFlare()
                    || m.isExpired() || m.isFizzling() || m.getLocation() == null) {
                continue;
            }
            if (Misc.getDistance(ship.getLocation(), m.getLocation()) > maxDist) {
                continue;
            }
            if (detachedRelays == null) {
                detachedRelays = collectDetachedRelays(engine, owner);
            }
            if (tryOverloadMissile(engine, es.detTiers, m, detachedRelays)) {
                continue;
            }
            trySpoofMissile(engine, es.spoofedMissiles, m);
        }
    }

    private boolean tryOverloadMissile(CombatEngineAPI engine, Map<MissileAPI, Integer> detTiers,
                                       MissileAPI m, List<ShipAPI> detachedRelays) {
        // Force early detonation: 5% solo, up to 25% across 5 overlapping Clios.
        // Tracks highest stack tier checked per missile so entering denser overlap rolls once more.
        int activeStacks = countCoveringRelays(detachedRelays, m.getLocation());
        Integer prevObj = detTiers.get(m);
        int prevStacks = prevObj != null ? prevObj : 0;
        if (activeStacks <= prevStacks) {
            return false;
        }
        detTiers.put(m, activeStacks);
        if (Math.random() >= OVERLOAD_DETONATE_CHANCE_PER_STACK * (activeStacks - prevStacks)) {
            return false;
        }

        Vector2f loc = new Vector2f(m.getLocation());
        engine.removeEntity(m);
        if (MagicRender.screenCheck(0.2f, loc)) {
            engine.spawnExplosion(loc, ZERO_VEL, OVERLOAD_FLASH_COLOR, 75f, 0.38f);
            engine.addHitParticle(loc, ZERO_VEL, 68f, 1.0f, 0.24f, OVERLOAD_FLASH_COLOR);
            SpriteAPI ring = Global.getSettings().getSprite("AE_fx", "ae_effectcircle1");
            if (ring != null) {
                MagicRender.battlespace(
                        ring, loc, new Vector2f(),
                        new Vector2f(22f, 22f),
                        new Vector2f(240f, 240f),
                        0f, 0f, OVERLOAD_RING_COLOR, true,
                        0.02f, 0.04f, 0.22f
                );
            }
        }
        Global.getSoundPlayer().playSound("explosion_missile", 1.2f, 0.55f, loc, ZERO_VEL);
        return true;
    }

    private void trySpoofMissile(CombatEngineAPI engine, Set<MissileAPI> spoofed, MissileAPI m) {
        if (!m.isGuided() || spoofed.contains(m)) {
            return;
        }
        MissileAIPlugin ai = m.getUnwrappedMissileAI();
        if (!(ai instanceof GuidedMissileAI)) {
            return;
        }
        GuidedMissileAI guided = (GuidedMissileAI) ai;
        if (guided.getTarget() == null) {
            return;
        }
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

    private void clearJammedEnemies(EngineState es, RelayState rs, String shipId) {
        for (ShipAPI prev : rs.jammedEnemies) {
            removeJamSource(es, prev, shipId);
        }
        rs.jammedEnemies.clear();
    }

    private void applyJamSource(EngineState es, ShipAPI target, String sourceId) {
        Set<String> sources = es.jamSources.get(target);
        if (sources == null) {
            sources = new HashSet<>();
            es.jamSources.put(target, sources);
        }
        sources.add(sourceId);
        applyJamStats(target, Math.min(MAX_JAM_STACKS, sources.size()));
    }

    private void removeJamSource(EngineState es, ShipAPI target, String sourceId) {
        if (target == null) {
            return;
        }
        Set<String> sources = es.jamSources.get(target);
        if (sources == null) {
            return;
        }
        sources.remove(sourceId);
        if (sources.isEmpty()) {
            es.jamSources.remove(target);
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
        EngineState es = getEngineState(engine);
        RelayState rs = es.relays.remove(shipId);
        if (rs != null) {
            clearJammedEnemies(es, rs, shipId);
        }
    }

    @Override
    public StatusData getStatusData(int index, State state, float effectLevel) {
        if (index == 0) {
            return new StatusData("jamming hostile fire-control", true);
        }
        return null;
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static Color lerpColor(Color a, Color b, float t) {
        return new Color(
                Math.round(lerp(a.getRed(), b.getRed(), t)),
                Math.round(lerp(a.getGreen(), b.getGreen(), t)),
                Math.round(lerp(a.getBlue(), b.getBlue(), t)),
                Math.round(lerp(a.getAlpha(), b.getAlpha(), t))
        );
    }
}
