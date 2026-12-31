package data.shipsystems.scripts.ai;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAIScript;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import com.fs.starfarer.api.util.IntervalUtil;
import data.shipsystems.scripts.AEECMRelayStats;
import data.shipsystems.scripts.AESympatheticSubsystemsScript;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;

public class AEECMRelayAI implements ShipSystemAIScript {

    private ShipAPI ship;
    private ShipSystemAPI system;
    private CombatEngineAPI engine;
    private final IntervalUtil tracker = new IntervalUtil(0.4f, 0.6f);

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
        tracker.advance(amount);
        if (!tracker.intervalElapsed()) {
            return;
        }

        boolean active = system.isActive();
        float fluxLevel = ship.getFluxLevel();

        if (active && fluxLevel > 0.85f) {
            ship.useSystem();
            return;
        }

        boolean hasEnemies = !AIUtils.getNearbyEnemies(ship, AEECMRelayStats.RANGE + 100f).isEmpty();
        boolean hasMissiles = !AIUtils.getNearbyEnemyMissiles(ship, AEECMRelayStats.RANGE + 100f).isEmpty();
        boolean canRelay = AESympatheticSubsystemsScript.findActiveRelayHost(
                engine, ship, AEECMRelayStats.RELAY_LINK_RANGE) != null
                && !AIUtils.getNearbyAllies(ship, AEECMRelayStats.RANGE).isEmpty();

        boolean shouldBeActive = fluxLevel < 0.72f && (hasEnemies || hasMissiles || canRelay);
        if (shouldBeActive && !active) {
            ship.useSystem();
        } else if (!shouldBeActive && active && !hasEnemies && !hasMissiles && !canRelay) {
            ship.useSystem();
        }
    }
}
