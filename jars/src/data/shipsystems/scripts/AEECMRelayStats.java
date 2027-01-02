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
import org.lazywizard.lazylib.MathUtils;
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
 * Detached: 600su jamming & missile-disruption aura (additive up to 5 Clios).
 * Attached (within 1600su of an active Theseus): drops its own aura and feeds
 * Theseus's Sympathetic Subsystems radius (+65su each, max +325su).
 */
public class AEECMRelayStats extends BaseShipSystemScript {

    public static final String SYSTEM_ID = "ae_ecm_relay";
    public static final String SHARED_JAM_KEY = "ae_ecm_relay_jam_shared";
    public static final float RANGE = 600f;
    public static final float RELAY_LINK_RANGE = 1600f;
    public static final int MAX_JAM_STACKS = 5;
    public static final float OVERLOAD_DETONATE_CHANCE_PER_STACK = 0.05f;
    public static final int DETONATE_BASE_PCT = 5;
    public static final float LOCAL_ALLY_BUFF_PCT = 3.0f;

    public static final String DET_TIERS_KEY = "ae_ecm_relay_det_tiers";
    public static final String SPOOFED_KEY = "ae_ecm_relay_spoofed";
    private static final String JAM_SOURCES_KEY = "ae_ecm_relay_jam_sources";

    private static final Color JAM_RING = new Color(85, 200, 255, 80);
    private static final Color LINK_RING = new Color(110, 215, 255, 100);
    private static final Color JAM_PULSE = new Color(95, 210, 255, 52);
    private static final Color JAM_JITTER = new Color(90, 210, 255, 95);
    private static final Color TETHER_FRINGE = new Color(75, 185, 255, 130);
    private static final Color TETHER_CORE = new Color(190, 240, 255, 185);
    private static final Color SPOOF_SPARK = new Color(130, 225, 255, 215);
    private static final Color OVERLOAD_FLASH = new Color(135, 230, 255, 245);
    private static final Color OVERLOAD_RING = new Color(95, 215, 255, 220);
    private static final Color OVERLOAD_ARC_CORE = new Color(220, 248, 255, 255);
    private static final Vector2f ZERO = new Vector2f();

    private final Set<ShipAPI> jammed = new HashSet<>();
    private final Set<ShipAPI> buffedAllies = new HashSet<>();
    private final IntervalUtil ringTimer = new IntervalUtil(0.85f, 0.95f);
    private final IntervalUtil pulseTimer = new IntervalUtil(1.05f, 1.20f);
    private final IntervalUtil jamTimer = new IntervalUtil(0.10f, 0.14f);
    private final IntervalUtil spoofTimer = new IntervalUtil(0.12f, 0.18f);
    private boolean timersPrimed;

    @Override
    public void apply(MutableShipStatsAPI stats, String id, State state, float effectLevel) {
        if (!(stats.getEntity() instanceof ShipAPI)) return;
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || engine.isPaused()) return;

        ShipAPI ship = (ShipAPI) stats.getEntity();
        if (!ship.isAlive() || state == State.COOLDOWN || state == State.IDLE) {
            unapply(stats, id);
            return;
        }

        if (!timersPrimed) {
            ringTimer.forceIntervalElapsed();
            pulseTimer.forceIntervalElapsed();
            jamTimer.forceIntervalElapsed();
            timersPrimed = true;
        }

        float dt = engine.getElapsedInLastFrame();
        float alpha = Math.max(0f, Math.min(1f, effectLevel));
        ShipAPI host = AESympatheticSubsystemsScript.findActiveRelayHost(engine, ship, RELAY_LINK_RANGE);
        boolean linked = host != null;

        renderVfx(engine, ship, host, alpha, dt);
        if (state != State.ACTIVE) return;

        if (linked) {
            clearJammed(engine, ship.getId());
            return;
        }

