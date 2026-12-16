/**
 * @file Config.h
 * @brief ESP32-C3 Mini configuration parameters
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 * @version 1.0.0
 * @date 2026-07-07
 *
 * ALL system parameters are defined here. No magic numbers in code.
 * Hardware pins are configurable via #define for flexibility.
 */

#ifndef CONFIG_H
#define CONFIG_H

#include <Arduino.h>
// RF24 library must be available for PA level / data rate / CRC enum values
// UART Bridge mode: no RF24 library needed on ESP32-C3
#define USE_UART_BRIDGE 1
#define PIN_UART_RX (4)
#define PIN_UART_TX (5)
#define UART_BRIDGE_BAUD 9600u

/* ========================================================================
 *  FIRMWARE VERSION
 * ===================================================================== */
#define FW_VERSION_MAJOR   3
#define FW_VERSION_MINOR   7
#define FW_VERSION_PATCH   9
#define FW_VERSION_STRING  "3.7.9"
#define FW_BUILD_DATE      "2026-12-15"
#define FW_AUTHOR          "Ehsan Abolhasani"

/* ========================================================================
 *  HARDWARE PIN DEFINITIONS (ESP32-C3 Mini)
 *  ESP32-C3 has limited pins. Default assignment:
 * ===================================================================== */

/* HC-SR04 Ultrasonic Sensor */
#define PIN_US_TRIG         (5)    // GPIO5
#define PIN_US_ECHO         (6)    // GPIO6
#define US_TIMEOUT_US       30000u // 30ms max echo timeout
#define US_MAX_DISTANCE_MM  5000u  // 5 meter max
#define US_MIN_DISTANCE_MM  20u    // 2cm min valid

/* Float Switches (active low with pull-up) */
#define PIN_FLOAT_LOW       (7)    // GPIO7
#define PIN_FLOAT_HIGH      (8)    // GPIO8
#define FLOAT_ACTIVE_LOW    true   // true = float closes to GND when wet
#define FLOAT_DEBOUNCE_MS   50u
#define HALL_SPACING_MM     500u   // Fixed 50cm spacing between upper & lower Hall sensors
#define DEFAULT_HALL_HIGH_DIST_MM 350u // Default 35cm from ultrasonic to upper Hall sensor

/* NRF24L01 SPI pins (ESP32-C3 default HSPI) */
#define PIN_NRF_CE          (10)   // GPIO10
#define PIN_NRF_CSN         (9)    // GPIO9 (was BOOT, OK for output)
#define PIN_NRF_SCK         (4)    // GPIO4
#define PIN_NRF_MOSI        (3)    // GPIO3
#define PIN_NRF_MISO        (2)    // GPIO2
#define NRF_SPI_FREQ        1000000u  // 1 MHz (safe for long wires)

/* Onboard LED (ESP32-C3 Mini usually has LED on GPIO2 or GPIO12) */
#define PIN_STATUS_LED      (12)   // GPIO12
#define LED_BLINK_INTERVAL  500u

/* ========================================================================
 *  NRF24L01 RADIO PARAMETERS
 * ===================================================================== */
#define NRF_CHANNEL         108u     // 2.4 GHz channel (0-125)
#define NRF_PA_LEVEL        3  // RF24_PA_LOW / MAX / HIGH
#define NRF_DATA_RATE       0   // RF24_250KBPS / 1MBPS / 2MBPS
#define NRF_CRC_LENGTH      0
#define NRF_PIPE_ADDR_LEN   5u
#define NRF_READ_PIPE_NUM   0u
#define NRF_WRITE_PIPE_NUM  1u

/* Default pipe addresses (5 bytes) */
#define NRF_PIPE_ADDR_P0    {0xCC,0xCC,0xCC,0xCC,0xCC}
#define NRF_PIPE_ADDR_P1    {0xDD,0xDD,0xDD,0xDD,0xDD}

#define NRF_PAYLOAD_SIZE_CFG 32u   // fixed payload size for RF24 lib
#define NRF_RETRY_DELAY      5u    // 0-15 (1500us increments actually 5=1500us)
#define NRF_RETRY_COUNT      15u   // 0-15
#define NRF_TIMEOUT_MS       5000u // if no packet from Arduino in 3s, alarm
#define NRF_HEARTBEAT_MS     1000u // send ping every 1s
#define NRF_MAX_RETRIES      3u    // per packet TX retries

/* ========================================================================
 *  BLE PARAMETERS
 * ===================================================================== */
