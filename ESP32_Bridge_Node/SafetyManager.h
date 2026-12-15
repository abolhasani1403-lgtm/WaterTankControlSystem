/**
 * @file SafetyManager.h
 * @brief Safety state machine for ESP32 node
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#ifndef SAFETY_MANAGER_H
#define SAFETY_MANAGER_H

#include <Arduino.h>
#include "Config.h"
#include "Protocol.h"

/**
 * @brief Aggregates alarm conditions and decides pump command
 *
 * Priority order (per spec):
 *   1) Pump safety
 *   2) Dry-run prevention
 *   3) Measurement accuracy
 *   4) NRF stability
 *   5) Display
 *   6) UI
 */
class SafetyManager {
public:
  SafetyManager();

  /// Set current system inputs (called each loop)
  void setInputs(bool nrfLinkUp, bool usValid, bool floatValid,
                 bool mismatch, uint16_t alarmFlags,
                 bool pumpRemoteState, bool flowDetected);

  /// Set mode flags
  void setRequireBothAgree(bool v) { _requireBothAgree = v; }
  void setSensorMode(SensorMode m) { _mode = m; }
  void setThresholds(uint8_t lowPct, uint8_t highPct);

  /// Compute desired pump action. Returns true if a command should be sent.
  /// Output is the desired pump state (true=ON)
  bool computePumpAction(bool& desiredState, uint8_t& reason);

  /// Get aggregated alarm flags
  uint16_t getAlarmFlags() const { return _alarms; }

  /// True if any critical alarm present
  bool hasCriticalAlarm() const;

  /// Reset alarms
  void clearAlarms() { _alarms = 0; }

private:
  bool       _nrfLinkUp;
  bool       _usValid;
  bool       _floatValid;
  bool       _mismatch;
  uint16_t   _alarms;
  bool       _pumpRemote;
  bool       _flowDetected;
  SensorMode _mode;
  bool       _requireBothAgree;
  uint8_t    _lowPct;
  uint8_t    _highPct;
  bool       _lastDesiredState;
};

#endif /* SAFETY_MANAGER_H */
