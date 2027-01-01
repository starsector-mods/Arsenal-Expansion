package data.shipsystems.scripts.ai;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAIScript;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import com.fs.starfarer.api.util.IntervalUtil;
import data.shipsystems.scripts.AESympatheticSubsystemsScript;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;

public class AESympatheticSubsystemsAI implements ShipSystemAIScript{

    private CombatEngineAPI engine;
    private ShipAPI ship;
    private ShipSystemAPI system;
    private IntervalUtil timer= new IntervalUtil(0.5f,1.5f);

    @Override
    public void init(ShipAPI ship, ShipSystemAPI system, ShipwideAIFlags flags, CombatEngineAPI engine){
        this.ship = ship;
        this.system = system;
        this.engine = engine;
    }

    @Override
    public void advance(float amount, Vector2f missileDangerDir, Vector2f collisionDangerDir, ShipAPI target){
        if(engine == null || engine.isPaused() || ship == null || system == null){
            return;
        }

        timer.advance(amount);
        if(timer.intervalElapsed()){
            float range = AESympatheticSubsystemsScript.getEffectiveRange(engine, ship);
            float fluxLevel = ship.getFluxLevel();
            boolean hasAllies = hasNearbyAlliedShip(engine, ship, range);
            boolean hasEnemies = !AIUtils.getNearbyEnemies(ship, 3000f).isEmpty();
            if(!system.isActive() && AIUtils.canUseSystemThisFrame(ship) && fluxLevel < 0.65f && hasEnemies && hasAllies){
                ship.useSystem();
            }
            if(system.isActive() && AIUtils.canUseSystemThisFrame(ship) && (!hasAllies || !hasEnemies || fluxLevel > 0.80f)){
                ship.useSystem();
            }
        }
    }

    private boolean hasNearbyAlliedShip(CombatEngineAPI engine, ShipAPI ship, float range) {
        int owner = ship.getOwner();
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other == ship || other.getOwner() != owner
                    || !other.isAlive() || other.isHulk()
                    || other.isFighter() || other.isDrone() || other.isShuttlePod()
                    || other.getLocation() == null) {
                continue;
            }
            if (com.fs.starfarer.api.util.Misc.getDistance(ship.getLocation(), other.getLocation())
                    <= range + other.getCollisionRadius()) {
                return true;
            }
        }
        return false;
    }
}