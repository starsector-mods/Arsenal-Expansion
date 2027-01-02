package data.shipsystems.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.EveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI.SystemState;
import com.fs.starfarer.api.combat.ShipwideAIFlags.AIFlags;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.util.WeightedRandomPicker;
import data.scripts.AEShaderLibCompat;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;
import org.magiclib.util.MagicRender;

import java.awt.Color;
import java.util.List;

/**
 * Low-Tech Mega Mine system (ae_mega_mine) for the right-click defense slot:
 * deploys a single heavy 1200-HP Mega Mine (96su visual / 48su collision) at the cursor
 * or AI target with cordite-smoke, amber shockwave, and ordnance-spark burst. After a 1.6s
 * arming delay, it triggers when an enemy ship enters 160su (or at the end of its 10.0s fuse),
 * escalating smoothly over a 1.8s windup before releasing a split shockwave:
 * 600 HE (hits shields/armor) + 300 direct hull damage (bypassing shields/armor)
 * across a 420su radius with no friendly fire.
 */
public class AEMegaMineStats extends BaseShipSystemScript {

    public static final String MINE_WEAPON_ID = "ae_mega_mine_launcher";

    public static final float MINE_RANGE = 1000f;
    public static final float MIN_SPAWN_DIST = 95f;
    public static final float MIN_SPAWN_DIST_FRIGATE = 125f;
    public static final float FADE_IN_TIME = 0.55f;

    public static final float MEGA_ARM_TIME = 1.60f;
    public static final float MEGA_TRIGGER_RANGE = 160f;
    public static final float MEGA_WINDUP_TIME = 1.80f;
    public static final float MEGA_MAX_FUSE_TIME = 10.0f;
    public static final float MEGA_DAMAGE = 600f;
    public static final float MEGA_HULL_DAMAGE = 300f;
    public static final float MEGA_RUPTURE_DAMAGE = 150f;
    public static final float MEGA_RUPTURE_HULL_DAMAGE = 100f;
    public static final float MEGA_BLAST_RADIUS = 420f;
    public static final float MEGA_CORE_RADIUS = 250f;
    public static final float MEGA_IDLE_SPIN = 35f;
    public static final float MEGA_WINDUP_SPIN = 340f;

    private static final String FIRED_KEY_PREFIX = "ae_mega_mine_fired_";
    private static final String WINDUP_SFX_TIME_KEY = "ae_mega_mine_windup_sfx_time";
    private static final float WINDUP_SFX_MIN_GAP = 0.10f;
    private static final Color JITTER_COLOR = new Color(255, 140, 50, 85);
    private static final Color WARN_COLOR = new Color(255, 95, 35, 225);
    private static final Color ARM_FLASH_COLOR = new Color(255, 175, 85, 235);
    private static final Color CORDITE_SMOKE_COLOR = new Color(72, 54, 42, 200);
    private static final Color RIFT_SWIRL_COLOR = new Color(255, 130, 45, 195);
    private static final Color RING_COLLAPSE_COLOR = new Color(255, 165, 75, 125);
    private static final Color RING_EXPAND_COLOR = new Color(255, 120, 40, 100);
    private static final Color SHOCKWAVE_LEAD_COLOR = new Color(255, 205, 125, 195);
    private static final Color SHOCKWAVE_BLAST_COLOR = new Color(255, 145, 55, 225);
    private static final Color SHOCKWAVE_TRAIL_COLOR = new Color(255, 120, 40, 130);
    private static final Color SHOCKWAVE_CORE_COLOR = new Color(255, 240, 205, 255);
    private static final Color ARC_FRINGE_COLOR = new Color(255, 110, 30, 220);
    private static final Color ARC_CORE_COLOR = new Color(255, 235, 195, 255);
    private static final Color EXPLOSION_PARTICLE_COLOR = new Color(255, 145, 55, 255);
    private static final Color EXPLOSION_CORE_COLOR = new Color(255, 115, 35, 255);
    private static final Vector2f ZERO_VEL = new Vector2f();

