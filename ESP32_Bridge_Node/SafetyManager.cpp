/**
 * @file SafetyManager.cpp
 * @brief Implementation of SafetyManager
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#include "SafetyManager.h"

SafetyManager::SafetyManager()
  : _nrfLinkUp(false)
  , _usValid(false)
  , _floatValid(false)
  , _mismatch(false)
  , _alarms(0)
  , _pumpRemote(false)
  , _flowDetected(false)
  , _mode(static_cast<SensorMode>(DEFAULT_SENSOR_MODE))
  , _requireBothAgree(DEFAULT_REQUIRE_BOTH_AGREE)
  , _lowPct(DEFAULT_LOW_LEVEL_PCT)
  , _highPct(DEFAULT_HIGH_LEVEL_PCT)
  , _lastDesiredState(false)
{
}

void SafetyManager::setInputs(bool nrfLinkUp, bool usValid, bool floatValid,
                              bool mismatch, uint16_t alarmFlags,
                              bool pumpRemoteState, bool flowDetected) {
  _nrfLinkUp    = nrfLinkUp;
  _usValid      = usValid;
  _floatValid   = floatValid;
  _mismatch     = mismatch;
  _alarms       = alarmFlags;
  _pumpRemote   = pumpRemoteState;
  _flowDetected = flowDetected;
}

void SafetyManager::setThresholds(uint8_t lowPct, uint8_t highPct) {
  if (lowPct < 100) _lowPct = lowPct;
  if (highPct <= 100 && highPct > _lowPct) _highPct = highPct;
}

bool SafetyManager::computePumpAction(bool& desiredState, uint8_t& reason) {
  // Default: keep pump in current state
  desiredState = _lastDesiredState;
  reason = REASON_USER;
  bool actionNeeded = false;

  // --- Priority 1: PUMP SAFETY ---
  // If NRF link is down, immediately shut off pump
  if (!_nrfLinkUp) {
    if (_pumpRemote || _lastDesiredState) {
      desiredState = false;
      reason = REASON_NRF_TIMEOUT;
      _alarms |= ALARM_NRF_TIMEOUT;
      actionNeeded = true;
    }
    _lastDesiredState = desiredState;
    return actionNeeded;
  }

  // --- Priority 1b: Watchdog reset on remote ---
  if (_alarms & ALARM_WATCHDOG_RESET) {
    if (_pumpRemote || _lastDesiredState) {
      desiredState = false;
      reason = REASON_WATCHDOG;
      actionNeeded = true;
    }
    _lastDesiredState = desiredState;
    return actionNeeded;
  }

  // --- Priority 1c: Dry run detected by Arduino ---
  if (_alarms & ALARM_DRY_RUN) {
    if (_pumpRemote || _lastDesiredState) {
      desiredState = false;
      reason = REASON_DRY_RUN;
      actionNeeded = true;
    }
    _lastDesiredState = desiredState;
    return actionNeeded;
  }

  // --- Priority 2: Sensor mismatch / failure ---
  if (_mismatch) {
    _alarms |= ALARM_MISMATCH;
    if (_requireBothAgree && _mode == SENSOR_MODE_HYBRID) {
      // In hybrid require-both mode, mismatch => pump off
      if (_pumpRemote || _lastDesiredState) {
        desiredState = false;
        reason = REASON_MISMATCH;
        actionNeeded = true;
      }
      _lastDesiredState = desiredState;
      return actionNeeded;
    }
  }

  if (_alarms & ALARM_SENSOR_FAIL) {
    if (_pumpRemote || _lastDesiredState) {
      desiredState = false;
      reason = REASON_SENSOR_FAIL;
      actionNeeded = true;
    }
    _lastDesiredState = desiredState;
    return actionNeeded;
  }

  // --- Priority 3: Level-based automatic control ---
  // Note: actual level percentage is provided by app; we trust sensor fail flags
  // For now, automatic pump control based on level is performed in the app and
  // sent as user command. Here we only enforce safety.
  _lastDesiredState = desiredState;
  return actionNeeded;
}

bool SafetyManager::hasCriticalAlarm() const {
  static const uint16_t CRITICAL = ALARM_NRF_TIMEOUT | ALARM_WATCHDOG_RESET |
                                   ALARM_DRY_RUN | ALARM_PUMP_FAULT |
                                   ALARM_FLOW_TIMEOUT | ALARM_OVERCURRENT |
                                   ALARM_EMERGENCY;
  return (_alarms & CRITICAL) != 0;
}
