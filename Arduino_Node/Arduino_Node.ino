/**
 * @file Arduino_Node.ino
 * @brief Main entry point for Arduino Pro Mini receiver node
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 * @version 1.0.0
 * @date 2026-07-07
 *
 * Industrial water tank control system - Receiver Node
 *
 * Hardware: Arduino Pro Mini 5V/16MHz
 * Connections:
 *   - Pump relay (Active High) on pin 4
 *   - YF-S201 flow meter on pin 3 (interrupt)
 *   - NRF24L01+ on SPI + CE=9, CSN=10
 *   - Status LED on pin 8
 *
 * Compile with Arduino IDE or ArduinoDroid:
 *   Board: "Arduino Pro Mini"
 *   Processor: ATmega328P (5V, 16 MHz)
 *
 * Required libraries:
 *   - RF24 (by TMRh20)
 */

#include <avr/wdt.h>
#include "Config.h"
#include "Protocol.h"
#include "FlowMeter.h"
#include "PumpController.h"
#include "NRFManager.h"

// Global instances
NRFManager     g_nrf;
PumpController g_pump;

// Watchdog reset counter (stored in a noinit section to survive resets)
volatile uint16_t g_wdResets __attribute__((section(".noinit")));
volatile uint16_t g_wdMagic  __attribute__((section(".noinit")));

// Status LED state
static bool     g_ledState = false;
static uint32_t g_lastLedMs = 0;

// Timing
static uint32_t g_lastStatusMs = 0;
static uint16_t g_flowCheckSec = FLOW_CHECK_TIMEOUT_SEC;
static uint16_t g_retryMin     = PUMP_RETRY_MINUTES;
static bool     g_activeHigh   = PUMP_ACTIVE_HIGH;

// Cached sensor data received from ESP32
static SensorDataPayload g_sensorData;
static bool g_hasSensorData = false;

// Configuration
static uint16_t g_flowPulsePerLiter = FLOW_PULSE_PER_LITER;
static bool     g_intakeSensorEnabled = INTAKE_SENSOR_ENABLED;
static bool     g_setControlEnabled   = SETCTRL_ENABLED;

static bool isIntakeWaterPresent() {
  if (!g_intakeSensorEnabled) return true;
  int v = digitalRead(PIN_INTAKE_SENSOR);
  return INTAKE_ACTIVE_LOW ? (v == LOW) : (v == HIGH);
}

static bool isSetControlWaterPresent() {
  if (!g_setControlEnabled) return true;
  bool sw1 = SETCTRL_ACTIVE_LOW ? (digitalRead(PIN_SETCTRL_SW1) == LOW)
                                : (digitalRead(PIN_SETCTRL_SW1) == HIGH);
  bool sw2 = SETCTRL_ACTIVE_LOW ? (digitalRead(PIN_SETCTRL_SW2) == LOW)
                                : (digitalRead(PIN_SETCTRL_SW2) == HIGH);
  return (sw1 || sw2);
}

/// Get supply voltage in mV (read via voltage divider on A0)
static uint16_t readSupplyMv() {
  uint32_t sum = 0;
  for (uint8_t i = 0; i < 8; i++) {
    sum += analogRead(PIN_VCC_SENSE);
  }
  uint32_t avg = sum / 8u;
  // Convert: 0..1023 -> 0..VCC_REFERENCE_MV, then multiply by divider ratio
  uint32_t mv = (avg * VCC_REFERENCE_MV) / 1024u;
  mv = (uint32_t)(mv * VCC_DIVIDER_RATIO);
  return (uint16_t)mv;
}

/// Update status LED based on system state
static void updateStatusLed() {
  uint32_t now = millis();
  uint32_t interval = 1000;

  switch (g_pump.getState()) {
    case PumpController::State::OFF:           interval = 2000; break;
    case PumpController::State::STARTING:      interval = 200;  break;
    case PumpController::State::RUNNING:       interval = 1000; break;
    case PumpController::State::DRY_RUN_FAULT: interval = 150;  break;
    case PumpController::State::WAITING_RETRY: interval = 500;  break;
    case PumpController::State::FAULT:         interval = 80;   break;
  }

  // If NRF link is down, blink faster
  if (!g_nrf.isLinkUp()) interval = 100;

  if (now - g_lastLedMs >= interval) {
    g_lastLedMs = now;
    g_ledState = !g_ledState;
    digitalWrite(PIN_STATUS_LED, g_ledState ? HIGH : LOW);
  }
}