    public static float getRange(ShipAPI ship) {
        if (ship == null) {
            return MINE_RANGE;
        }
        return ship.getMutableStats().getSystemRangeBonus().computeEffective(MINE_RANGE);
    }

    @Override
    public void apply(MutableShipStatsAPI stats, String id, State state, float effectLevel) {
        if (!(stats.getEntity() instanceof ShipAPI)) {
            return;
        }
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || engine.isPaused() || engine.isCombatOver()) {
            return;
        }
        if (state == State.IN || effectLevel < 1f) {
            return;
        }

        ShipAPI ship = (ShipAPI) stats.getEntity();
        String firedKey = FIRED_KEY_PREFIX + ship.getId();
        if (Boolean.TRUE.equals(engine.getCustomData().get(firedKey))) {
            return;
        }

        Vector2f target = ship.getMouseTarget();
        if (ship.getShipAI() != null && ship.getAIFlags().hasFlag(AIFlags.SYSTEM_TARGET_COORDS)) {
            Object custom = ship.getAIFlags().getCustom(AIFlags.SYSTEM_TARGET_COORDS);
            if (custom instanceof Vector2f) {
                target = new Vector2f((Vector2f) custom);
            }
        }
        if (target == null) {
            return;
        }
        target = new Vector2f(target);

        float dist = Misc.getDistance(ship.getLocation(), target);
        float max = getRange(ship) + ship.getCollisionRadius();
        if (dist > max) {
            float dir = Misc.getAngleInDegrees(ship.getLocation(), target);
            target = Misc.getUnitVectorAtDegreeAngle(dir);
            target.scale(max);
            Vector2f.add(target, ship.getLocation(), target);
        }

        target = findClearLocation(engine, target);
        if (target == null) {
            return;
        }

