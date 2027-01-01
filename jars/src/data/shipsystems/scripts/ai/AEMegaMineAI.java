package data.shipsystems.scripts.ai;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatFleetManagerAPI;
import com.fs.starfarer.api.combat.CombatTaskManagerAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.ShipSystemAIScript;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI.SystemState;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import com.fs.starfarer.api.combat.ShipwideAIFlags.AIFlags;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import data.shipsystems.scripts.AEMegaMineStats;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;

import java.util.ArrayList;
import java.util.List;

/**
 * Tactical AI for the Vanquish's Anti-Ship Mine Bay (ae_mega_mine):
 *  - Manages engage/retreat posture for unassigned shieldless Vanquish hulls (hull + flux + local odds)
 *    because vanilla AI under-values hull loss when a capital has zero shield flux.
 *  - Scores mine targets for the 3.4s arm+windup fuse (prefers capitals, cruisers, overloaded/venting,
 *    slow/closing ships, and enemy clusters; skips fast frigates unless pursuing or disabled).
 *  - Conserves charges across 3->2->1 ammo tiers and drops blocking mines behind itself while retreating.
 */
public class AEMegaMineAI implements ShipSystemAIScript {

    private static final float BASE_LEAD_SECONDS = 2.4f;
    private static final float MAX_LEAD_DIST = 340f;
    private static final float MINE_SPACING = 340f;
    private static final float CLUSTER_RADIUS = 380f;
    private static final float LOCAL_SCAN_RANGE = 1150f;
    private static final float ENGAGE_RANGE = 780f;

    private ShipAPI ship;
    private ShipSystemAPI system;
    private ShipwideAIFlags flags;
    private CombatEngineAPI engine;
    private final IntervalUtil tracker = new IntervalUtil(0.30f, 0.45f);

