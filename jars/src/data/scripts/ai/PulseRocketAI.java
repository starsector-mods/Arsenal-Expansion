package data.scripts.ai;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MissileAIPlugin;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.util.Misc;
import org.lazywizard.lazylib.FastTrig;
import org.lazywizard.lazylib.MathUtils;
import org.lazywizard.lazylib.VectorUtils;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;

/**
 * Fixed-spec guided AI for the Pulse MRM Launcher (ae_pulse_rocket).
 * Drives Starsector's native TURN_LEFT/TURN_RIGHT/ACCELERATE commands with
 * intercept prediction, off-course over-correction (same pattern as WillowAi),
 * and gentle drift damping so fast rockets track cleanly.
 * Does NOT implement GuidedMissileAI so DRFM, ECM spoofing, and flares
 * cannot hijack it, and locks spawned stats to base values.
 */
public class PulseRocketAI implements MissileAIPlugin {

    private static final float BASE_SPEED = 1000f;
    private static final float BASE_RANGE = 1000f;
    private static final float BASE_FLIGHT_TIME = 1.4f;
    private static final float BASE_TURN_RATE = 260f;
    private static final float BASE_HP = 1000f;
    private static final float BASE_DAMAGE = 75f;
    private static final float BASE_EMP = 100f;
    private static final float SEARCH_RANGE = 1350f;
    private static final float DRIFT_DAMP_RATE = 5.0f;

    private final MissileAPI missile;
    private final ShipAPI source;
    private ShipAPI target;
    private Vector2f lead = new Vector2f();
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

        targetTimer -= amount;
        if (!isValidTarget(target)) {
            target = pickTarget(engine);
            targetTimer = 0f;
        }
        if (!isValidTarget(target)) {
            missile.giveCommand(ShipCommand.ACCELERATE);
            clampSpeed(missile.getVelocity());
            return;
        }

        if (targetTimer <= 0f) {
            targetTimer = 0.05f;
            Vector2f computed = AIUtils.getBestInterceptPoint(
                    missile.getLocation(),
                    BASE_SPEED,
                    target.getLocation(),
                    target.getVelocity() != null ? target.getVelocity() : new Vector2f());
            lead = computed != null ? computed : new Vector2f(target.getLocation());
        }

        float correctAngle = VectorUtils.getAngle(missile.getLocation(), lead);

        // Over-steer based on velocity-vs-bearing error (WillowAi / Tartiflette pattern)
        Vector2f vel = missile.getVelocity();
        if (vel != null && vel.lengthSquared() > 1f) {
            float velAngle = VectorUtils.getFacing(vel);
            float offCourse = MathUtils.getShortestRotation(velAngle, correctAngle);
            float correction = MathUtils.getShortestRotation(correctAngle, velAngle + 180f)
                    * 0.5f * (float) FastTrig.sin(Math.toRadians(Math.min(Math.abs(offCourse), 45f)));
            correctAngle += correction;
        }

        // Native Starsector steering commands (avoids EngineController braking against raw angularVelocity)
        float aimAngle = MathUtils.getShortestRotation(missile.getFacing(), correctAngle);
        if (aimAngle < -1f) {
            missile.giveCommand(ShipCommand.TURN_RIGHT);
        } else if (aimAngle > 1f) {
            missile.giveCommand(ShipCommand.TURN_LEFT);
        }
        if (Math.abs(aimAngle) < 65f) {
            missile.giveCommand(ShipCommand.ACCELERATE);
        }

        // Prevent overshoot oscillation at close range
        float angVel = missile.getAngularVelocity();
        if (Math.abs(aimAngle) < Math.abs(angVel) * 0.18f) {
            missile.setAngularVelocity(Math.max(-BASE_TURN_RATE, Math.min(BASE_TURN_RATE, aimAngle / 0.18f)));
        }

        // Gently damp perpendicular drift while keeping speed capped to BASE_SPEED
        if (vel != null) {
            double rad = Math.toRadians(missile.getFacing());
            float fx = (float) Math.cos(rad);
            float fy = (float) Math.sin(rad);
            float forward = vel.x * fx + vel.y * fy;
            float latX = vel.x - forward * fx;
            float latY = vel.y - forward * fy;
            float damp = Math.min(1f, DRIFT_DAMP_RATE * amount);
            vel.x = forward * fx + latX * (1f - damp);
            vel.y = forward * fy + latY * (1f - damp);
            clampSpeed(vel);
        }

        // Clamp facing rate strictly to base turn rate so skills/ECM cannot alter agility
        float clampedAv = Math.max(-BASE_TURN_RATE, Math.min(BASE_TURN_RATE, missile.getAngularVelocity()));
        if (clampedAv != missile.getAngularVelocity()) {
            missile.setAngularVelocity(clampedAv);
        }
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