/// Build and send status to ESP32
static void sendStatusToEsp32() {
  StatusRspPayload s;
  memset(&s, 0, sizeof(s));
  s.pumpState = g_pump.isPumpOn() ? 1 : 0;
  s.flowPulseDetected = g_flowMeter.isFlowing() ? 1 : 0;
  s.flowPulseCount = (uint16_t)(g_flowMeter.getTotalPulses() & 0xFFFF);
  s.flowRateMlMin = g_flowMeter.getFlowRateMlMin();
  s.pumpOnMinutes = g_pump.getPumpOnMinutes();

  uint16_t alarms = 0;
  if (!g_nrf.isLinkUp()) alarms |= ALARM_NRF_TIMEOUT;
  if (g_pump.getState() == PumpController::State::DRY_RUN_FAULT) alarms |= ALARM_DRY_RUN;
  if (g_pump.getState() == PumpController::State::FAULT) alarms |= ALARM_PUMP_FAULT;
  if (g_pump.getState() == PumpController::State::DRY_RUN_FAULT &&
      g_pump.getLastReason() == REASON_FLOW_TIMEOUT) alarms |= ALARM_FLOW_TIMEOUT;
  if (g_wdResets > 0) alarms |= ALARM_WATCHDOG_RESET;

  s.alarmFlags = alarms;
  s.watchdogResets = (uint8_t)(g_wdResets & 0xFF);
  s.nrfQuality = g_nrf.getQuality();
  s.supplyMv = readSupplyMv();
  s.firmwareMajor = FW_VERSION_MAJOR;
  s.firmwareMinor = FW_VERSION_MINOR;
  s.firmwarePatch = FW_VERSION_PATCH;
  s.intakeWaterPresent = isIntakeWaterPresent() ? 1 : 0;

  g_nrf.sendStatus(s);
}

/// Handle a pump command received from ESP32
static void handlePumpCmd(const PumpCmdPayload& cmd) {
  // Verify safety token
  if (cmd.safetyToken != 0x55AAu) {
    return;  // ignore invalid command
  }

  switch (cmd.cmd) {
    case PUMP_CMD_ON:
      // Only allow ON if NRF link is up and no critical alarm
      // When Set-Control is enabled, reed switches replace capacitive intake check
      if (g_nrf.isLinkUp() && (g_setControlEnabled || isIntakeWaterPresent()) &&
          g_pump.getState() != PumpController::State::FAULT) {
        g_pump.requestOn(cmd.reason);
      }
      break;

    case PUMP_CMD_OFF:
      if (cmd.reason == 0xFEu) {
        g_wdResets = 0;
        g_pump.begin();
      } else {
        g_pump.requestOff(cmd.reason);
      }
      break;

    case PUMP_CMD_TOGGLE:
      if (g_pump.isPumpOn()) {
        g_pump.requestOff(cmd.reason);
      } else {
        g_pump.requestOn(cmd.reason);
      }
      break;

    case PUMP_CMD_FORCE_OFF:
      g_pump.emergencyOff(cmd.reason);
      break;
  }
}

/// Apply config update received from ESP32
static void applyConfig(const ConfigUpdatePayload& cfg) {
  // flowCheckSec == 0 disables flowmeter dry-run protection (bypass during commissioning)
  g_flowCheckSec = cfg.flowCheckSec;
  g_pump.setFlowCheckSec(cfg.flowCheckSec);
  if (cfg.pumpRetryMin > 0) {
    g_retryMin = cfg.pumpRetryMin;
    g_pump.setRetryMin(cfg.pumpRetryMin);
  }
  g_pump.setActiveHigh(cfg.pumpActiveHigh != 0);
  g_activeHigh = (cfg.pumpActiveHigh != 0);
  if (cfg.flowPulsePerLiter > 0) {
    g_flowPulsePerLiter = cfg.flowPulsePerLiter;
    g_flowMeter.setPulsePerLiter(g_flowPulsePerLiter);
  }
  g_intakeSensorEnabled = (cfg.intakeSensorEnabled != 0);
  g_flowMeter.setMinPulses(cfg.flowMinPulses);
  g_flowMeter.setMinFlowMlMin(cfg.minFlowMlMin);
  if (cfg.nrfTimeoutMs >= 3000u) g_nrf.setTimeoutMs(cfg.nrfTimeoutMs);
  if (cfg.radioPendingFlag == 1 && cfg.nrfChannel <= 125) {
    g_nrf.stageRadioConfig(cfg.nrfChannel, cfg.nrfPaLevel, cfg.nrfDataRate);
  }
  g_setControlEnabled = (cfg.setControlEnabled != 0);
}