#define BLE_ADVERTISE_INTERVAL_MS   100u   // advertisement interval
#define BLE_CONNECTION_TIMEOUT_MS   30000u
#define BLE_TELEMETRY_INTERVAL_MS   1000u  // send telemetry every 1s
#define BLE_STATUS_INTERVAL_MS      5000u  // send status every 5s
#define BLE_MAX_CLIENTS             1u     // only one phone at a time
#define BLE_NOTIFY_BUFFER_SIZE      512u

/* ========================================================================
 *  TIMING PARAMETERS
 * ===================================================================== */
#define SENSOR_SAMPLE_MS        200u    // sample sensors every 200ms
#define TELEMETRY_SEND_MS       1000u   // telemetry interval to app
#define STATUS_FORWARD_MS       1000u   // forward Arduino status to app
#define LED_UPDATE_MS           200u
#define PING_INTERVAL_MS        1000u
#define WATCHDOG_TIMEOUT_MS     15000u  // 15s - longer timeout for safety
#define LOOP_YIELD_MS           1u

/* ========================================================================
 *  SAFETY PARAMETERS
 * ===================================================================== */
#define MISMATCH_TOLERANCE_MM   50u     // mm tolerance between float/US
#define SENSOR_INVALID_TIMEOUT  3000u   // 3s without valid sensor = fault
#define PUMP_RESTART_DELAY_MS   2000u   // 2s between off and on
#define MAX_CONSECUTIVE_FAILURES 5u     // before declaring comms fault
#define FLOW_CHECK_TIMEOUT_SEC  6u      // matches Arduino default
#define FLOW_RETRY_MINUTES      30u     // matches Arduino default

/* ========================================================================
 *  DEFAULT TANK PARAMETERS (overridden by app settings at runtime)
 * ===================================================================== */
#define DEFAULT_TANK_HEIGHT_MM      2000u   // 2 meters
#define DEFAULT_TANK_DIAMETER_MM    1000u   // 1 meter
#define DEFAULT_SENSOR_OFFSET_MM    2000u    // sensor-to-tank-top distance
#define DEFAULT_FULL_DISTANCE_MM    100u    // distance when tank full
#define DEFAULT_LOW_LEVEL_PCT       20u     // pump on threshold
#define DEFAULT_HIGH_LEVEL_PCT      90u     // pump off threshold
#define DEFAULT_SENSOR_MODE         SENSOR_MODE_HYBRID
#define DEFAULT_REQUIRE_BOTH_AGREE  true    // hybrid mode: pump only if both agree

/* ========================================================================
 *  SYSTEM STATE ENUMERATIONS
 * ===================================================================== */
enum class SystemState : uint8_t {
  BOOTING          = 0,
  WAITING_FOR_APP  = 1,   // ESP32 booted, BLE advertising, waiting for app
  APP_CONNECTED    = 2,   // App connected, checking NRF link
  NRF_CHECKING     = 3,   // NRF link up, verifying Arduino is alive
  SYSTEM_READY     = 4,   // All systems go, full operation
  PUMP_RUNNING     = 5,   // Pump is currently running
  ALARM            = 6,   // Critical alarm active
  COMM_FAULT       = 7,   // Communication fault (NRF down)
  SENSOR_FAULT     = 8,   // Sensor failure
  EMERGENCY        = 9,   // Emergency shutdown
  IDLE             = 10,  // Reserved
  NORMAL           = 11   // Alias for SYSTEM_READY (backward compat)
};

enum class ConnectionState : uint8_t {
  DISCONNECTED  = 0,
  CONNECTING    = 1,
  CONNECTED     = 2,
  ERROR         = 3
};

/* ========================================================================
 *  DEBUG / LOGGING
 * ===================================================================== */
#define DEBUG_ENABLED         true
#define DEBUG_SERIAL_BAUD     115200u
#define DEBUG_BUFFER_SIZE     256u

#if DEBUG_ENABLED
  #define DBG_PRINT(x)      Serial.print(x)
  #define DBG_PRINTLN(x)    Serial.println(x)
  #define DBG_PRINTF(fmt, ...) do { Serial.printf(fmt, ##__VA_ARGS__); } while(0)
#else
  #define DBG_PRINT(x)
  #define DBG_PRINTLN(x)
  #define DBG_PRINTF(fmt, ...)
#endif

/* ========================================================================
 *  FORWARD DECLARATIONS
 * ===================================================================== */
#include "Protocol.h"

#endif /* CONFIG_H */
