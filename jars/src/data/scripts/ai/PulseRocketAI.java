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
 * Fixed-spec guided AI for the Pulse Rocket MRM (ae_pulse_rocket).
 * Uses 2-pass intercept prediction + perpendicular drift damping so fast
 * 1000 su/s rockets actually hit crossing and evading targets instead of
 * sliding past them. Does NOT implement GuidedMissileAI so DRFM, ECM
 * spoofing, and flares cannot hijack it, and locks spawned stats to base
 * values to ignore bonuses and maluses.
 */
public class PulseRocketAI implements MissileAIPlugin {

    private static final float BASE_SPEED = 1000f;
    private static final float BASE_RANGE = 1000f;
    private static final float BASE_FLIGHT_TIME = 1.4f;
    private static final float BASE_TURN_RATE = 240f;
    private static final float BASE_TURN_ACC = 720f;
    private static final float BASE_HP = 1000f;
    private static final float BASE_DAMAGE = 75f;
    private static final float BASE_EMP = 100f;
    private static final float SEARCH_RANGE = 1300f;
    private static final float DRIFT_DAMP_RATE = 7.5f;
    private static final float FORWARD_ACCEL = 2000f;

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

        missile.giveCommand(ShipCommand.ACCELERATE);

        targetTimer -= amount;
        if (!isValidTarget(target) || targetTimer <= 0f) {
            targetTimer = 0.2f;
            if (!isValidTarget(target)) {
                target = pickTarget(engine);
            }
        }

        Vector2f vel = missile.getVelocity();
        if (!isValidTarget(target)) {
            dampRotation(amount);
            clampSpeed(vel);
            return;
        }

        // 2-pass intercept prediction
        Vector2f mLoc = missile.getLocation();
        Vector2f tLoc = target.getLocation();
        Vector2f tVel = target.getVelocity();
        float dist = Misc.getDistance(mLoc, tLoc);
        float t = Math.min(0.85f, dist / BASE_SPEED);
        float aimX = tLoc.x + (tVel != null ? tVel.x * t : 0f);
        float aimY = tLoc.y + (tVel != null ? tVel.y * t : 0f);
        if (tVel != null) {
            float dx = aimX - mLoc.x;
            float dy = aimY - mLoc.y;
            t = Math.min(0.85f, (float) Math.sqrt(dx * dx + dy * dy) / BASE_SPEED);
            aimX = tLoc.x + tVel.x * t;
            aimY = tLoc.y + tVel.y * t;
        }

        float desiredAngle = Misc.getAngleInDegrees(mLoc, new Vector2f(aimX, aimY));
        float angleDiff = MathUtils.getShortestRotation(missile.getFacing(), desiredAngle);

        // Critically damped turn rate so nose snaps onto intercept without oscillating
        float targetAv = Math.max(-BASE_TURN_RATE, Math.min(BASE_TURN_RATE, angleDiff * 8f));
        float av = missile.getAngularVelocity();
        float maxDelta = BASE_TURN_ACC * amount;
        if (targetAv > av) {
            av = Math.min(targetAv, av + maxDelta);
        } else {
            av = Math.max(targetAv, av - maxDelta);
        }
        missile.setAngularVelocity(av);

        // Redirect velocity along the desired bearing (cancels sideways drift at 1000 su/s)
        if (vel != null) {
            double rad = Math.toRadians(missile.getFacing());
            float fx = (float) Math.cos(rad);
            float fy = (float) Math.sin(rad);
            float forward = vel.x * fx + vel.y * fy;
            float latX = vel.x - forward * fx;
            float latY = vel.y - forward * fy;

            float damp = Math.min(1f, DRIFT_DAMP_RATE * amount);
            latX *= (1f - damp);
            latY *= (1f - damp);
            forward = Math.min(BASE_SPEED, forward + FORWARD_ACCEL * amount);

            vel.x = forward * fx + latX;
            vel.y = forward * fy + latY;
            clampSpeed(vel);
        }
    }

    private void dampRotation(float amount) {
        float av = missile.getAngularVelocity();
        float step = BASE_TURN_ACC * amount;
        missile.setAngularVelocity(Math.abs(av) <= step ? 0f : av - Math.signum(av) * step);
    }

    private static void clampSpeed(Vector2f vel) {
        if (vel == null) return;
        float speedSq = vel.lengthSquared();
        if (speedSq > BASE_SPEED * BASE_SPEED) {
            float scale = BASE_SPEED / (float) Math.sqrt(speedSq);
            vel.x *= scale;
            vel.y *= scale;
        }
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
        // Always honor the launching ship's locked target within range
        if (source != null && isValidTarget(source.getShipTarget())) {
            return source.getShipTarget();
        }

        ShipAPI bestShip = null;
        float bestShipScore = Float.MAX_VALUE;
        ShipAPI bestFighter = null;
        float bestFighterScore = Float.MAX_VALUE;
        int owner = missile.getOwner();
        Vector2f mLoc = missile.getLocation();

        for (ShipAPI other : engine.getShips()) {
            if (other == null || other.getOwner() == owner || !other.isAlive() || other.isHulk()
                    || other.isPhased() || other.isShuttlePod() || other.getLocation() == null) {
                continue;
            }
            float dist = Misc.getDistance(mLoc, other.getLocation());
            if (dist > SEARCH_RANGE) {
                continue;
            }
            float angleOff = Math.abs(MathUtils.getShortestRotation(
                    missile.getFacing(), Misc.getAngleInDegrees(mLoc, other.getLocation())));
            // Favor targets in front of the rocket while still allowing wide-angle locks
            float score = dist + angleOff * 6f;
            if (other.isFighter() || other.isDrone()) {
                if (score < bestFighterScore) {
                    bestFighterScore = score;
                    bestFighter = other;
                }
            } else if (score < bestShipScore) {
                bestShipScore = score;
                bestShip = other;
            }
        }
        return bestShip != null ? bestShip : bestFighter;
    }
}
