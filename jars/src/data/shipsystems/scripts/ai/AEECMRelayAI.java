package data.shipsystems.scripts.ai;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAIScript;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import data.shipsystems.scripts.AEECMRelayStats;
import data.shipsystems.scripts.AESympatheticSubsystemsScript;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;

/**
 * Tactical AI for Clio's ECM Relay Node (ae_ecm_relay):
 *  - Reacts quickly to incoming missile salvos or heavy torpedoes (stays up to 92% flux).
 *  - Coordinates overlap with nearby allied Clios when enemies or missiles enter range.
 *  - Extends an active allied Theseus's Sympathetic Subsystems aura to nearby allies.
 *  - Uses hysteresis so it does not flicker the toggle on/off every second.
 */
public class AEECMRelayAI implements ShipSystemAIScript {

    private static final float THREAT_BUFFER = 140f;
    private static final float HEAVY_MISSILE_DAMAGE = 400f;
    private static final float IDLE_GRACE_SECONDS = 1.5f;

    private ShipAPI ship;
    private ShipSystemAPI system;
    private CombatEngineAPI engine;
    private final IntervalUtil tracker = new IntervalUtil(0.25f, 0.35f);
    private float idleElapsed = 0f;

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
            idleElapsed = 0f;
            return;
        }

        tracker.advance(amount);
        if (!tracker.intervalElapsed()) {
            return;
        }

        boolean active = system.isActive();
        float fluxLevel = ship.getFluxLevel();
        boolean hasHost = AESympatheticSubsystemsScript.findActiveRelayHost(
                engine, ship, AEECMRelayStats.RELAY_LINK_RANGE) != null;
        float activeRange = hasHost ? AEECMRelayStats.LINKED_RANGE : AEECMRelayStats.RANGE;
        float scanRange = activeRange + THREAT_BUFFER;
        int owner = ship.getOwner();

        int hostileMissiles = 0;
        boolean heavyMissile = false;
        for (MissileAPI m : engine.getMissiles()) {
            if (m == null || m.getOwner() == owner || m.isMine() || m.isFlare()
                    || m.isExpired() || m.isFizzling() || m.getLocation() == null) {
                continue;
            }
            if (Misc.getDistance(ship.getLocation(), m.getLocation()) <= scanRange + ship.getCollisionRadius()) {
                hostileMissiles++;
                if (m.getDamageAmount() >= HEAVY_MISSILE_DAMAGE) {
                    heavyMissile = true;
                }
            }
        }
        boolean urgentMissile = heavyMissile || hostileMissiles >= 2;
        boolean anyMissile = hostileMissiles > 0;

        boolean hasEnemies = !AIUtils.getNearbyEnemies(ship, scanRange).isEmpty();
        boolean allyRelayNearby = hasNearbyAlliedRelay(owner);
        boolean canRelay = hasHost && hasNearbyAlliedShip(owner, activeRange);

        boolean hasPurpose = anyMissile || hasEnemies || canRelay;
        if (hasPurpose) {
            idleElapsed = 0f;
        } else {
            idleElapsed += 0.3f;
        }

        if (!AIUtils.canUseSystemThisFrame(ship)) {
            return;
        }

        if (!active) {
            float maxOnFlux = urgentMissile ? 0.88f : (canRelay || allyRelayNearby ? 0.78f : 0.72f);
            if (fluxLevel < maxOnFlux && (urgentMissile || hasEnemies || anyMissile || canRelay)) {
                ship.useSystem();
            }
        } else {
            float maxKeepFlux = urgentMissile ? 0.92f : (canRelay ? 0.88f : 0.85f);
            if (fluxLevel > maxKeepFlux || idleElapsed >= IDLE_GRACE_SECONDS) {
                idleElapsed = 0f;
                ship.useSystem();
            }
        }
    }

    private boolean hasNearbyAlliedShip(int owner, float range) {
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other == ship || other.getOwner() != owner || !other.isAlive() || other.isHulk()
                    || other.isFighter() || other.isDrone() || other.isShuttlePod() || other.getLocation() == null) {
                continue;
            }
            if (Misc.getDistance(ship.getLocation(), other.getLocation()) <= range) {
                return true;
            }
        }
        return false;
    }

    private boolean hasNearbyAlliedRelay(int owner) {
        float linkDist = AEECMRelayStats.RANGE * 1.6f;
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other == ship || other.getOwner() != owner || !other.isAlive() || other.isHulk()
                    || other.getLocation() == null) {
                continue;
            }
            ShipSystemAPI sys = other.getSystem();
            if (sys != null && AEECMRelayStats.SYSTEM_ID.equals(sys.getId()) && sys.isActive()
                    && Misc.getDistance(ship.getLocation(), other.getLocation()) <= linkDist) {
                return true;
            }
        }
        return false;
    }
}
