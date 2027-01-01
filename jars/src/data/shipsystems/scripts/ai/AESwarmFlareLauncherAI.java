package data.shipsystems.scripts.ai;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAIScript;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;

public class AESwarmFlareLauncherAI implements ShipSystemAIScript {

    private static final float SCAN_RANGE = 950f;
    private static final float HEAVY_MISSILE_DAMAGE = 350f;

    private CombatEngineAPI engine;
    private ShipAPI ship;
    private ShipSystemAPI system;
    private final IntervalUtil timer = new IntervalUtil(0.25f, 0.40f);

    @Override
    public void init(ShipAPI ship, ShipSystemAPI system, ShipwideAIFlags flags, CombatEngineAPI engine) {
        this.ship = ship;
        this.system = system;
        this.engine = engine;
    }

    @Override
    public void advance(float amount, Vector2f missileDangerDir, Vector2f collisionDangerDir, ShipAPI target) {
        if (engine == null || engine.isPaused() || ship == null || !ship.isAlive() || system == null) {
            return;
        }
        if (ship.getFluxTracker().isOverloadedOrVenting()) {
            return;
        }

        timer.advance(amount);
        if (!timer.intervalElapsed() || system.isActive() || !AIUtils.canUseSystemThisFrame(ship)) {
            return;
        }

        int owner = ship.getOwner();
        float maxDist = SCAN_RANGE + ship.getCollisionRadius();
        int count = 0;
        boolean heavy = false;
        for (MissileAPI m : engine.getMissiles()) {
            if (m == null || m.getOwner() == owner || m.isMine() || m.isFlare()
                    || m.isExpired() || m.isFizzling() || m.getLocation() == null) {
                continue;
            }
            if (Misc.getDistance(ship.getLocation(), m.getLocation()) <= maxDist) {
                count++;
                if (m.getDamageAmount() >= HEAVY_MISSILE_DAMAGE) {
                    heavy = true;
                    break;
                }
            }
        }

        if (heavy || count >= 2) {
            ship.useSystem();
        }
    }
}
