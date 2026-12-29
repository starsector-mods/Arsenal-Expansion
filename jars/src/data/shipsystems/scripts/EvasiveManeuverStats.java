package data.shipsystems.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;

import java.awt.Color;

public class EvasiveManeuverStats extends BaseShipSystemScript {
  public static final Color JITTER_COLOR = new Color(255, 175, 255, 255);
  public static final float JITTER_FADE_TIME = 0.5F;
  public static final float SHIP_ALPHA_MULT = 0.25F;
  public static final float VULNERABLE_FRACTION = 0.0F;
  public static final float INCOMING_DAMAGE_MULT = 0.25F;
  public static final float MAX_TIME_MULT = 1.0F;

  protected Object STATUSKEY2 = new Object();

  public static float getMaxTimeMult(MutableShipStatsAPI stats) {
    return 1.0F + (MAX_TIME_MULT - 1.0F) * stats.getDynamic().getValue("phase_time_mult");
  }

  protected void maintainStatus(ShipAPI playerShip, State state, float effectLevel) {
    ShipSystemAPI cloak = playerShip.getPhaseCloak();
    if (cloak == null) {
      cloak = playerShip.getSystem();
    }
    if (cloak == null) {
      return;
    }
    if (effectLevel > 0.0F) {
      CombatEngineAPI engine = Global.getCombatEngine();
      if (engine == null) {
        return;
      }
      String text = getMaxTimeMult(playerShip.getMutableStats()) > 1.0F ? "time flow altered" : "phased";
      engine.maintainStatusForPlayerShip(
          STATUSKEY2,
          cloak.getSpecAPI().getIconSpriteName(),
          cloak.getDisplayName(),
          text,
          false);
    }
  }

  @Override
  public void apply(MutableShipStatsAPI stats, String id, State state, float effectLevel) {
    if (!(stats.getEntity() instanceof ShipAPI)) {
      return;
    }
    CombatEngineAPI engine = Global.getCombatEngine();
    if (engine == null) {
      return;
    }
    ShipAPI ship = (ShipAPI) stats.getEntity();
    boolean player = ship == engine.getPlayerShip();
    String key = id + "_" + ship.getId();

    if (player) {
      maintainStatus(ship, state, effectLevel);
    }

    if (engine.isPaused()) {
      return;
    }

    if (state == State.COOLDOWN || state == State.IDLE) {
      unapply(stats, id);
      return;
    }

    if (state == State.IN || state == State.ACTIVE || state == State.OUT) {
      ship.setPhased(true);
      ship.setExtraAlphaMult(1.0F - (1.0F - SHIP_ALPHA_MULT) * effectLevel);
      ship.setApplyExtraAlphaToEngines(true);

      float shipTimeMult = 1.0F + (getMaxTimeMult(stats) - 1.0F) * effectLevel;
      stats.getTimeMult().modifyMult(key, shipTimeMult);
      if (player && shipTimeMult > 1.0F) {
        engine.getTimeMult().modifyMult(key, 1.0F / shipTimeMult);
      } else {
        engine.getTimeMult().unmodify(key);
      }
    }
  }

  @Override
  public void unapply(MutableShipStatsAPI stats, String id) {
    if (!(stats.getEntity() instanceof ShipAPI)) {
      return;
    }
    ShipAPI ship = (ShipAPI) stats.getEntity();
    String key = id + "_" + ship.getId();

    CombatEngineAPI engine = Global.getCombatEngine();
    if (engine != null) {
      engine.getTimeMult().unmodify(key);
    }
    stats.getTimeMult().unmodify(key);

    ship.setPhased(false);
    ship.setExtraAlphaMult(1.0F);
    ship.setApplyExtraAlphaToEngines(false);

    stats.getMaxSpeed().unmodify(key);
    stats.getMaxTurnRate().unmodify(key);
    stats.getTurnAcceleration().unmodify(key);
    stats.getAcceleration().unmodify(key);
    stats.getDeceleration().unmodify(key);
  }

  @Override
  public StatusData getStatusData(int index, State state, float effectLevel) {
    return null;
  }
}
