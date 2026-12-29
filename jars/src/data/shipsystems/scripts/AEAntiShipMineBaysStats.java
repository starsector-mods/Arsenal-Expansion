package data.shipsystems.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public class AEAntiShipMineBaysStats extends BaseShipSystemScript {

    public static final String MINE_WEAPON_ID = "ae_asmb_launcher";
    public static final int MAX_ACTIVE_MINES = 12;
    public static final int MINES_PER_BURST = 6;
    public static final float MINE_LAUNCH_INTERVAL = 0.15f;
    public static final float LAUNCH_SPEED = 45f;
    public static final float ARMING_TIME = 1.0f;

    // Alternating deployment order across the 6 flank/stern slots: 1, 3, 5, 2, 4, 6.
    private static final float[] BASE_ANGLES = {100f, 132f, 164f, 196f, 228f, 260f};
    private static final int[] LAUNCH_ORDER = {0, 2, 4, 1, 3, 5};

    public static final String MINES_KEY_PREFIX = "ae_asmb_mines_";
    private static final String INDEX_KEY_PREFIX = "ae_asmb_idx_";
    private static final String TIMER_KEY_PREFIX = "ae_asmb_timer_";
    private static final String ALL_MINES_KEY = "ae_asmb_all_mines";

    @SuppressWarnings("unchecked")
    private static List<MissileAPI> getAllMines(CombatEngineAPI engine) {
        Object existing = engine.getCustomData().get(ALL_MINES_KEY);
        if (existing instanceof List) {
            return (List<MissileAPI>) existing;
        }
        List<MissileAPI> all = new ArrayList<>();
        engine.getCustomData().put(ALL_MINES_KEY, all);
        return all;
    }

    public static void cleanupIfCombatOver(CombatEngineAPI engine) {
        if (engine == null || !engine.isCombatOver()) {
            return;
        }
        Object existing = engine.getCustomData().remove(ALL_MINES_KEY);
        if (existing instanceof List) {
            for (Object obj : (List<?>) existing) {
                if (obj instanceof MissileAPI) {
                    MissileAPI m = (MissileAPI) obj;
                    if (engine.isEntityInPlay(m)) {
                        engine.removeEntity(m);
                    }
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    public static List<MissileAPI> getActiveMines(CombatEngineAPI engine, ShipAPI ship) {
        String key = MINES_KEY_PREFIX + ship.getId();
        Object existing = engine.getCustomData().get(key);
        List<MissileAPI> mines;
        if (existing instanceof List) {
            mines = (List<MissileAPI>) existing;
        } else {
            mines = new ArrayList<>();
            engine.getCustomData().put(key, mines);
        }
        Iterator<MissileAPI> it = mines.iterator();
        while (it.hasNext()) {
            MissileAPI m = it.next();
            if (m == null || !engine.isEntityInPlay(m) || m.isExpired() || m.isFizzling() || m.isFading()) {
                it.remove();
            }
        }
        return mines;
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
        ShipAPI ship = (ShipAPI) stats.getEntity();
        String idxKey = INDEX_KEY_PREFIX + ship.getId();
        String timerKey = TIMER_KEY_PREFIX + ship.getId();

        if (state == State.ACTIVE) {
            int nextStep = engine.getCustomData().get(idxKey) instanceof Integer
                    ? (Integer) engine.getCustomData().get(idxKey) : 0;
            if (nextStep >= MINES_PER_BURST) {
                return;
            }

            float dt = engine.getElapsedInLastFrame() * stats.getTimeMult().getModifiedValue();
            if (dt <= 0f) {
                return;
            }
            float countdown = engine.getCustomData().get(timerKey) instanceof Float
                    ? (Float) engine.getCustomData().get(timerKey) : 0f;
            countdown -= dt;
            if (countdown > 0f) {
                engine.getCustomData().put(timerKey, countdown);
                return;
            }

            List<MissileAPI> mines = getActiveMines(engine, ship);
            if (mines.size() >= MAX_ACTIVE_MINES) {
                engine.getCustomData().put(idxKey, MINES_PER_BURST);
                return;
            }

            List<MissileAPI> allMines = getAllMines(engine);
            int slot = LAUNCH_ORDER[nextStep % LAUNCH_ORDER.length];
            float relAngle = BASE_ANGLES[slot] + MathUtils.getRandomNumberInRange(-8f, 8f);
            float spawnAngle = ship.getFacing() + relAngle;
            float spawnDist = ship.getCollisionRadius() + 45f;
            Vector2f spawnPoint = MathUtils.getPointOnCircumference(ship.getLocation(), spawnDist, spawnAngle);
            Vector2f launchVel = MathUtils.getPointOnCircumference(new Vector2f(), LAUNCH_SPEED, spawnAngle);

            CombatEntityAPI spawned = engine.spawnProjectile(ship, null, MINE_WEAPON_ID, spawnPoint, spawnAngle, launchVel);
            if (spawned instanceof MissileAPI) {
                MissileAPI mine = (MissileAPI) spawned;
                mine.setArmingTime(ARMING_TIME);
                mines.add(mine);
                allMines.add(mine);
                if (nextStep > 0) {
                    Global.getSoundPlayer().playSound("mine_ping", 0.7f + 0.06f * nextStep, 0.25f, spawnPoint, launchVel);
                }
            }

            float nextCountdown = (nextStep == 0 || countdown <= -MINE_LAUNCH_INTERVAL)
                    ? MINE_LAUNCH_INTERVAL
                    : countdown + MINE_LAUNCH_INTERVAL;
            engine.getCustomData().put(idxKey, nextStep + 1);
            engine.getCustomData().put(timerKey, nextCountdown);
        }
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
        engine.getCustomData().remove(INDEX_KEY_PREFIX + ship.getId());
        engine.getCustomData().remove(TIMER_KEY_PREFIX + ship.getId());
    }

    @Override
    public StatusData getStatusData(int index, State state, float effectLevel) {
        if (index == 0) {
            return new StatusData("deploying anti-ship mines", false);
        }
        return null;
    }
}
