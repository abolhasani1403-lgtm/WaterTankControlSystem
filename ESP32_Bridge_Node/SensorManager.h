/**
 * @file SensorManager.h
 * @brief Manages HC-SR04 ultrasonic and float switches on ESP32
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#ifndef SENSOR_MANAGER_H
#define SENSOR_MANAGER_H

#include <Arduino.h>
#include "Config.h"
#include "Protocol.h"

/**
 * @brief Manages all level sensors (ultrasonic + floats)
 *
 * Supports three modes:
 *  - Ultrasonic Only
 *  - Float Only
 *  - Hybrid (industrial): ultrasonic primary, floats as fail-safe
 */
class SensorManager {
public:
  SensorManager();

  /// Initialize pins and hardware
  void begin();

  /// Call from main loop at regular intervals
  void update();

  /// Get latest ultrasonic distance in mm (0 if invalid)
  uint16_t getUltrasonicMm() const { return _ultrasonicMm; }

  /// Get latest water level in mm (0 if invalid)
  uint16_t getLevelMm() const { return _levelMm; }

  /// Get level as percentage (0-100, 255 = invalid)
  uint8_t getLevelPercent() const { return _levelPct; }

  /// Float states (raw, after debounce)
  bool getFloatLow() const { return _floatLowState; }
  bool getFloatHigh() const { return _floatHighState; }

  /// Health flags
  bool isUltrasonicValid() const { return _usValid; }
  bool isFloatLowValid() const { return _floatLowValid; }
  bool isFloatHighValid() const { return _floatHighValid; }

  /// Mismatch detection (in Hybrid mode)
  bool hasMismatch() const { return _mismatch; }

  /// Bitmask of failed sensors (AlarmFlag bits)
  uint16_t getSensorFailFlags() const { return _sensorFailFlags; }

  /// Set sensor mode (from app)
  void setSensorMode(SensorMode mode) { if (_mode != mode) { _mode = mode; _usLatchedFallback = false; _mismatch = false; _sensorFailFlags &= ~ALARM_ULTRASONIC_BAD; _lastValidUsMs = millis(); } }
  void setHallHighDist(uint16_t distMm) { _hallHighDistMm = distMm; }

  /// Set tank parameters (from app)
  void setTankParams(uint16_t heightMm, uint16_t diameterMm,
                     uint16_t sensorOffsetMm, uint16_t fullDistMm,
                     int16_t offsetMm, float calibration);

  /// Get current sensor mode
  SensorMode getMode() const { return _mode; }

  /// Reset alarm flags (called after alarm acknowledged)
  void resetAlarms() { _sensorFailFlags = 0; _mismatch = false; _usLatchedFallback = false; _lastValidUsMs = millis(); }
  void setRemoteInputs(uint16_t usMm, bool usValid, bool fLow, bool fHigh) {
    _remoteUsMm = usMm; _remoteUsValid = usValid; _remoteFloatLow = fLow; _remoteFloatHigh = fHigh; _hasRemote = true;
  }

private:
  /// Read raw ultrasonic distance
  uint16_t readUltrasonic();

  /// Read float switches with debounce
  void readFloats();

  /// Compute level from ultrasonic distance
  void computeLevel();

  /// Cross-check ultrasonic vs floats (hybrid mode)
  void crossCheck();

  // ---- Hardware state ----
  uint16_t _ultrasonicMm;
  uint16_t _levelMm;
  uint8_t  _levelPct;
  bool     _usValid;
  bool     _floatLowState;
  bool     _floatHighState;
  bool     _floatLowValid;
  bool     _floatHighValid;
  bool     _mismatch;
  bool     _usLatchedFallback;
  uint16_t _sensorFailFlags;

  // ---- Debounce state ----
  bool     _rawFloatLow;
  bool     _rawFloatHigh;
  uint32_t _lastFloatLowChange;
  uint32_t _lastFloatHighChange;

  // ---- Configuration ----
  SensorMode _mode;
  uint16_t _tankHeightMm;
  uint16_t _tankDiameterMm;
  uint16_t _sensorOffsetMm;
  uint16_t _fullDistMm;
  int16_t  _offsetMm;
  float    _calibration;
  uint16_t _hallHighDistMm;

  // ---- Timing ----
  uint32_t _lastSampleMs;
  uint32_t _lastValidUsMs;
  uint32_t _lastValidFloatMs;

  // ---- Statistics ----
  uint32_t _totalUsReadings;
  uint32_t _failedUsReadings;
  bool     _hasRemote = false;
  uint16_t _remoteUsMm = 0;
  bool     _remoteUsValid = false;
  bool     _remoteFloatLow = false;
  bool     _remoteFloatHigh = false;
};

#endif /* SENSOR_MANAGER_H */
