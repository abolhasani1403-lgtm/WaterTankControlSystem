/**
 * @file Config.h
 * @brief Arduino Pro Mini configuration parameters
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 * @version 1.0.0
 * @date 2026-07-07
 *
 * All parameters defined here. No magic numbers in code.
 * Pins are configurable via #define.
 */

#ifndef ARDUINO_CONFIG_H
#define ARDUINO_CONFIG_H

#include <Arduino.h>
// RF24 library must be available for PA level / data rate / CRC enum values
#include <RF24.h>

/* ========================================================================
 *  FIRMWARE VERSION
 * ===================================================================== */
#define FW_VERSION_MAJOR   3
#define FW_VERSION_MINOR   6
#define FW_VERSION_PATCH   6
#define FW_VERSION_STRING  "3.6.6"
#define FW_BUILD_DATE      "2026-12-15"
#define FW_AUTHOR          "Ehsan Abolhasani"

/* ========================================================================
 *  HARDWARE PIN DEFINITIONS (Arduino Pro Mini 5V/16MHz)
 * ===================================================================== */

/* Pump control relay (Active High by default) */
#define PIN_PUMP_RELAY     (5)    // Digital pin 5 -> relay IN
#define PUMP_ACTIVE_HIGH   true   // true: HIGH=ON, false: LOW=ON

/* YF-S201 Flow meter */
#define PIN_FLOW_METER     (2)    // Digital pin 2 (INT0)
#define FLOW_SENSOR_INTERRUPT  0  // INT0 vector number on Pro Mini
#define FLOW_PULSE_PER_LITER 450 // YF-S201 calibration factor (approx)
#define FLOW_DEBOUNCE_US  2000u  // 2ms debounce between pulses

/* NRF24L01 SPI pins (Arduino Pro Mini default SPI: 11,12,13) */
#define PIN_NRF_CE         (7)    // Digital pin 7
#define PIN_NRF_CSN        (6)    // Digital pin 6
/* SPI hardware pins (do not change):
 *   SCK  = 13
 *   MOSI = 11
 *   MISO = 12
 */

/* Intake water presence sensor (Capacitive XKC-Y25 or low-pressure switch) */
#define PIN_INTAKE_SENSOR  (4)    // Digital pin 4 (INPUT_PULLUP)
#define INTAKE_SENSOR_ENABLED false // Can also be enabled dynamically from ESP32/App
#define INTAKE_ACTIVE_LOW  true   // true: LOW=water present (switch closed to GND)

/* Pump Set-Control dual reed switches (one side to GND, other side to pin) */
#define PIN_SETCTRL_SW1    (3)    // Digital pin 3 (INPUT_PULLUP, active LOW to GND)
#define PIN_SETCTRL_SW2    (9)    // Digital pin 9 (INPUT_PULLUP, active LOW to GND)
#define SETCTRL_ENABLED    false  // Can be enabled/disabled dynamically from App
#define SETCTRL_ACTIVE_LOW true   // true: LOW=switch closed to GND

/* Status LED (Pro Mini has built-in LED on pin 13, but we use 13 for SPI SCK
 * so use pin 8 for external status LED)
 */
#define PIN_STATUS_LED     (8)    // Digital pin 8

/* Optional: analog input for VCC monitoring (via voltage divider) */
#define PIN_VCC_SENSE      A0
#define VCC_DIVIDER_RATIO  2.0f   // R1=R2 -> divider by 2
#define VCC_REFERENCE_MV   5000u  // 5V reference

/* ========================================================================
 *  NRF24L01 RADIO PARAMETERS (must match ESP32)
 * ===================================================================== */
#define NRF_CHANNEL         108u
#define NRF_PA_LEVEL        RF24_PA_MAX
#define NRF_DATA_RATE       RF24_250KBPS
#define NRF_CRC_LENGTH      RF24_CRC_16
#define NRF_PIPE_ADDR_LEN   5u
#define NRF_READ_PIPE_NUM   1u
#define NRF_WRITE_PIPE_NUM  1u

/* Note: P0 and P1 are swapped compared to ESP32 (we read on P1, write to P0) */
#define NRF_PIPE_ADDR_P0    {0xCC,0xCC,0xCC,0xCC,0xCC}
#define NRF_PIPE_ADDR_P1    {0xDD,0xDD,0xDD,0xDD,0xDD}

#define NRF_PAYLOAD_SIZE_CFG 32u
#define NRF_RETRY_DELAY      15u
#define NRF_RETRY_COUNT      15u
#define NRF_TIMEOUT_MS       3000u
#define NRF_HEARTBEAT_RSP_MS 5000u
#define NRF_MAX_RETRIES      3u

/* ========================================================================
 *  TIMING PARAMETERS
 * ===================================================================== */
#define FLOW_CHECK_TIMEOUT_SEC  6u     // wait 6s for flow after pump on
#define PUMP_RETRY_MINUTES      30u    // retry every 30 min
#define PUMP_RESTART_DELAY_MS   2000u  // delay between off and on
#define WATCHDOG_TIMEOUT_MS     4000u  // 4s (Arduino Uno/Pro Mini watchdog)
#define STATUS_REPORT_MS        1000u  // report status every 1s
#define LOOP_YIELD_MS           1u

/* ========================================================================
 *  SAFETY PARAMETERS
 * ===================================================================== */
#define MAX_PUMP_ON_HOURS      6u     // hard limit (anti-stick)
#define MIN_PUMP_OFF_SEC       3u     // min off time before restart
#define FLOW_MIN_PULSES_DEFAULT 1u    // default min pulses/sec (0 = ignore pulse check)
#define FLOW_MIN_RATE_ML_MIN    200u  // default 0.2 L/min (200 mL/min; 0 = ignore rate check)
#define VCC_MIN_MV             4500u  // brownout detection threshold

/* ========================================================================
 *  DEBUG / LOGGING
 * ===================================================================== */
#define DEBUG_ENABLED         false   // disabled by default for production
#define DEBUG_SERIAL_BAUD     115200u

#if DEBUG_ENABLED
  #define DBG_PRINT(x)      Serial.print(x)
  #define DBG_PRINTLN(x)    Serial.println(x)
  // AVR does not support printf() with float by default; use simple version
  #define DBG_PRINTF(fmt, ...) do { char _dbg_buf[128]; snprintf(_dbg_buf, sizeof(_dbg_buf), fmt, ##__VA_ARGS__); Serial.print(_dbg_buf); } while(0)
#else
  #define DBG_PRINT(x)
  #define DBG_PRINTLN(x)
  #define DBG_PRINTF(fmt, ...)
#endif

#endif /* ARDUINO_CONFIG_H */