        updateJamming(engine, ship, dt);
        spoofTimer.advance(dt);
        if (spoofTimer.intervalElapsed()) {
            disruptMissiles(engine, ship);
        }
    }

    private void renderVfx(CombatEngineAPI engine, ShipAPI ship, ShipAPI host, float alpha, float dt) {
        boolean linked = host != null;
        ringTimer.advance(dt);
        if (ringTimer.intervalElapsed() && alpha > 0.05f && MagicRender.screenCheck(0.15f, ship.getLocation())) {
            SpriteAPI ring = Global.getSettings().getSprite("AE_fx", "ae_effectcircle1");
            if (ring != null) {
                float dia = linked ? 220f : 1249f;
                float shrink = linked ? -12f : -50f;
                Color col = Misc.scaleAlpha(linked ? LINK_RING : JAM_RING, alpha);
                MagicRender.objectspace(ring, ship, new Vector2f(), new Vector2f(),
                        new Vector2f(dia, dia), new Vector2f(shrink, shrink),
                        0f, 24f, false, col, true, 0.35f, 0.25f, 0.55f, true);
            }
        }

        if (!linked) {
            pulseTimer.advance(dt);
            if (pulseTimer.intervalElapsed() && alpha > 0.05f && MagicRender.screenCheck(0.15f, ship.getLocation())) {
                SpriteAPI ripple = Global.getSettings().getSprite("AE_fx", "ae_ring_ripple");
                if (ripple != null) {
                    MagicRender.objectspace(ripple, ship, new Vector2f(), new Vector2f(),
                            new Vector2f(140f, 140f), new Vector2f(1110f, 1110f),
                            (float) Math.random() * 360f, 45f, false,
                            Misc.scaleAlpha(JAM_PULSE, alpha), true, 0.18f, 0.12f, 0.75f, true);
                }
            }
            return;
        }

        if (alpha <= 0.02f || ship.getLocation() == null || host.getLocation() == null) return;
        SpriteAPI beam = Global.getSettings().getSprite("AE_fx", "ae_link_beam");
        float dist = Misc.getDistance(ship.getLocation(), host.getLocation());
        if (beam == null || dist < 10f) return;

        Vector2f a = ship.getLocation();
        Vector2f b = host.getLocation();
        Vector2f mid = new Vector2f((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f);
        float angle = Misc.getAngleInDegrees(a, b);
        float pulse = (0.78f + 0.22f * (float) Math.sin(engine.getTotalElapsedTime(false) * 6.0)) * alpha;
        MagicRender.singleframe(beam, mid, new Vector2f(dist, 12f), angle, Misc.scaleAlpha(TETHER_FRINGE, pulse), true);
        MagicRender.singleframe(beam, mid, new Vector2f(dist, 4.5f), angle, Misc.scaleAlpha(TETHER_CORE, pulse), true);
    }

    private void updateJamming(CombatEngineAPI engine, ShipAPI ship, float dt) {
        String id = ship.getId();
        Map<ShipAPI, Set<String>> sourcesMap = getMap(engine, JAM_SOURCES_KEY);

        jamTimer.advance(dt);
        if (jamTimer.intervalElapsed()) {
            Set<ShipAPI> current = new HashSet<>();
            for (ShipAPI enemy : AIUtils.getNearbyEnemies(ship, RANGE)) {
                if (enemy != null && enemy.isAlive() && !enemy.isHulk()) {
                    current.add(enemy);
                    Set<String> src = sourcesMap.computeIfAbsent(enemy, k -> new HashSet<>());
                    if (src.add(id)) {
                        applyJamStats(enemy, Math.min(MAX_JAM_STACKS, src.size()));
                    }
                }
            }
            jammed.removeIf(e -> {
                if (!current.contains(e)) {
                    removeJamSource(sourcesMap, e, id);
                    return true;
                }
                return false;
            });
            jammed.addAll(current);

            Set<ShipAPI> currentAllies = new HashSet<>();
            for (ShipAPI ally : AIUtils.getNearbyAllies(ship, RANGE)) {
                if (ally != null && ally != ship && ally.isAlive() && !ally.isHulk()
                        && !ally.isFighter() && !ally.isDrone() && !ally.isShuttlePod()) {
                    currentAllies.add(ally);
                    AESympatheticSubsystemsScript.applySympatheticBuffPct(engine, ally, id, LOCAL_ALLY_BUFF_PCT);
                }
            }
            buffedAllies.removeIf(a -> {
                if (!currentAllies.contains(a)) {
                    AESympatheticSubsystemsScript.removeSympatheticBuff(engine, a, id);
                    return true;
                }
                return false;
            });
            buffedAllies.addAll(currentAllies);
        }

        // setJitter is per-frame, so refresh it on already-tracked targets between scans
        for (ShipAPI enemy : jammed) {
            if (enemy.isAlive() && !enemy.isHulk()) {
                Set<String> src = sourcesMap.get(enemy);
                if (src != null) {
                    int stacks = Math.min(MAX_JAM_STACKS, src.size());
                    enemy.setJitter(enemy, JAM_JITTER, Math.min(0.28f, 0.10f + 0.06f * stacks), 2 + stacks, 2.5f + stacks);
                }
            }
        }
    }

    private void disruptMissiles(CombatEngineAPI engine, ShipAPI ship) {
        Set<MissileAPI> spoofed = getSet(engine, SPOOFED_KEY);
        Map<MissileAPI, Integer> detTiers = getMap(engine, DET_TIERS_KEY);
        spoofed.removeIf(m -> m == null || !engine.isEntityInPlay(m) || m.isExpired());
        detTiers.keySet().removeIf(m -> m == null || !engine.isEntityInPlay(m) || m.isExpired());

        int owner = ship.getOwner();
        float maxDist = RANGE + ship.getCollisionRadius();
        List<ShipAPI> detached = null;

        for (MissileAPI m : engine.getMissiles()) {
            if (m == null || m.getOwner() == owner || !m.isGuided() || m.isMine() || m.isFlare()
                    || m.isExpired() || m.isFizzling() || m.getLocation() == null
                    || "ae_pulse_rocket".equals(m.getProjectileSpecId())
                    || Misc.getDistance(ship.getLocation(), m.getLocation()) > maxDist) {
                continue;
            }

            if (detached == null) detached = collectDetachedRelays(engine, owner);
            int stacks = countCovering(detached, m.getLocation());
            int chancePct = stacks > 0 ? DETONATE_BASE_PCT + stacks * Math.round(OVERLOAD_DETONATE_CHANCE_PER_STACK * 100f) : 0; // 10% solo -> 30% at 5
            int prevPct = detTiers.getOrDefault(m, 0);
            if (chancePct > prevPct) {
                detTiers.put(m, chancePct);
                if (Math.random() < (chancePct - prevPct) * 0.01f) {
                    detonateMissile(engine, ship, m);
                    continue;
                }
            }

            spoofMissile(engine, ship, m, spoofed, SPOOF_SPARK, 110f);
        }
    }

    /**
     * Continuously clears lock and veers a guided missile outward away from source
     * so vanilla GuidedMissileAI cannot immediately re-lock on the next frame.
     * Returns true on the first spoof applied to this missile.
     */
    public static boolean spoofMissile(CombatEngineAPI engine, ShipAPI source, MissileAPI m,
                                       Set<MissileAPI> spoofed, Color sparkColor, float baseNudge) {
        MissileAIPlugin ai = m.getUnwrappedMissileAI();
        if (!(ai instanceof GuidedMissileAI)) {
            return false;
        }
        GuidedMissileAI guided = (GuidedMissileAI) ai;
        boolean firstSpoof = spoofed.add(m);
        if (guided.getTarget() != null || firstSpoof) {
            guided.setTarget(null);
            float toShip = Misc.getAngleInDegrees(m.getLocation(), source.getLocation());
            float side = MathUtils.getShortestRotation(toShip, m.getFacing()) >= 0f ? 1f : -1f;
            m.setFacing(m.getFacing() + side * (firstSpoof ? 24f : 12f));
            Vector2f nudge = Misc.getUnitVectorAtDegreeAngle(m.getFacing() + side * 65f);
            nudge.scale(firstSpoof ? baseNudge : baseNudge * 0.65f);
            if (m.getVelocity() != null) {
                Vector2f.add(m.getVelocity(), nudge, m.getVelocity());
            }
            if (firstSpoof && sparkColor != null && MagicRender.screenCheck(0.15f, m.getLocation())) {
                engine.addHitParticle(m.getLocation(), ZERO, 34f, 0.9f, 0.22f, sparkColor);
            }
            return firstSpoof;
        }
        return false;
    }

    public static void detonateMissile(CombatEngineAPI engine, ShipAPI source, MissileAPI m) {
        Vector2f loc = new Vector2f(m.getLocation());
        if (source != null && source.getLocation() != null && MagicRender.screenCheck(0.25f, loc)) {
            float dir = Misc.getAngleInDegrees(source.getLocation(), loc);
            float edge = Math.max(24f, source.getCollisionRadius() * 0.65f);
            Vector2f from = new Vector2f(
                    source.getLocation().x + (float) Math.cos(Math.toRadians(dir)) * edge,
                    source.getLocation().y + (float) Math.sin(Math.toRadians(dir)) * edge);
            engine.spawnEmpArcVisual(from, source, loc, null, 12f, OVERLOAD_RING, OVERLOAD_ARC_CORE);
        }
        engine.removeEntity(m);
        if (MagicRender.screenCheck(0.2f, loc)) {
            engine.spawnExplosion(loc, ZERO, OVERLOAD_FLASH, 115f, 0.42f);
            engine.addHitParticle(loc, ZERO, 98f, 1.0f, 0.28f, OVERLOAD_ARC_CORE);
            SpriteAPI ring = Global.getSettings().getSprite("AE_fx", "ae_effectcircle1");
            if (ring != null) {
                MagicRender.battlespace(ring, loc, new Vector2f(), new Vector2f(28f, 28f),
                        new Vector2f(310f, 310f), 0f, 0f, OVERLOAD_RING, true, 0.02f, 0.04f, 0.28f);
            }
        }
        Global.getSoundPlayer().playSound("explosion_missile", 1.25f, 0.78f, loc, ZERO);
    }

    public static int countActiveLinkedRelays(CombatEngineAPI engine, ShipAPI host) {
        if (engine == null || host == null || host.getLocation() == null) return 0;
        int count = 0;
        for (ShipAPI other : engine.getShips()) {
            if (other != host && isActiveRelay(other, host.getOwner())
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
        List<ShipAPI> list = new ArrayList<>();
        for (ShipAPI other : engine.getShips()) {
            if (isActiveRelay(other, owner)
                    && AESympatheticSubsystemsScript.findActiveRelayHost(engine, other, RELAY_LINK_RANGE) == null) {
                list.add(other);
            }
        }
        return list;
    }

    private static int countCovering(List<ShipAPI> relays, Vector2f point) {
        int count = 0;
        for (ShipAPI relay : relays) {
            if (Misc.getDistance(relay.getLocation(), point) <= RANGE + relay.getCollisionRadius()
                    && ++count >= MAX_JAM_STACKS) {
                return MAX_JAM_STACKS;
            }
        }
        return count;
    }

    private void clearJammed(CombatEngineAPI engine, String shipId) {
        Map<ShipAPI, Set<String>> sourcesMap = getMap(engine, JAM_SOURCES_KEY);
        for (ShipAPI prev : jammed) removeJamSource(sourcesMap, prev, shipId);
        jammed.clear();
        for (ShipAPI ally : buffedAllies) {
            AESympatheticSubsystemsScript.removeSympatheticBuff(engine, ally, shipId);
        }
        buffedAllies.clear();
        jamTimer.forceIntervalElapsed();
    }

    private static void removeJamSource(Map<ShipAPI, Set<String>> sourcesMap, ShipAPI target, String sourceId) {
        if (target == null) return;
        Set<String> src = sourcesMap.get(target);
        if (src == null || !src.remove(sourceId)) return;
        if (src.isEmpty()) {
            sourcesMap.remove(target);
            unapplyJamStats(target);
        } else {
            applyJamStats(target, Math.min(MAX_JAM_STACKS, src.size()));
        }
    }

    private static void applyJamStats(ShipAPI target, int stacks) {
        MutableShipStatsAPI s = target.getMutableStats();
        s.getWeaponTurnRateBonus().modifyPercent(SHARED_JAM_KEY, -6f * stacks);
        s.getBeamWeaponTurnRateBonus().modifyPercent(SHARED_JAM_KEY, -6f * stacks);
        s.getMaxRecoilMult().modifyPercent(SHARED_JAM_KEY, 8f * stacks);
        s.getRecoilPerShotMult().modifyPercent(SHARED_JAM_KEY, 8f * stacks);
        s.getAutofireAimAccuracy().modifyFlat(SHARED_JAM_KEY, -0.06f * stacks);
    }

    private static void unapplyJamStats(ShipAPI target) {
        MutableShipStatsAPI s = target.getMutableStats();
        s.getWeaponTurnRateBonus().unmodify(SHARED_JAM_KEY);
        s.getBeamWeaponTurnRateBonus().unmodify(SHARED_JAM_KEY);
        s.getMaxRecoilMult().unmodify(SHARED_JAM_KEY);
        s.getRecoilPerShotMult().unmodify(SHARED_JAM_KEY);
        s.getAutofireAimAccuracy().unmodify(SHARED_JAM_KEY);
    }

    @Override
    public void unapply(MutableShipStatsAPI stats, String id) {
        if (!(stats.getEntity() instanceof ShipAPI)) return;
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null) return;
        clearJammed(engine, ((ShipAPI) stats.getEntity()).getId());
        timersPrimed = false;
    }

    @Override
    public StatusData getStatusData(int index, State state, float effectLevel) {
        return index == 0 ? new StatusData("jamming hostile fire-control", true) : null;
    }

    @SuppressWarnings("unchecked")
    private static <K, V> Map<K, V> getMap(CombatEngineAPI engine, String key) {
        Object o = engine.getCustomData().get(key);
        if (o instanceof Map) return (Map<K, V>) o;
        Map<K, V> m = new HashMap<>();
        engine.getCustomData().put(key, m);
        return m;
    }

    @SuppressWarnings("unchecked")
    private static <T> Set<T> getSet(CombatEngineAPI engine, String key) {
        Object o = engine.getCustomData().get(key);
        if (o instanceof Set) return (Set<T>) o;
        Set<T> s = new HashSet<>();
        engine.getCustomData().put(key, s);
        return s;
    }
}
