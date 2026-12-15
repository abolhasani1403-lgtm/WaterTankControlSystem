/**
 * @file SystemManager.h
 * @brief Top-level coordinator for ESP32 node
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#ifndef SYSTEM_MANAGER_H
#define SYSTEM_MANAGER_H

#include <Arduino.h>
#include <esp_system.h>
#include <esp_task_wdt.h>
#include <Preferences.h>
#include "Config.h"
#include "Protocol.h"
#include "SensorManager.h"
#include "NRFManager.h"
#include "BLEManager.h"
#include "SafetyManager.h"

/**
 * @brief Holds all runtime settings received from app (NO EEPROM)
 */
struct AppSettings {
  SensorMode sensorMode;
  uint16_t tankHeightMm;
  uint16_t tankDiameterMm;
  uint16_t sensorOffsetMm;
  uint16_t fullDistMm;
  int16_t  offsetMm;
  float    calibration;
  uint8_t  lowLevelPct;
  uint8_t  highLevelPct;
  uint16_t flowCheckSec;
  uint16_t pumpRetryMin;
  uint16_t nrfTimeoutMs;
  uint8_t  pumpActiveHigh;
  uint16_t flowPulsePerLiter;
  uint16_t flowMinPulses;
  uint16_t minFlowMlMin;
  bool     setControlEnabled;
  uint8_t  enableWatchdog;
  uint8_t  nrfChannel;
  uint8_t  nrfPaLevel;
  uint8_t  nrfDataRate;
  bool     requireBothAgree;
  bool     autoControlEnabled;
  bool     manualPumpOverride;
  bool     manualPumpState;

  AppSettings() {
    sensorMode         = static_cast<SensorMode>(DEFAULT_SENSOR_MODE);
    tankHeightMm       = DEFAULT_TANK_HEIGHT_MM;
    tankDiameterMm     = DEFAULT_TANK_DIAMETER_MM;
    sensorOffsetMm     = DEFAULT_SENSOR_OFFSET_MM;
    fullDistMm         = DEFAULT_FULL_DISTANCE_MM;
    offsetMm           = 0;
    calibration        = 1.0f;
    lowLevelPct        = DEFAULT_LOW_LEVEL_PCT;
    highLevelPct       = DEFAULT_HIGH_LEVEL_PCT;
    flowCheckSec       = FLOW_CHECK_TIMEOUT_SEC;
    pumpRetryMin       = FLOW_RETRY_MINUTES;
    nrfTimeoutMs       = NRF_TIMEOUT_MS;
    pumpActiveHigh     = 1;
    flowPulsePerLiter  = 450;
    flowMinPulses      = 1;
    minFlowMlMin       = 200;
    setControlEnabled  = false;
    enableWatchdog     = 1;
    nrfChannel         = NRF_CHANNEL;
    nrfPaLevel         = 3;
    nrfDataRate        = 0;
    requireBothAgree   = DEFAULT_REQUIRE_BOTH_AGREE;
    autoControlEnabled = true;
    manualPumpOverride = false;
    manualPumpState    = false;
  }
};

/**
 * @brief Central coordinator
 */
class SystemManager {
public:
  SystemManager();

  /// Initialize everything
  void begin();

  /// Main loop tick (call from loop())
  void update();

  /// Get sub-managers
  SensorManager&  sensors()  { return _sensors; }
  NRFManager&     nrf()      { return _nrf; }
  BLEManager&     ble()      { return _ble; }
  SafetyManager&  safety()   { return _safety; }

  /// Get current settings
  const AppSettings& settings() const { return _settings; }

  /// Get current state
  SystemState getState() const { return _state; }
  ConnectionState getBleState() const { return _bleState; }
  ConnectionState getNrfState() const { return _nrfState; }

  /// Get aggregated alarm flags (from local + remote)
  uint16_t getAlarmFlags() const;

  /// Get firmware version string
  const char* getFwVersion() const { return FW_VERSION_STRING; }

  /// Get boot count (incremented on each reset, but not persisted)
  uint32_t getBootCount() const { return _bootCount; }

  /// Get watchdog reset flag
  bool wasWatchdogReset() const { return _wdtReset; }

  /// Total uptime
  uint32_t getUptimeMs() const { return millis(); }

  /// Last status payload from Arduino (cached)
  const StatusRspPayload& getRemoteStatus() const { return _remoteStatus; }

  /// Last sensor data sent
  const SensorDataPayload& getLastSensorData() const { return _lastSensorData; }

private:
  /// Process incoming JSON from app
  void handleAppJson(const String& json);

  /// Send telemetry JSON to app
  void sendTelemetry();

  /// Send status JSON to app
  void sendStatus();

  /// Send diagnostics JSON to app
  void sendDiagnostics();

  /// Send alarm JSON to app
  void sendAlarmJson(uint16_t flags, uint8_t code);

  /// Build sensor data payload
  void buildSensorData(SensorDataPayload& out);

  /// Apply settings to sub-managers
  void applySettings();

  /// Heartbeat to Arduino
  void doHeartbeat();

  /// Detect reset cause
  void detectResetCause();

  /// Configure watchdog
  void configureWatchdog();

  /// Feed watchdog
  void feedWatchdog();

  /// Load/save 24h smart schedule in NVS
  void loadSmartSchedule();
  void saveSettingsNvs();
  void loadSettingsNvs();
  bool     _emergencyLock = false;
  bool     _desiredPumpState = false;
  uint32_t _lastCmdSentMs = 0;
  uint8_t  _cmdRetryCount = 0;
  void saveSmartSchedule();
  uint8_t getCurrentHour() const;

  SensorManager  _sensors;
  NRFManager     _nrf;
  BLEManager     _ble;
  SafetyManager  _safety;

  AppSettings     _settings;
  SystemState     _state;
  ConnectionState _bleState;
  ConnectionState _nrfState;

  StatusRspPayload  _remoteStatus;
  SensorDataPayload _lastSensorData;
  bool              _hasRemoteStatus;

  uint32_t _lastTelemetryMs;
  uint32_t _lastStatusMs;
  uint32_t _lastHeartbeatMs;
  uint32_t _lastSensorForwardMs;

  uint32_t _bootCount;
  bool     _wdtReset;
  String   _resetReason;

  // For automatic level control decision (debounced)
  bool     _autoPumpState;
  uint32_t _lastAutoCheckMs;

  // Standalone 24h Smart Schedule & Time Sync (persisted in NVS)
  Preferences _prefs;
  bool     _smartEnabled;
  bool     _intakeSensorEnabled;
  uint8_t  _hourlyMin[24];
  uint8_t  _hourlyTarget[24];
  uint32_t _waterCutMask;
  uint32_t _powerCutMask;
  bool     _hasTimeSync;
  uint8_t  _syncedHour;
  uint8_t  _syncedMin;
  uint8_t  _syncedSec;
  uint32_t _timeSyncMillis;
};

#endif /* SYSTEM_MANAGER_H */
