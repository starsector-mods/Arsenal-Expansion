package data.shipsystems.scripts.ai;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatFleetManagerAPI;
import com.fs.starfarer.api.combat.CombatTaskManagerAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAIScript;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import com.fs.starfarer.api.combat.ShipwideAIFlags.AIFlags;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import data.shipsystems.scripts.AEECMRelayStats;
import data.shipsystems.scripts.AESympatheticSubsystemsScript;
import org.lazywizard.lazylib.MathUtils;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Tactical AI for Clio's ECM Relay Node (ae_ecm_relay):
 *  - Stations AI Clios behind an active allied Theseus like cautious supplicants (without overriding
 *    explicit player task assignments), fanning out neatly behind the battlecruiser's stern.
 *  - When Theseus turns Sympathetic Subsystems off (or none is active), spreads Clios out to
 *    escort and supply the largest nearby allied combat ships instead.
 *  - Reacts quickly to incoming missile salvos or heavy torpedoes (stays up to 92% flux).
 *  - Coordinates overlap with nearby allied Clios and merges into an active Theseus's field.
 *  - Uses hysteresis so it does not flicker the toggle on/off every second.
 */
public class AEECMRelayAI implements ShipSystemAIScript {

    private static final float THREAT_BUFFER = 140f;
    private static final float ENGAGEMENT_CHECK_RANGE = 2000f;
    private static final float HEAVY_MISSILE_DAMAGE = 400f;
    private static final float IDLE_GRACE_SECONDS = 1.5f;
    private static final float SUPPLICANT_SEARCH_RANGE = AEECMRelayStats.RELAY_LINK_RANGE;
    private static final float SUPPLICANT_BEHIND_OFFSET = 220f;
    private static final float SUPPLICANT_ARC_STEP_DEG = 34f;

    private ShipAPI ship;
    private ShipSystemAPI system;
    private ShipwideAIFlags flags;
    private CombatEngineAPI engine;
    private final IntervalUtil tracker = new IntervalUtil(0.25f, 0.35f);
    private float idleElapsed = 0f;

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
        if (ship.getFluxTracker().isOverloadedOrVenting()) {
            idleElapsed = 0f;
            return;
        }

        tracker.advance(amount);
        if (!tracker.intervalElapsed()) {
            return;
        }

        int owner = ship.getOwner();
        updateSupplicantPositioning(owner);

        boolean active = system.isActive();
        float fluxLevel = ship.getFluxLevel();
        boolean hasHost = AESympatheticSubsystemsScript.findActiveRelayHost(
                engine, ship, AEECMRelayStats.RELAY_LINK_RANGE) != null;
        float activeRange = hasHost ? AEECMRelayStats.LINKED_RANGE : AEECMRelayStats.RANGE;
        float scanRange = activeRange + THREAT_BUFFER;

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
        boolean enemiesInBattle = hasEnemies || !AIUtils.getNearbyEnemies(ship, ENGAGEMENT_CHECK_RANGE).isEmpty();
        boolean allyRelayNearby = hasNearbyAlliedRelay(owner);
        boolean canRelay = hasHost && hasNearbyAlliedShip(owner, activeRange);
        boolean linkInCombat = hasHost && enemiesInBattle;

        boolean hasPurpose = anyMissile || hasEnemies || (canRelay && enemiesInBattle) || linkInCombat;
        if (hasPurpose) {
            idleElapsed = 0f;
        } else {
            idleElapsed += 0.3f;
        }

        if (!AIUtils.canUseSystemThisFrame(ship)) {
            return;
        }

