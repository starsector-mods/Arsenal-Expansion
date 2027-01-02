package data.scripts.ai;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MissileAIPlugin;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.util.Misc;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;

/**
 * Fixed-spec light guidance AI for the Pulse Rocket MRM (ae_pulse_rocket).
 * Intentionally does NOT implement GuidedMissileAI so DRFM, ECM spoofing, and
 * flares cannot hijack it, and resets/clamps range, flight time, speed, turn
 * rate, HP, damage, and EMP to base values on spawn to ignore bonuses and maluses.
 */
public class PulseRocketAI implements MissileAIPlugin {

    private static final float BASE_SPEED = 1000f;
    private static final float BASE_RANGE = 1000f;
    private static final float BASE_FLIGHT_TIME = 1.4f;
    private static final float BASE_TURN_RATE = 180f;
    private static final float BASE_TURN_ACC = 500f;
    private static final float BASE_HP = 1000f;
    private static final float BASE_DAMAGE = 75f;
    private static final float BASE_EMP = 100f;
    private static final float SEARCH_RANGE = 1150f;
    private static final float SEARCH_HALF_ARC = 100f;

    private final MissileAPI missile;
    private final ShipAPI source;
    private ShipAPI target;
    private float targetTimer = 0f;

    public PulseRocketAI(MissileAPI missile, ShipAPI launchingShip) {
        this.missile = missile;
        this.source = launchingShip;
        lockBaseStats();
        this.target = pickTarget(Global.getCombatEngine());
    }

    private void lockBaseStats() {
        if (missile == null) return;
        missile.setMaxRange(BASE_RANGE);
        missile.setMaxFlightTime(BASE_FLIGHT_TIME);
        missile.setHitpoints(BASE_HP);
        missile.setDamageAmount(BASE_DAMAGE);
        missile.setEccmChanceOverride(1f);
        if (missile.getDamage() != null) {
            missile.getDamage().setDamage(BASE_DAMAGE);
            missile.getDamage().setMultiplier(1f);
            missile.getDamage().setFluxComponent(BASE_EMP);
            missile.getDamage().setStats(null);
        }
    }

    @Override
    public void advance(float amount) {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || engine.isPaused() || missile == null || missile.isFading() || missile.isFizzling()) {
            return;
        }

        // Keep speed capped to base value (ignores ECCM / skill speed bonuses & slow maluses)
        missile.giveCommand(ShipCommand.ACCELERATE);
        Vector2f vel = missile.getVelocity();
        if (vel != null) {
            float speedSq = vel.lengthSquared();
            if (speedSq > BASE_SPEED * BASE_SPEED) {
                float scale = BASE_SPEED / (float) Math.sqrt(speedSq);
                vel.x *= scale;
                vel.y *= scale;
            }
        }

        targetTimer -= amount;
        if (targetTimer <= 0f || !isValidTarget(target)) {
            targetTimer = 0.2f;
            target = pickTarget(engine);
        }

        if (!isValidTarget(target)) {
            float av = missile.getAngularVelocity();
            float step = BASE_TURN_ACC * amount;
            if (Math.abs(av) <= step) {
                missile.setAngularVelocity(0f);
            } else {
                missile.setAngularVelocity(av - Math.signum(av) * step);
            }
            return;
        }

        float dist = Misc.getDistance(missile.getLocation(), target.getLocation());
        float t = Math.min(0.6f, dist / BASE_SPEED);
        Vector2f aim = new Vector2f(target.getLocation());
        if (target.getVelocity() != null) {
            aim.x += target.getVelocity().x * t;
            aim.y += target.getVelocity().y * t;
        }

        float desiredAngle = Misc.getAngleInDegrees(missile.getLocation(), aim);
        float angleDiff = MathUtils.getShortestRotation(missile.getFacing(), desiredAngle);
        float targetAv = Math.max(-BASE_TURN_RATE, Math.min(BASE_TURN_RATE, angleDiff * 5f));
        float av = missile.getAngularVelocity();
        float maxDelta = BASE_TURN_ACC * amount;
        if (targetAv > av) {
            av = Math.min(targetAv, av + maxDelta);
        } else {
            av = Math.max(targetAv, av - maxDelta);
        }
        missile.setAngularVelocity(av);
    }

    private boolean isValidTarget(ShipAPI s) {
        return s != null && s.isAlive() && !s.isHulk() && !s.isPhased()
                && s.getOwner() != missile.getOwner() && s.getLocation() != null
                && Misc.getDistance(missile.getLocation(), s.getLocation()) <= SEARCH_RANGE;
    }

    private ShipAPI pickTarget(CombatEngineAPI engine) {
        if (engine == null || missile == null || missile.getLocation() == null) {
            return null;
        }
        if (source != null) {
            ShipAPI preferred = source.getShipTarget();
            if (isValidTarget(preferred)) {
                float angle = Misc.getAngleInDegrees(missile.getLocation(), preferred.getLocation());
                if (Math.abs(MathUtils.getShortestRotation(missile.getFacing(), angle)) <= SEARCH_HALF_ARC) {
                    return preferred;
                }
            }
        }

        ShipAPI best = null;
        float bestDist = Float.MAX_VALUE;
        int owner = missile.getOwner();
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other.getOwner() == owner || !other.isAlive() || other.isHulk()
                    || other.isPhased() || other.isFighter() || other.isDrone() || other.isShuttlePod()
                    || other.getLocation() == null) {
                continue;
            }
            float dist = Misc.getDistance(missile.getLocation(), other.getLocation());
            if (dist > SEARCH_RANGE || dist >= bestDist) {
                continue;
            }
            float angle = Misc.getAngleInDegrees(missile.getLocation(), other.getLocation());
            if (Math.abs(MathUtils.getShortestRotation(missile.getFacing(), angle)) <= SEARCH_HALF_ARC) {
                bestDist = dist;
                best = other;
            }
        }
        return best;
    }
}