void setup() {
  // Detect if we came from a watchdog reset
  // (MCUSR register holds reset cause on AVR)
  if (g_wdMagic != 0xA55Au) {
    g_wdMagic = 0xA55Au;
    g_wdResets = 0;
  }
  uint8_t mcusr = MCUSR;
  if (mcusr & (1 << WDRF)) {
    g_wdResets++;  // increment counter on real WDT reset only
  }
  MCUSR = 0;  // clear flags

#if DEBUG_ENABLED
  Serial.begin(DEBUG_SERIAL_BAUD);
  delay(100);
  Serial.println(F("\n==== Water Tank Controller - Arduino Node ===="));
  Serial.println(F("Author: Ehsan Abolhasani"));
#endif

  // Pin modes
  pinMode(PIN_INTAKE_SENSOR, INPUT_PULLUP);
  pinMode(PIN_SETCTRL_SW1, INPUT_PULLUP);
  pinMode(PIN_SETCTRL_SW2, INPUT_PULLUP);
  pinMode(PIN_STATUS_LED, OUTPUT);
  pinMode(PIN_VCC_SENSE, INPUT);
  digitalWrite(PIN_STATUS_LED, HIGH);

  // Initialize flow meter (this attaches interrupt)
  g_flowMeter.begin();

  // Initialize pump controller (off state)
  g_pump.begin();

  // Keep AVR hardware SPI in Master mode when CSN != D10
  pinMode(10, OUTPUT);
  digitalWrite(10, HIGH);

  // Initialize NRF
  bool nrfOk = g_nrf.begin();
  if (!nrfOk) {
    DBG_PRINTLN(F("[NRF] Init failed!"));
    // Blink LED rapidly to indicate NRF failure
    for (uint8_t i = 0; i < 10; i++) {
      digitalWrite(PIN_STATUS_LED, HIGH); delay(100);
      digitalWrite(PIN_STATUS_LED, LOW);  delay(100);
    }
  }

  // Configure watchdog (4s timeout)
  wdt_enable(WDTO_4S);

  DBG_PRINTLN(F("[SYS] Boot complete"));
  digitalWrite(PIN_STATUS_LED, LOW);
}

void loop() {
  wdt_reset();  // feed watchdog

  g_nrf.update();
  g_flowMeter.update();
  // When Set-Control reed switches are enabled, they replace Flowmeter + Capacitive sensor
  bool effectiveFlow = g_setControlEnabled ? isSetControlWaterPresent() : g_flowMeter.isFlowing();
  g_pump.update(effectiveFlow, g_flowMeter.getFlowRateMlMin());

  // Process incoming pump commands
  PumpCmdPayload cmd;
  while (g_nrf.getNextPumpCmd(cmd)) {
    handlePumpCmd(cmd);
  }

  // Process sensor data (for safety decisions)
  SensorDataPayload sd;
  if (g_nrf.getNextSensorData(sd)) {
    g_sensorData = sd;
    g_hasSensorData = true;

    // Local safety check: level >= 100% or overflow reed switch forces pump off immediately
    if ((sd.levelPercent >= 100 && sd.levelPercent != 255 && g_pump.isPumpOn()) ||
        ((sd.sensorMode != SENSOR_MODE_ULTRASONIC) && sd.floatHighState && g_pump.isPumpOn())) {
      g_pump.requestOff(REASON_LEVEL_HIGH);
    }
    // Hybrid mismatch removed: ultrasonic fault fallback handled on ESP32
  }

  // Process config updates
  ConfigUpdatePayload cfg;
  if (g_nrf.getNextConfigUpdate(cfg)) {
    applyConfig(cfg);
  }

  // Periodic status report
  uint32_t now = millis();
  if (now - g_lastStatusMs >= STATUS_REPORT_MS) {
    g_lastStatusMs = now;
    sendStatusToEsp32();
  }

  // If NRF link is down, force pump off in ANY active/retry state (safety priority #1)
  if (!g_nrf.isLinkUp() &&
      g_pump.getState() != PumpController::State::OFF &&
      g_pump.getState() != PumpController::State::FAULT) {
    g_pump.emergencyOff(REASON_NRF_TIMEOUT);
    g_nrf.sendAlarm(ALARM_NRF_TIMEOUT | ALARM_EMERGENCY, 1);
  }

  // Intake water presence protection (used when Set-Control is NOT replacing it)
  if (!g_setControlEnabled && g_intakeSensorEnabled && !isIntakeWaterPresent() && g_pump.isPumpOn()) {
    g_pump.requestOff(REASON_NO_INTAKE_WATER);
  }

  // Brownout protection
  uint16_t supplyMv = readSupplyMv();
  if (false && supplyMv > 0 && supplyMv < VCC_MIN_MV && g_pump.isPumpOn()) { // Disabled on floating A0
    g_pump.emergencyOff(REASON_EMERGENCY);
    g_nrf.sendAlarm(ALARM_SYSTEM, 0);
  }

  updateStatusLed();
  delay(LOOP_YIELD_MS);
}