        if (!active) {
            float maxOnFlux = urgentMissile ? 0.88f : (canRelay || allyRelayNearby || linkInCombat ? 0.78f : 0.72f);
            if (fluxLevel < maxOnFlux && (urgentMissile || hasEnemies || anyMissile || (canRelay && enemiesInBattle) || linkInCombat)) {
                ship.useSystem();
            }
        } else {
            float maxKeepFlux = urgentMissile ? 0.92f : (canRelay || linkInCombat ? 0.88f : 0.85f);
            if (fluxLevel > maxKeepFlux || idleElapsed >= IDLE_GRACE_SECONDS) {
                idleElapsed = 0f;
                ship.useSystem();
            }
        }
    }

    /**
     * When an allied Theseus has Sympathetic Subsystems active, keeps unassigned AI Clios
     * tucked behind its stern like supplicants. When Theseus turns off (or none is active),
     * spreads Clios out to escort and supply the largest nearby allied combat ships instead.
     * Always respects explicit player task assignments.
     */
    private void updateSupplicantPositioning(int owner) {
        if (flags == null || ship.getShipAI() == null) {
            return;
        }
        CombatFleetManagerAPI fm = engine.getFleetManager(owner);
        if (fm != null) {
            CombatTaskManagerAPI tm = fm.getTaskManager(false);
            if (tm != null && tm.getAssignmentFor(ship) != null) {
                return;
            }
        }

        ShipAPI activeTheseus = AESympatheticSubsystemsScript.findActiveRelayHost(
                engine, ship, SUPPLICANT_SEARCH_RANGE);
        if (activeTheseus != null && activeTheseus.getLocation() != null) {
            int slotIndex = getAlliedRelayIndex(owner, activeTheseus.getLocation());
            float offsetAngle;
            if (slotIndex == 0) {
                offsetAngle = 0f;
            } else {
                int ringStep = (slotIndex + 1) / 2;
                float sign = (slotIndex % 2 == 1) ? 1f : -1f;
                offsetAngle = sign * Math.min(80f, ringStep * SUPPLICANT_ARC_STEP_DEG);
            }

            float dist = activeTheseus.getCollisionRadius() + ship.getCollisionRadius() + SUPPLICANT_BEHIND_OFFSET;
            float rearAngle = activeTheseus.getFacing() + 180f + offsetAngle;
            Vector2f slotPos = MathUtils.getPointOnCircumference(activeTheseus.getLocation(), dist, rearAngle);

            flags.setFlag(AIFlags.ESCORT_OTHER_SHIP, 1.0f, activeTheseus);
            flags.setFlag(AIFlags.TIMID_ESCORT, 1.0f);
            flags.setFlag(AIFlags.MOVEMENT_DEST, 1.0f, slotPos);
            return;
        }

        // No active Theseus: peel off and distribute across the largest nearby allied combat ships
        ShipAPI escortTarget = pickFleetSupplyTarget(owner);
        if (escortTarget == null || escortTarget.getLocation() == null) {
            return;
        }
        boolean isStrike = ship.getVariant() != null
                && ship.getVariant().getHullVariantId().toLowerCase().contains("strike");
        float sideSign = (getAlliedRelayIndex(owner, ship.getLocation()) % 2 == 0) ? 1f : -1f;
        float dist = escortTarget.getCollisionRadius() + ship.getCollisionRadius() + (isStrike ? 130f : 180f);
        float angle = isStrike
                ? escortTarget.getFacing() + sideSign * 75f
                : escortTarget.getFacing() + 180f + sideSign * 28f;
        Vector2f slotPos = MathUtils.getPointOnCircumference(escortTarget.getLocation(), dist, angle);

        flags.setFlag(AIFlags.ESCORT_OTHER_SHIP, 1.0f, escortTarget);
        if (!isStrike) {
            flags.setFlag(AIFlags.TIMID_ESCORT, 1.0f);
        }
        flags.setFlag(AIFlags.MOVEMENT_DEST, 1.0f, slotPos);
    }

    private ShipAPI pickFleetSupplyTarget(int owner) {
        List<ShipAPI> candidates = new ArrayList<>();
        List<ShipAPI> idleTheseusFallback = new ArrayList<>();
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other == ship || other.getOwner() != owner || !other.isAlive() || other.isHulk()
                    || other.isFighter() || other.isDrone() || other.isShuttlePod() || other.getLocation() == null) {
                continue;
            }
            ShipSystemAPI sys = other.getSystem();
            if (sys != null && AEECMRelayStats.SYSTEM_ID.equals(sys.getId())) {
                continue;
            }
            float dist = Misc.getDistance(ship.getLocation(), other.getLocation());
            if (dist > SUPPLICANT_SEARCH_RANGE) {
                continue;
            }
            if (sys != null && AESympatheticSubsystemsScript.SYSTEM_ID.equals(sys.getId())) {
                idleTheseusFallback.add(other);
            } else {
                candidates.add(other);
            }
        }
        if (candidates.isEmpty()) {
            candidates = idleTheseusFallback;
        }
        if (candidates.isEmpty()) {
            return null;
        }
        candidates.sort((a, b) -> {
            int sizeCmp = Integer.compare(hullPriority(b.getHullSize()), hullPriority(a.getHullSize()));
            if (sizeCmp != 0) {
                return sizeCmp;
            }
            int distCmp = Float.compare(
                    Misc.getDistance(ship.getLocation(), a.getLocation()),
                    Misc.getDistance(ship.getLocation(), b.getLocation()));
            if (distCmp != 0) {
                return distCmp;
            }
            return a.getId().compareTo(b.getId());
        });
        int relayIdx = getAlliedRelayIndex(owner, ship.getLocation());
        return candidates.get(relayIdx % candidates.size());
    }

    private static int hullPriority(ShipAPI.HullSize size) {
        if (size == ShipAPI.HullSize.CAPITAL_SHIP) return 4;
        if (size == ShipAPI.HullSize.CRUISER) return 3;
        if (size == ShipAPI.HullSize.DESTROYER) return 2;
        if (size == ShipAPI.HullSize.FRIGATE) return 1;
        return 0;
    }

    private int getAlliedRelayIndex(int owner, Vector2f refLoc) {
        List<ShipAPI> siblings = new ArrayList<>();
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other.getOwner() != owner || !other.isAlive() || other.isHulk()
                    || other.getLocation() == null) {
                continue;
            }
            ShipSystemAPI sys = other.getSystem();
            if (sys != null && AEECMRelayStats.SYSTEM_ID.equals(sys.getId())
                    && Misc.getDistance(other.getLocation(), refLoc) <= SUPPLICANT_SEARCH_RANGE) {
                siblings.add(other);
            }
        }
        siblings.sort(Comparator.comparing(ShipAPI::getId));
        int idx = siblings.indexOf(ship);
        return idx >= 0 ? idx : 0;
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
