/**
 * @file ESP32_Node.ino
 * @brief Main entry point for ESP32-C3 Mini water tank controller
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 * @version 1.0.0
 * @date 2026-07-07
 *
 * Industrial water tank level control system - Sender Node
 *
 * Hardware: ESP32-C3 Mini
 * Connections:
 *   - HC-SR04 ultrasonic sensor (Trig, Echo)
 *   - Float switches (Low, High)
 *   - NRF24L01+ radio (SPI)
 *   - BLE to Android app
 *
 * Compile with Arduino IDE or ArduinoDroid:
 *   Board: "ESP32C3 Dev Module"
 *   CPU Frequency: 160 MHz
 *   Flash Size: 4MB
 *   Upload Speed: 921600
 *
 * Required libraries:
 *   - RF24 (by TMRh20) - install via Library Manager
 *   - BLE functions built into ESP32 Arduino core
 *   - NO ArduinoJson needed (uses built-in SimpleJson.h)
 */

#include "Config.h"
#include "Protocol.h"
#include "SystemManager.h"

// Global system manager instance
SystemManager g_sys;

// Status LED state
static bool     g_ledState = false;
static uint32_t g_lastLedMs = 0;

/// Update status LED based on system state
static void updateStatusLed() {
  uint32_t now = millis();
  uint32_t interval = LED_BLINK_INTERVAL;

  switch (g_sys.getState()) {
    case SystemState::BOOTING:       interval = 100;  break;  // fast blink
    case SystemState::NORMAL:        interval = 2000; break;  // slow blink
    case SystemState::PUMP_RUNNING:  interval = 500;  break;  // medium
    case SystemState::ALARM:         interval = 200;  break;  // fast
    case SystemState::COMM_FAULT:    interval = 150;  break;
    case SystemState::SENSOR_FAULT:  interval = 250;  break;
    case SystemState::EMERGENCY:     interval = 80;   break;
    default:                          interval = 1000; break;
  }

  if (now - g_lastLedMs >= interval) {
    g_lastLedMs = now;
    g_ledState = !g_ledState;
    digitalWrite(PIN_STATUS_LED, g_ledState ? HIGH : LOW);
  }
}

void setup() {
  // Status LED
  pinMode(PIN_STATUS_LED, OUTPUT);
  digitalWrite(PIN_STATUS_LED, HIGH);

  // Initialize system (this also starts Serial)
  g_sys.begin();

  digitalWrite(PIN_STATUS_LED, LOW);
}

void loop() {
  g_sys.update();
  updateStatusLed();
}
