package data.shipsystems.scripts.ai;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.ShipSystemAIScript;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import com.fs.starfarer.api.combat.ShipwideAIFlags.AIFlags;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import data.shipsystems.scripts.AEMegaMineStats;
import org.lwjgl.util.vector.Vector2f;

public class AEMegaMineAI implements ShipSystemAIScript {

    private ShipAPI ship;
    private ShipSystemAPI system;
    private ShipwideAIFlags flags;
    private CombatEngineAPI engine;
    private static final float MINE_LEAD_SECONDS = 2.5f;
    private final IntervalUtil tracker = new IntervalUtil(0.35f, 0.55f);

    @Override
    public void init(ShipAPI ship, ShipSystemAPI system, ShipwideAIFlags flags, CombatEngineAPI engine) {
        this.ship = ship;
        this.system = system;
        this.flags = flags;
        this.engine = engine;
    }

    @Override
    public void advance(float amount, Vector2f missileDangerDir, Vector2f collisionDangerDir, ShipAPI target) {
        if (engine == null || engine.isPaused() || ship == null || !ship.isAlive() || system == null || flags == null) {
            return;
        }
        tracker.advance(amount);
        if (!tracker.intervalElapsed()) {
            return;
        }
        if (system.isOutOfAmmo() || system.getState() != ShipSystemAPI.SystemState.IDLE) {
            return;
        }
        if (ship.getFluxTracker().isOverloadedOrVenting() || ship.getFluxLevel() > 0.88f) {
            return;
        }

        int owner = ship.getOwner();
        float maxDist = AEMegaMineStats.getRange(ship) + ship.getCollisionRadius();
        ShipAPI best = null;
        float bestDist = Float.MAX_VALUE;
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other.getOwner() == owner || !other.isAlive() || other.isHulk()
                    || other.isFighter() || other.isDrone() || other.isShuttlePod() || other.isPhased()) {
                continue;
            }
            float dist = Misc.getDistance(ship.getLocation(), other.getLocation()) - other.getCollisionRadius();
            if (dist <= maxDist && dist < bestDist) {
                bestDist = dist;
                best = other;
            }
        }
        if (best == null) {
            return;
        }

        Vector2f lead = new Vector2f(best.getLocation());
        if (best.getVelocity() != null) {
            lead.x += best.getVelocity().x * MINE_LEAD_SECONDS;
            lead.y += best.getVelocity().y * MINE_LEAD_SECONDS;
        }
        float leadDist = Misc.getDistance(ship.getLocation(), lead);
        if (leadDist > maxDist) {
            float dir = Misc.getAngleInDegrees(ship.getLocation(), lead);
            lead = Misc.getUnitVectorAtDegreeAngle(dir);
            lead.scale(maxDist);
            Vector2f.add(lead, ship.getLocation(), lead);
        }
        for (MissileAPI m : engine.getMissiles()) {
            if (m != null && m.getOwner() == owner && "ae_mega_mine".equals(m.getProjectileSpecId())
                    && Misc.getDistance(m.getLocation(), lead) < 320f) {
                return;
            }
        }
        flags.setFlag(AIFlags.SYSTEM_TARGET_COORDS, 1.0f, lead);
        if (system == ship.getPhaseCloak()) {
            ship.giveCommand(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK, null, 0);
        } else {
            ship.useSystem();
        }
    }
}
