package data.shipsystems.scripts.ai;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.ShipSystemAIScript;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import com.fs.starfarer.api.util.IntervalUtil;
import data.shipsystems.scripts.AEAntiShipMineBaysStats;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;

import java.util.List;

public class AEAntiShipMineBaysAI implements ShipSystemAIScript {

    private static final float DETECT_RANGE = 650f;

    private CombatEngineAPI engine;
    private ShipAPI ship;
    private ShipSystemAPI system;
    private final IntervalUtil timer = new IntervalUtil(0.5f, 1.0f);

    @Override
    public void init(ShipAPI ship, ShipSystemAPI system, ShipwideAIFlags flags, CombatEngineAPI engine) {
        this.ship = ship;
        this.system = system;
        this.engine = engine;
    }

    @Override
    public void advance(float amount, Vector2f missileDangerDir, Vector2f collisionDangerDir, ShipAPI target) {
        if (engine == null || engine.isPaused() || ship == null || system == null) {
            return;
        }
        timer.advance(amount);
        if (!timer.intervalElapsed()) {
            return;
        }
        if (system.isActive() || system.isCoolingDown() || system.isChargedown() || system.getAmmo() <= 0) {
            return;
        }
        if (ship.getFluxTracker().isOverloadedOrVenting()) {
            return;
        }
        if (AEAntiShipMineBaysStats.getActiveMines(engine, ship).size() >= AEAntiShipMineBaysStats.MAX_ACTIVE_MINES) {
            return;
        }
        if (hasNearbyEnemyShip(ship)) {
            ship.giveCommand(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK, null, 0);
        }
    }

    private boolean hasNearbyEnemyShip(ShipAPI ship) {
        List<ShipAPI> enemies = AIUtils.getNearbyEnemies(ship, DETECT_RANGE);
        for (ShipAPI enemy : enemies) {
            if (enemy != null && enemy.isAlive() && !enemy.isFighter() && !enemy.isHulk() && !enemy.isDrone()) {
                return true;
            }
        }
        return false;
    }
}