    @Override
    public void init(ShipAPI ship, ShipSystemAPI system, ShipwideAIFlags flags, CombatEngineAPI engine) {
        this.ship = ship;
        // Starsector's SpecStore/M.createSystemAI always passes ship.getSystem() to CUSTOM AI scripts,
        // even when ae_mega_mine is mounted in the right-click phaseCloak slot.
        ShipSystemAPI cloak = ship != null ? ship.getPhaseCloak() : null;
        this.system = (cloak != null && "ae_mega_mine".equals(cloak.getId())) ? cloak : system;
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

        int owner = ship.getOwner();
        boolean retreating = updatePosture(owner);

        if (system.isOutOfAmmo() || system.getState() != SystemState.IDLE) {
            return;
        }
        if (ship.getFluxTracker().isOverloadedOrVenting() || ship.getFluxLevel() > 0.88f) {
            return;
        }

        float maxDist = AEMegaMineStats.getRange(ship) + ship.getCollisionRadius();
        List<ShipAPI> enemies = new ArrayList<>();
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other.getOwner() == owner || !other.isAlive() || other.isHulk()
                    || other.isFighter() || other.isDrone() || other.isShuttlePod() || other.isPhased()
                    || other.getLocation() == null) {
                continue;
            }
            enemies.add(other);
        }
        if (enemies.isEmpty()) {
            return;
        }

        Vector2f dropCoords = retreating
                ? pickRetreatBlockCoords(enemies, maxDist)
                : pickOffensiveMineCoords(enemies, maxDist);
        if (dropCoords == null) {
            return;
        }

        for (MissileAPI m : engine.getMissiles()) {
            if (m != null && m.getOwner() == owner && "ae_mega_mine".equals(m.getProjectileSpecId())
                    && Misc.getDistance(m.getLocation(), dropCoords) < MINE_SPACING) {
                return;
            }
        }

        flags.setFlag(AIFlags.SYSTEM_TARGET_COORDS, 1.0f, dropCoords);
        if (system == ship.getPhaseCloak()) {
            ship.giveCommand(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK, null, 0);
        } else {
            ship.useSystem();
        }
    }

    /**
     * Nudges unassigned AI Vanquish posture based on hull, flux, and local combat weight.
     * Returns true when the ship should fight defensively / disengage.
     */
    private boolean updatePosture(int owner) {
        float hull = ship.getHullLevel();
        float flux = ship.getFluxLevel();
        boolean orderOverride = false;
        CombatFleetManagerAPI fm = engine.getFleetManager(owner);
        if (fm != null) {
            CombatTaskManagerAPI tm = fm.getTaskManager(false);
            orderOverride = tm != null && tm.getAssignmentFor(ship) != null;
        }

        float enemyWeight = 0f;
        float allyWeight = shipWeight(ship.getHullSize());
        int nearbyHeavyEnemies = 0;
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other == ship || !other.isAlive() || other.isHulk()
                    || other.isFighter() || other.isDrone() || other.isShuttlePod() || other.getLocation() == null) {
                continue;
            }
            float dist = Misc.getDistance(ship.getLocation(), other.getLocation()) - other.getCollisionRadius();
            if (dist > LOCAL_SCAN_RANGE) {
                continue;
            }
            float w = shipWeight(other.getHullSize());
            if (other.getOwner() == owner) {
                allyWeight += w;
            } else {
                enemyWeight += w;
                if (dist <= 900f && (other.getHullSize() == HullSize.CAPITAL_SHIP || other.getHullSize() == HullSize.CRUISER)) {
                    nearbyHeavyEnemies++;
                }
            }
        }

        boolean outnumbered = enemyWeight >= allyWeight * 1.9f && nearbyHeavyEnemies >= 2;
        boolean shouldRetreat = hull < 0.45f
                || flux > 0.85f
                || (hull < 0.65f && (flux > 0.72f || outnumbered));

        if (!orderOverride && ship.getShipAI() != null) {
            if (shouldRetreat) {
                flags.setFlag(AIFlags.BACKING_OFF, 0.7f);
                flags.setFlag(AIFlags.DO_NOT_PURSUE, 0.7f);
                if (hull < 0.35f || flux > 0.88f) {
                    flags.setFlag(AIFlags.RUN_QUICKLY, 0.7f);
                }
                ShipSystemAPI jets = ship.getSystem();
                if (jets != null && "ae_auxiliaryjets".equals(jets.getId())
                        && jets.getState() == SystemState.IDLE && !jets.isOutOfAmmo()
                        && AIUtils.canUseSystemThisFrame(ship)) {
                    ship.useSystem();
                }
            } else if (hull >= 0.70f && flux < 0.60f && enemyWeight < allyWeight * 1.7f && nearbyHeavyEnemies > 0) {
                flags.setFlag(AIFlags.DO_NOT_BACK_OFF, 0.6f);
                flags.setFlag(AIFlags.MANEUVER_RANGE_FROM_TARGET, 0.6f, ENGAGE_RANGE);
            } else if (enemyWeight > 0f && !outnumbered) {
                flags.setFlag(AIFlags.MANEUVER_RANGE_FROM_TARGET, 0.6f, ENGAGE_RANGE);
            }
        }

        return shouldRetreat || flags.hasFlag(AIFlags.BACKING_OFF) || flags.hasFlag(AIFlags.RUN_QUICKLY);
    }

    private Vector2f pickRetreatBlockCoords(List<ShipAPI> enemies, float maxDist) {
        ShipAPI pursuer = null;
        float bestDist = Float.MAX_VALUE;
        for (ShipAPI e : enemies) {
            float dist = Misc.getDistance(ship.getLocation(), e.getLocation()) - e.getCollisionRadius();
            if (dist > maxDist) {
                continue;
            }
            boolean dangerous = e.getHullSize() == HullSize.CAPITAL_SHIP
                    || e.getHullSize() == HullSize.CRUISER
                    || e.getHullSize() == HullSize.DESTROYER
                    || dist <= 650f;
            if (dangerous && dist < bestDist) {
                bestDist = dist;
                pursuer = e;
            }
        }
        if (pursuer == null) {
            return null;
        }
        // Hold last charge for close or heavy pursuers
        if (system.getAmmo() <= 1 && bestDist > 750f
                && pursuer.getHullSize() != HullSize.CAPITAL_SHIP && pursuer.getHullSize() != HullSize.CRUISER) {
            return null;
        }
        // Drop directly across the chase line between pursuer and Vanquish
        Vector2f pLoc = pursuer.getLocation();
        Vector2f sLoc = ship.getLocation();
        Vector2f drop = new Vector2f(
                pLoc.x + (sLoc.x - pLoc.x) * 0.35f,
                pLoc.y + (sLoc.y - pLoc.y) * 0.35f
        );
        return clampToRange(drop, maxDist);
    }

    private Vector2f pickOffensiveMineCoords(List<ShipAPI> enemies, float maxDist) {
        int ammo = system.getAmmo();
        float minScore = ammo >= 3 ? 35f : (ammo == 2 ? 55f : 85f);

        ShipAPI best = null;
        float bestScore = minScore;
        for (ShipAPI e : enemies) {
            float dist = Misc.getDistance(ship.getLocation(), e.getLocation()) - e.getCollisionRadius();
            if (dist > maxDist) {
                continue;
            }

            float score = sizeScore(e.getHullSize());
            boolean disabled = e.getFluxTracker().isOverloadedOrVenting() || e.getEngineController().isFlamedOut();
            if (disabled) {
                score += 90f;
            }

            float speed = e.getVelocity() != null ? e.getVelocity().length() : 0f;
            if (speed < 45f) {
                score += 35f;
            } else if (speed < 80f) {
                score += 20f;
            } else if (e.getHullSize() == HullSize.FRIGATE && !disabled) {
                score -= 40f;
            }

            if (isClosingTowardShip(e)) {
                score += 25f;
            }

            for (ShipAPI other : enemies) {
                if (other == e) continue;
                if (Misc.getDistance(e.getLocation(), other.getLocation()) <= CLUSTER_RADIUS) {
                    score += (other.getHullSize() == HullSize.CAPITAL_SHIP || other.getHullSize() == HullSize.CRUISER) ? 35f : 15f;
                }
            }

            if (score > bestScore) {
                bestScore = score;
                best = e;
            }
        }
        if (best == null) {
            return null;
        }

        boolean stationary = best.getFluxTracker().isOverloadedOrVenting() || best.getEngineController().isFlamedOut();
        float leadTime = stationary ? 0.3f : (isClosingTowardShip(best) ? 1.8f : BASE_LEAD_SECONDS);
        Vector2f lead = new Vector2f(best.getLocation());
        if (best.getVelocity() != null && best.getVelocity().lengthSquared() > 1f) {
            float dx = best.getVelocity().x * leadTime;
            float dy = best.getVelocity().y * leadTime;
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len > MAX_LEAD_DIST) {
                float scale = MAX_LEAD_DIST / len;
                dx *= scale;
                dy *= scale;
            }
            lead.x += dx;
            lead.y += dy;
        }
        return clampToRange(lead, maxDist);
    }

    private boolean isClosingTowardShip(ShipAPI enemy) {
        if (enemy.getVelocity() == null || enemy.getVelocity().lengthSquared() < 100f) {
            return false;
        }
        float toShipX = ship.getLocation().x - enemy.getLocation().x;
        float toShipY = ship.getLocation().y - enemy.getLocation().y;
        return (enemy.getVelocity().x * toShipX + enemy.getVelocity().y * toShipY) > 0f;
    }

    private Vector2f clampToRange(Vector2f point, float maxDist) {
        float dist = Misc.getDistance(ship.getLocation(), point);
        if (dist <= maxDist) {
            return point;
        }
        float dir = Misc.getAngleInDegrees(ship.getLocation(), point);
        Vector2f clamped = Misc.getUnitVectorAtDegreeAngle(dir);
        clamped.scale(maxDist);
        Vector2f.add(clamped, ship.getLocation(), clamped);
        return clamped;
    }

    private static float sizeScore(HullSize size) {
        if (size == HullSize.CAPITAL_SHIP) return 100f;
        if (size == HullSize.CRUISER) return 60f;
        if (size == HullSize.DESTROYER) return 25f;
        return -15f;
    }

    private static float shipWeight(HullSize size) {
        if (size == HullSize.CAPITAL_SHIP) return 4f;
        if (size == HullSize.CRUISER) return 2f;
        if (size == HullSize.DESTROYER) return 1f;
        return 0.5f;
    }
}