        engine.getCustomData().put(firedKey, Boolean.TRUE);
        spawnMegaMine(engine, ship, target);
    }

    private void spawnMegaMine(CombatEngineAPI engine, ShipAPI source, Vector2f mineLoc) {
        Vector2f currLoc = Misc.getPointAtRadius(mineLoc, 20f + (float) Math.random() * 25f);
        float start = (float) Math.random() * 360f;
        for (float angle = start; angle < start + 390f; angle += 30f) {
            if (angle != start) {
                Vector2f offset = Misc.getUnitVectorAtDegreeAngle(angle);
                offset.scale(65f + (float) Math.random() * 30f);
                currLoc = Vector2f.add(mineLoc, offset, new Vector2f());
            }
            for (MissileAPI other : engine.getMissiles()) {
                if (!other.isMine()) {
                    continue;
                }
                if (Misc.getDistance(currLoc, other.getLocation()) < other.getCollisionRadius() + 65f) {
                    currLoc = null;
                    break;
                }
            }
            if (currLoc != null) {
                break;
            }
        }
        if (currLoc == null) {
            currLoc = Misc.getPointAtRadius(mineLoc, 20f + (float) Math.random() * 25f);
        }

        CombatEntityAPI spawned = engine.spawnProjectile(
                source, null, MINE_WEAPON_ID, currLoc, (float) Math.random() * 360f, null);
        if (!(spawned instanceof MissileAPI)) {
            return;
        }
        MissileAPI mine = (MissileAPI) spawned;
        mine.setMine(true);
        mine.setArmingTime(9999f);
        mine.getVelocity().set(0f, 0f);
        mine.fadeOutThenIn(FADE_IN_TIME);

        float spinSign = Math.random() < 0.5 ? 1f : -1f;
        mine.setAngularVelocity(spinSign * MEGA_IDLE_SPIN);

        spawnDeployVfx(engine, source, mine, currLoc);
        Global.getSoundPlayer().playSound("proximity_charge_launcher_fire", 0.82f, 1.05f, currLoc, ZERO_VEL);

        engine.addPlugin(createMegaMinePlugin(mine, source, spinSign));
    }

    private void spawnDeployVfx(CombatEngineAPI engine, ShipAPI source, MissileAPI mine, Vector2f arrivalLoc) {
        // 1. Subtle projector discharge on the launching ship's hull edge facing the target
        if (source != null && source.getLocation() != null) {
            float dirToMine = Misc.getAngleInDegrees(source.getLocation(), arrivalLoc);
            float hullEdgeDist = Math.max(40f, source.getCollisionRadius() * 0.72f);
            Vector2f emitterLoc = MathUtils.getPointOnCircumference(source.getLocation(), hullEdgeDist, dirToMine);
            Vector2f shipVel = source.getVelocity() != null ? source.getVelocity() : ZERO_VEL;

            engine.addHitParticle(emitterLoc, shipVel, 95f, 0.85f, 0.22f, ARM_FLASH_COLOR);
            engine.addSmoothParticle(emitterLoc, shipVel, 140f, 0.55f, 0.30f, RIFT_SWIRL_COLOR);
            for (int i = 0; i < 2; i++) {
                float arcAngle = dirToMine + (i == 0 ? 32f : -32f) + MathUtils.getRandomNumberInRange(-10f, 10f);
                Vector2f arcEnd = MathUtils.getPointOnCircumference(emitterLoc, 55f, arcAngle);
                engine.spawnEmpArcVisual(emitterLoc, source, arcEnd, source, 10f, ARC_FRINGE_COLOR, ARC_CORE_COLOR);
            }
        }

        // 2. Arrival ordnance burst: dark cordite smoke cloud + expanding amber blast swirl
        engine.addNebulaSmokeParticle(
                arrivalLoc, ZERO_VEL, 215f, 1.45f, 0.12f, 0.30f, 0.65f, CORDITE_SMOKE_COLOR);
        engine.addSwirlyNebulaParticle(
                arrivalLoc, ZERO_VEL, 155f, 1.65f, 0.15f, 0.30f, 0.55f, RIFT_SWIRL_COLOR, true);
        engine.addHitParticle(arrivalLoc, ZERO_VEL, 220f, 0.95f, 0.06f, 0.30f, ARC_CORE_COLOR);
        engine.addSmoothParticle(arrivalLoc, ZERO_VEL, 290f, 0.65f, 0.10f, 0.45f, ARM_FLASH_COLOR);

        // 3. Dual counter-rotating displacement rings using AE's effect circle sprite
        if (MagicRender.screenCheck(0.25f, arrivalLoc)) {
            SpriteAPI ringSprite = Global.getSettings().getSprite("AE_fx", "ae_effectcircle1");
            if (ringSprite != null) {
                float startAngle = MathUtils.getRandomNumberInRange(0f, 360f);
                // Collapsing lock-in ring
                MagicRender.battlespace(
                        ringSprite,
                        new Vector2f(arrivalLoc),
                        new Vector2f(),
                        new Vector2f(360f, 360f),
                        new Vector2f(-540f, -540f),
                        startAngle,
                        180f,
                        RING_COLLAPSE_COLOR,
                        true,
                        0.04f,
                        0.10f,
                        0.28f
                );
                // Expanding shockwave ring
                MagicRender.battlespace(
                        ringSprite,
                        new Vector2f(arrivalLoc),
                        new Vector2f(),
                        new Vector2f(115f, 115f),
                        new Vector2f(520f, 520f),
                        startAngle + 45f,
                        -140f,
                        RING_EXPAND_COLOR,
                        true,
                        0.03f,
                        0.08f,
                        0.36f
                );
            }
            if (Global.getSettings().getModManager().isModEnabled("shaderLib")) {
                AEShaderLibCompat.spawnShockwaveRipple(arrivalLoc, 240f, 18f, 0.45f, 0.25f);
            }
        }

        // 4. Four radial crackling arcs snapping inward onto the materializing Mega Mine + radial sparks
        float baseArcAngle = MathUtils.getRandomNumberInRange(0f, 360f);
        for (int i = 0; i < 4; i++) {
            float angle = baseArcAngle + i * 90f + MathUtils.getRandomNumberInRange(-18f, 18f);
            float dist = MathUtils.getRandomNumberInRange(125f, 175f);
            Vector2f outerPt = MathUtils.getPointOnCircumference(arrivalLoc, dist, angle);
            engine.spawnEmpArcVisual(outerPt, null, arrivalLoc, mine, 14f, ARC_FRINGE_COLOR, ARC_CORE_COLOR);
        }
        for (int i = 0; i < 10; i++) {
            float sparkAngle = MathUtils.getRandomNumberInRange(0f, 360f);
            float sparkSpeed = MathUtils.getRandomNumberInRange(90f, 210f);
            Vector2f sparkVel = MathUtils.getPointOnCircumference(new Vector2f(), sparkSpeed, sparkAngle);
            Vector2f sparkPos = MathUtils.getPointOnCircumference(arrivalLoc,
                    MathUtils.getRandomNumberInRange(24f, 48f), sparkAngle);
            engine.addHitParticle(sparkPos, sparkVel,
                    MathUtils.getRandomNumberInRange(8f, 16f), 0.9f,
                    MathUtils.getRandomNumberInRange(0.22f, 0.45f), ARM_FLASH_COLOR);
        }
    }

    private EveryFrameCombatPlugin createMegaMinePlugin(
            final MissileAPI mine, final ShipAPI source, final float spinSign) {
        final Vector2f lastLoc = new Vector2f(mine.getLocation());
        final int owner = source != null ? source.getOwner() : mine.getOwner();
        return new BaseEveryFrameCombatPlugin() {
            float elapsed = 0f;
            float windupRemaining = -1f;
            float pulseCooldown = 0f;
            float emberCooldown = 0f;
            boolean armedCuePlayed = false;
            boolean climaxCuePlayed = false;

            @Override
            public void advance(float amount, List<InputEventAPI> events) {
                CombatEngineAPI engine = Global.getCombatEngine();
                if (engine == null || engine.isPaused()) {
                    return;
                }
                if (engine.isCombatOver()) {
                    engine.removePlugin(this);
                    return;
                }

                // Destroyed early by PD before full detonation
                if (!engine.isEntityInPlay(mine) || mine.isExpired() || mine.getHitpoints() <= 0f) {
                    engine.removePlugin(this);
                    detonateMegaMine(engine, source, mine, lastLoc, false);
                    return;
                }

                if (mine.getLocation() != null) {
                    lastLoc.set(mine.getLocation());
                }
                mine.getVelocity().set(0f, 0f);
                elapsed += amount;

                // Deploy jitter
                if (elapsed <= FADE_IN_TIME) {
                    float alpha = mine.getCurrentBaseAlpha();
                    float jitterLevel = alpha < 0.5f ? alpha * 2f : (1f - alpha) * 2f;
                    float jitterRangeBonus = (1f - alpha) * 55f;
                    mine.setJitter(this, Misc.setAlpha(JITTER_COLOR, 85), jitterLevel, 14, 0f, jitterRangeBonus);
                }

                // Arming lock-in pulse
                if (!armedCuePlayed && elapsed >= MEGA_ARM_TIME) {
                    armedCuePlayed = true;
                    engine.addHitParticle(lastLoc, ZERO_VEL, 260f, 0.55f, 0.28f, ARM_FLASH_COLOR);
                }

                // Active smooth windup countdown (1.8s eased spin, color, ring pulses, embers -> climax flash)
                if (windupRemaining >= 0f) {
                    windupRemaining -= amount;
                    float w = Math.max(0f, Math.min(1f, 1f - windupRemaining / MEGA_WINDUP_TIME));
                    float ease = w * w * (3f - 2f * w);
                    float spin = MEGA_IDLE_SPIN + (MEGA_WINDUP_SPIN - MEGA_IDLE_SPIN) * ease;
                    mine.setAngularVelocity(spinSign * spin);

                    // Smoothly shift color from warm amber -> hot orange-red -> white-hot in final moments
                    Color windupColor = blendColor(
                            w < 0.72f ? ARM_FLASH_COLOR : WARN_COLOR,
                            w < 0.72f ? WARN_COLOR : SHOCKWAVE_CORE_COLOR,
                            w < 0.72f ? (w / 0.72f) : ((w - 0.72f) / 0.28f)
                    );
                    float jitterLevel = 0.14f + 0.86f * ease;
                    float jitterRange = 4f + 22f * ease;
                    int jitterCopies = 4 + Math.round(6f * ease);
                    mine.setJitter(this, windupColor, jitterLevel, jitterCopies, jitterRange);

                    // Accelerating rhythmic warning pulses (0.42s -> 0.11s), throttled globally
                    pulseCooldown -= amount;
                    if (pulseCooldown <= 0f) {
                        pulseCooldown = 0.42f - 0.31f * ease;
                        float now = engine.getTotalElapsedTime(false);
                        Object lastSfxObj = engine.getCustomData().get(WINDUP_SFX_TIME_KEY);
                        float lastSfx = lastSfxObj instanceof Float ? (Float) lastSfxObj : -999f;
                        if (now - lastSfx >= WINDUP_SFX_MIN_GAP) {
                            engine.getCustomData().put(WINDUP_SFX_TIME_KEY, now);
                            float pitch = 0.72f + 0.56f * ease;
                            float vol = 0.58f + 0.36f * ease;
                            Global.getSoundPlayer().playSound("launch_flare_1", pitch, vol, lastLoc, ZERO_VEL);
                        }
                        if (MagicRender.screenCheck(0.25f, lastLoc)) {
                            engine.addHitParticle(lastLoc, ZERO_VEL, 180f + 160f * ease, 0.45f + 0.4f * ease, 0.22f, windupColor);
                            SpriteAPI pulseRing = Global.getSettings().getSprite("AE_fx", "ae_effectcircle1");
                            if (pulseRing != null) {
                                float startSize = 110f + 70f * ease;
                                float growth = 420f + 260f * ease;
                                MagicRender.battlespace(
                                        pulseRing,
                                        new Vector2f(lastLoc),
                                        new Vector2f(),
                                        new Vector2f(startSize, startSize),
                                        new Vector2f(growth, growth),
                                        MathUtils.getRandomNumberInRange(0f, 360f),
                                        spinSign * (40f + 80f * ease),
                                        Misc.scaleAlpha(windupColor, 0.45f + 0.35f * ease),
                                        true,
                                        0.04f,
                                        0.06f,
                                        Math.max(0.16f, 0.34f - 0.14f * ease)
                                );
                            }
                        }
                    }

                    // Smooth venting sparks / heat glow escalating past 30% windup
                    if (w > 0.30f) {
                        emberCooldown -= amount;
                        if (emberCooldown <= 0f) {
                            emberCooldown = 0.09f - 0.055f * ease;
                            float a = MathUtils.getRandomNumberInRange(0f, 360f);
                            float spd = MathUtils.getRandomNumberInRange(65f, 165f) * (0.6f + 0.6f * ease);
                            Vector2f pos = MathUtils.getPointOnCircumference(lastLoc, MathUtils.getRandomNumberInRange(18f, 44f), a);
                            Vector2f vel = MathUtils.getPointOnCircumference(new Vector2f(), spd, a);
                            engine.addHitParticle(pos, vel, MathUtils.getRandomNumberInRange(7f, 14f), 0.85f, 0.28f, windupColor);
                        }
                    }

                    // Final 0.22s bright white-hot swell right before detonation
                    if (!climaxCuePlayed && windupRemaining <= 0.22f) {
                        climaxCuePlayed = true;
                        engine.addSmoothParticle(lastLoc, ZERO_VEL, 380f, 0.85f, 0.08f, 0.24f, SHOCKWAVE_CORE_COLOR);
                    }

                    if (windupRemaining <= 0f) {
                        engine.removePlugin(this);
                        detonateMegaMine(engine, source, mine, lastLoc, true);
                    }
                    return;
                }

                mine.setAngularVelocity(spinSign * MEGA_IDLE_SPIN);

                // Trigger on enemy ship proximity or end of fuse
                if (elapsed >= MEGA_ARM_TIME
                        && (hasEnemyShipInRange(engine, owner, mine, lastLoc) || elapsed >= MEGA_MAX_FUSE_TIME)) {
                    windupRemaining = MEGA_WINDUP_TIME;
                    pulseCooldown = 0f;
                    emberCooldown = 0f;
                }
            }
        };
    }

    private static Color blendColor(Color a, Color b, float t) {
        float c = Math.max(0f, Math.min(1f, t));
        int r = Math.round(a.getRed() + (b.getRed() - a.getRed()) * c);
        int g = Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * c);
        int bl = Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * c);
        int al = Math.round(a.getAlpha() + (b.getAlpha() - a.getAlpha()) * c);
        return new Color(r, g, bl, al);
    }

    private boolean hasEnemyShipInRange(CombatEngineAPI engine, int owner, MissileAPI mine, Vector2f loc) {
        float mineR = mine.getCollisionRadius();
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other.getOwner() == owner || !other.isAlive() || other.isHulk()
                    || other.isFighter() || other.isDrone() || other.isShuttlePod() || other.isPhased()
                    || other.getLocation() == null) {
                continue;
            }
            ShipAPI.HullSize hs = other.getHullSize();
            if (hs != ShipAPI.HullSize.FRIGATE && hs != ShipAPI.HullSize.DESTROYER
                    && hs != ShipAPI.HullSize.CRUISER && hs != ShipAPI.HullSize.CAPITAL_SHIP) {
                continue;
            }
            float edgeDist = Misc.getDistance(loc, other.getLocation()) - other.getCollisionRadius() - mineR;
            if (edgeDist <= MEGA_TRIGGER_RANGE) {
                return true;
            }
        }
        return false;
    }

    private void detonateMegaMine(CombatEngineAPI engine, ShipAPI source, MissileAPI mine,
                                  Vector2f loc, boolean fullBlast) {
        float dmg = fullBlast ? MEGA_DAMAGE : MEGA_RUPTURE_DAMAGE;
        float hullDmg = fullBlast ? MEGA_HULL_DAMAGE : MEGA_RUPTURE_HULL_DAMAGE;
        if (source != null) {
            float mult = source.getMutableStats().getMissileWeaponDamageMult().getModifiedValue();
            dmg *= mult;
            hullDmg *= mult;
        }
        float radius = fullBlast ? MEGA_BLAST_RADIUS : 200f;
        float core = fullBlast ? MEGA_CORE_RADIUS : 115f;

        DamagingExplosionSpec spec = new DamagingExplosionSpec(
                0.12f,
                radius,
                core,
                dmg,
                dmg * 0.5f,
                CollisionClass.PROJECTILE_NO_FF,
                CollisionClass.PROJECTILE_NO_FF,
                3.5f,
                4.5f,
                1.15f,
                fullBlast ? 240 : 110,
                EXPLOSION_PARTICLE_COLOR,
                EXPLOSION_CORE_COLOR
        );
        spec.setDamageType(DamageType.HIGH_EXPLOSIVE);
        spec.setShowGraphic(true);
        spec.setUseDetailedExplosion(true);
        engine.spawnDamagingExplosion(spec, source, loc, false);
        int owner = source != null ? source.getOwner() : (mine != null ? mine.getOwner() : -1);
        applyShockwaveHullDamage(engine, source, owner, loc, hullDmg, radius, core);
        spawnDetonationShockwave(engine, loc, fullBlast);

        if (fullBlast) {
            Global.getSoundPlayer().playSound("system_orion_device_explosion", 0.95f, 1.0f, loc, ZERO_VEL);
        } else {
            Global.getSoundPlayer().playSound("explosion_missile", 0.85f, 1.0f, loc, ZERO_VEL);
        }
        if (mine != null && engine.isEntityInPlay(mine)) {
            engine.removeEntity(mine);
        }
    }

    private void applyShockwaveHullDamage(CombatEngineAPI engine, ShipAPI source, int owner,
                                          Vector2f loc, float dmg, float radius, float core) {
        if (loc == null || dmg <= 0f || radius <= 0f) {
            return;
        }
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other.getOwner() == owner || !other.isAlive() || other.isHulk()
                    || other.isPhased() || other.getLocation() == null) {
                continue;
            }
            float centerDist = Misc.getDistance(loc, other.getLocation());
            float edgeDist = Math.max(0f, centerDist - other.getCollisionRadius());
            if (edgeDist > radius) {
                continue;
            }
            float falloff = 1f;
            if (edgeDist > core && radius > core) {
                falloff = 1f - 0.5f * ((edgeDist - core) / (radius - core));
            }
            float hitDmg = Math.max(1f, dmg * falloff);
            float dir = Misc.getAngleInDegrees(other.getLocation(), loc);
            Vector2f hitPt = MathUtils.getPointOnCircumference(
                    other.getLocation(), Math.min(other.getCollisionRadius(), centerDist), dir);

            float hp = other.getHitpoints();
            if (hitDmg >= hp) {
                // Route lethal hit through applyDamage so Starsector awards kill credit and spawns destruction effects
                other.setHitpoints(1f);
                engine.applyDamage(other, hitPt, Math.max(1000f, hp * 20f), DamageType.HIGH_EXPLOSIVE, 0f, true, false, source, false);
            } else {
                other.setHitpoints(hp - hitDmg);
            }
            if (!other.isFighter() && !other.isDrone() && !other.isShuttlePod() && MagicRender.screenCheck(0.25f, hitPt)) {
                engine.addFloatingDamageText(hitPt, hitDmg, EXPLOSION_PARTICLE_COLOR, other, source);
            }
        }
    }

    private void spawnDetonationShockwave(CombatEngineAPI engine, Vector2f loc, boolean fullBlast) {
        if (loc == null) {
            return;
        }
        float s = fullBlast ? 1.17f : 0.60f;

        // White-hot core flash
        engine.addHitParticle(loc, ZERO_VEL, 420f * s, 1.0f, 0.08f, 0.30f * s + 0.1f, SHOCKWAVE_CORE_COLOR);
        engine.addSmoothParticle(loc, ZERO_VEL, 560f * s, 0.72f, 0.08f, 0.52f * s + 0.15f, EXPLOSION_PARTICLE_COLOR);

        // Expanding radial cordite smoke ring
        int puffs = fullBlast ? 16 : 8;
        float baseAngle = MathUtils.getRandomNumberInRange(0f, 360f);
        for (int i = 0; i < puffs; i++) {
            float angle = baseAngle + i * (360f / puffs) + MathUtils.getRandomNumberInRange(-10f, 10f);
            float speed = MathUtils.getRandomNumberInRange(130f, 240f) * s;
            Vector2f pos = MathUtils.getPointOnCircumference(loc, 32f * s, angle);
            Vector2f vel = MathUtils.getPointOnCircumference(new Vector2f(), speed, angle);
            engine.addNebulaSmokeParticle(
                    pos,
                    vel,
                    MathUtils.getRandomNumberInRange(85f, 145f) * s,
                    1.65f,
                    0.10f,
                    0.28f,
                    MathUtils.getRandomNumberInRange(0.70f, 1.10f),
                    CORDITE_SMOKE_COLOR
            );
        }

        if (!MagicRender.screenCheck(0.3f, loc)) {
            return;
        }

        float startAngle = MathUtils.getRandomNumberInRange(0f, 360f);
        // 1. Fast leading pressure wave (crisp outer ring)
        SpriteAPI leadRing = Global.getSettings().getSprite("AE_fx", "ae_effectcircle1");
        if (leadRing != null) {
            MagicRender.battlespace(
                    leadRing,
                    new Vector2f(loc),
                    new Vector2f(),
                    new Vector2f(70f * s, 70f * s),
                    new Vector2f(1920f * s, 1920f * s),
                    startAngle,
                    40f,
                    SHOCKWAVE_LEAD_COLOR,
                    true,
                    0.03f,
                    0.06f,
                    fullBlast ? 0.36f : 0.25f
            );
        }

        // 2. Fiery shockwave blast ring (vanilla explosion_ring0.png)
        SpriteAPI blastRing = Global.getSettings().getSprite("AE_fx", "ae_shockwave_ring");
        if (blastRing != null) {
            MagicRender.battlespace(
                    blastRing,
                    new Vector2f(loc),
                    new Vector2f(),
                    new Vector2f(90f * s, 90f * s),
                    new Vector2f(1200f * s, 1200f * s),
                    startAngle + 25f,
                    -28f,
                    SHOCKWAVE_BLAST_COLOR,
                    true,
                    0.04f,
                    0.10f,
                    fullBlast ? 0.48f : 0.32f
            );
        }

        // 3. Secondary trailing heat ripple (shields256ringd.png)
        SpriteAPI trailRing = Global.getSettings().getSprite("AE_fx", "ae_ring_ripple");
        if (trailRing != null) {
            MagicRender.battlespace(
                    trailRing,
                    new Vector2f(loc),
                    new Vector2f(),
                    new Vector2f(55f * s, 55f * s),
                    new Vector2f(940f * s, 940f * s),
                    startAngle + 110f,
                    65f,
                    SHOCKWAVE_TRAIL_COLOR,
                    true,
                    0.05f,
                    0.10f,
                    fullBlast ? 0.56f : 0.38f
            );
        }

        // 4. Optional GraphicsLib optical shockwave ripple
        if (Global.getSettings().getModManager().isModEnabled("shaderLib")) {
            AEShaderLibCompat.spawnShockwaveRipple(
                    loc,
                    fullBlast ? 560f : 310f,
                    fullBlast ? 38f : 20f,
                    fullBlast ? 0.72f : 0.45f,
                    fullBlast ? 0.45f : 0.28f
            );
        }
    }

    public Vector2f findClearLocation(CombatEngineAPI engine, Vector2f dest) {
        if (isLocationClear(engine, dest)) {
            return dest;
        }
        float incr = 50f;
        WeightedRandomPicker<Vector2f> tested = new WeightedRandomPicker<>();
        for (float distIndex = 1f; distIndex <= 32f; distIndex *= 2f) {
            float start = (float) Math.random() * 360f;
            for (float angle = start; angle < start + 360f; angle += 60f) {
                Vector2f loc = Misc.getUnitVectorAtDegreeAngle(angle);
                loc.scale(incr * distIndex);
                Vector2f.add(dest, loc, loc);
                tested.add(loc);
                if (isLocationClear(engine, loc)) {
                    return loc;
                }
            }
        }
        return tested.isEmpty() ? dest : tested.pick();
    }

    public boolean isLocationClear(CombatEngineAPI engine, Vector2f loc) {
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other.isShuttlePod() || other.isFighter()) {
                continue;
            }
            Vector2f otherLoc = other.isPiece() ? other.getLocation() : other.getShieldCenterEvenIfNoShield();
            float otherR = other.isPiece() ? other.getCollisionRadius() : other.getShieldRadiusEvenIfNoShield();
            float checkDist = other.isFrigate() ? MIN_SPAWN_DIST_FRIGATE : MIN_SPAWN_DIST;
            if (Misc.getDistance(loc, otherLoc) < otherR + checkDist) {
                return false;
            }
        }
        for (CombatEntityAPI other : engine.getAsteroids()) {
            if (Misc.getDistance(loc, other.getLocation()) < other.getCollisionRadius() + MIN_SPAWN_DIST) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void unapply(MutableShipStatsAPI stats, String id) {
        if (!(stats.getEntity() instanceof ShipAPI)) {
            return;
        }
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null) {
            return;
        }
        ShipAPI ship = (ShipAPI) stats.getEntity();
        engine.getCustomData().remove(FIRED_KEY_PREFIX + ship.getId());
    }

    @Override
    public String getInfoText(ShipSystemAPI system, ShipAPI ship) {
        if (system == null || ship == null || system.isOutOfAmmo() || system.getState() != SystemState.IDLE) {
            return null;
        }
        Vector2f target = ship.getMouseTarget();
        if (target == null) {
            return null;
        }
        float dist = Misc.getDistance(ship.getLocation(), target);
        float max = getRange(ship) + ship.getCollisionRadius();
        return dist > max ? "OUT OF RANGE" : "READY";
    }

    @Override
    public boolean isUsable(ShipSystemAPI system, ShipAPI ship) {
        return ship != null && (ship.getShipAI() != null || ship.getMouseTarget() != null);
    }

    @Override
    public StatusData getStatusData(int index, State state, float effectLevel) {
        return null;
    }
}
