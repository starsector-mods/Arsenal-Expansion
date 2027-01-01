package data.shipsystems.scripts.ai;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatFleetManagerAPI;
import com.fs.starfarer.api.combat.CombatTaskManagerAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAIScript;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import com.fs.starfarer.api.combat.ShipwideAIFlags.AIFlags;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import data.shipsystems.scripts.AESympatheticSubsystemsScript;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;

public class AESympatheticSubsystemsAI implements ShipSystemAIScript {

    private static final float ENGAGE_RANGE = 880f;

    private CombatEngineAPI engine;
    private ShipAPI ship;
    private ShipSystemAPI system;
    private ShipwideAIFlags flags;
    private final IntervalUtil timer = new IntervalUtil(0.35f, 0.55f);

    @Override
    public void init(ShipAPI ship, ShipSystemAPI system, ShipwideAIFlags flags, CombatEngineAPI engine) {
        this.ship = ship;
        this.system = system;
        this.flags = flags;
        this.engine = engine;
    }

    @Override
    public void advance(float amount, Vector2f missileDangerDir, Vector2f collisionDangerDir, ShipAPI target) {
        if (engine == null || engine.isPaused() || ship == null || !ship.isAlive() || system == null) {
            return;
        }

        timer.advance(amount);
        if (!timer.intervalElapsed()) {
            return;
        }

        float hull = ship.getHullLevel();
        float fluxLevel = ship.getFluxLevel();
        boolean retreating = hull < 0.40f || fluxLevel > 0.86f;

        if (flags != null && ship.getShipAI() != null && !hasPlayerAssignment(ship.getOwner())) {
            if (retreating) {
                flags.setFlag(AIFlags.BACKING_OFF, 0.7f);
                flags.setFlag(AIFlags.DO_NOT_PURSUE, 0.7f);
            } else if (hull >= 0.60f && fluxLevel < 0.72f) {
                flags.setFlag(AIFlags.MANEUVER_RANGE_FROM_TARGET, 0.7f, ENGAGE_RANGE);
            }
        }

        if (!AIUtils.canUseSystemThisFrame(ship)) {
            return;
        }

        float range = AESympatheticSubsystemsScript.getEffectiveRange(engine, ship);
        boolean hasAllies = hasNearbyAlliedShip(engine, ship, range);
        boolean hasEnemies = !AIUtils.getNearbyEnemies(ship, 3000f).isEmpty();

        if (!system.isActive()) {
            if (!retreating && fluxLevel < 0.65f && hasEnemies && hasAllies) {
                ship.useSystem();
            }
        } else if (!hasAllies || !hasEnemies || fluxLevel > 0.82f || (retreating && fluxLevel > 0.75f)) {
            ship.useSystem();
        }
    }

    private boolean hasPlayerAssignment(int owner) {
        CombatFleetManagerAPI fm = engine.getFleetManager(owner);
        if (fm != null) {
            CombatTaskManagerAPI tm = fm.getTaskManager(false);
            return tm != null && tm.getAssignmentFor(ship) != null;
        }
        return false;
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
            if (Misc.getDistance(ship.getLocation(), other.getLocation()) <= range + other.getCollisionRadius()) {
                return true;
            }
        }
        return false;
    }
}