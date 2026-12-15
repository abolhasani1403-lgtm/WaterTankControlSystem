/**
 * @file Protocol.h
 * @brief Shared communication protocol between ESP32-C3 Mini and Arduino Pro Mini
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 * @version 1.0.0
 * @date 2026-07-07
 *
 * This file is identical on both nodes and defines:
 *  - NRF24L01 packet structure (32 bytes)
 *  - Message types
 *  - Payload structures
 *  - Alarm flags
 *  - Pump command codes
 *
 * @license MIT
 */

#ifndef PROTOCOL_H
#define PROTOCOL_H

#include <stdint.h>
#include <Arduino.h>

/* ========================================================================
 *  NRF24L01 PACKET STRUCTURE (32 bytes total)
 * ========================================================================
 *  Byte 0     : START_BYTE  (0xAA)
 *  Byte 1     : MsgType
 *  Byte 2     : Sequence number (0-255, wraps)
 *  Byte 3     : Payload length (0-28)
 *  Byte 4-31  : Payload (28 bytes max)
 *  Byte 31    : CRC8 (over bytes 0-30)
 *
 *  Note: 1+1+1+1+28+1 = 33 -> we trim payload to 27 bytes + 1 CRC = 32
 * ===================================================================== */

#define NRF_PACKET_SIZE   32u
#define NRF_PAYLOAD_SIZE  27u
#define NRF_START_BYTE    0xAAu

/* ---- Message Types ---- */
enum MsgType : uint8_t {
  MSG_PING_REQ      = 0x01u,  // ESP32 -> Arduino : heartbeat request
  MSG_PING_RSP      = 0x02u,  // Arduino -> ESP32 : heartbeat response
  MSG_SENSOR_DATA   = 0x03u,  // ESP32 -> Arduino : current sensor state
  MSG_PUMP_CMD      = 0x04u,  // ESP32 -> Arduino : pump command
  MSG_STATUS_RSP    = 0x05u,  // Arduino -> ESP32 : pump/flow/alarm status
  MSG_CONFIG_UPDATE = 0x06u,  // ESP32 -> Arduino : runtime config
  MSG_ALARM         = 0x07u,  // Arduino -> ESP32 : async alarm event
  MSG_ACK           = 0x08u   // bidirectional ack
};

/* ---- Pump Command Codes ---- */
enum PumpCmd : uint8_t {
  PUMP_CMD_OFF    = 0x00u,
  PUMP_CMD_ON     = 0x01u,
  PUMP_CMD_TOGGLE = 0x02u,
  PUMP_CMD_FORCE_OFF = 0x03u  // emergency shutdown
};

/* ---- Pump Command Reasons ---- */
enum PumpReason : uint8_t {
  REASON_USER          = 0x00u,
  REASON_LEVEL_LOW     = 0x01u,
  REASON_LEVEL_HIGH    = 0x02u,
  REASON_DRY_RUN       = 0x03u,
  REASON_NRF_TIMEOUT   = 0x04u,
  REASON_WATCHDOG      = 0x05u,
  REASON_SENSOR_FAIL   = 0x06u,
  REASON_MISMATCH      = 0x07u,
  REASON_FLOW_TIMEOUT  = 0x08u,
  REASON_EMERGENCY     = 0x09u,
  REASON_AUTO_RETRY    = 0x0Au,
  REASON_NO_INTAKE_WATER = 0x0Bu
};

/* ---- Alarm Flags (bit field) ---- */
enum AlarmFlag : uint16_t {
  ALARM_NRF_TIMEOUT    = 0x0001u,
  ALARM_WATCHDOG_RESET = 0x0002u,
  ALARM_DRY_RUN        = 0x0004u,
  ALARM_PUMP_FAULT     = 0x0008u,
  ALARM_FLOW_TIMEOUT   = 0x0010u,
  ALARM_SENSOR_FAIL    = 0x0020u,
  ALARM_MISMATCH       = 0x0040u,
  ALARM_FLOAT_FAULT    = 0x0080u,
  ALARM_OVERCURRENT    = 0x0100u,
  ALARM_SYSTEM         = 0x0200u,
  ALARM_ULTRASONIC_BAD = 0x0400u,
  ALARM_CONFIG_ERROR   = 0x0800u,
  ALARM_EMERGENCY      = 0x1000u,
  ALARM_US_LOW_LEVEL   = 0x2000u,
  ALARM_US_OVERFLOW    = 0x4000u
};

/* ---- Sensor Mode (set from app) ---- */
enum SensorMode : uint8_t {
  SENSOR_MODE_ULTRASONIC = 0x00u,
  SENSOR_MODE_FLOAT      = 0x01u,
  SENSOR_MODE_HYBRID     = 0x02u
};

/* ========================================================================
 *  PACKET STRUCT
 * ===================================================================== */
#pragma pack(push, 1)
struct NRFPacket {
  uint8_t startByte;             // 0
  uint8_t msgType;               // 1
  uint8_t seqNum;                // 2
  uint8_t payloadLen;            // 3
  uint8_t payload[NRF_PAYLOAD_SIZE]; // 4..30  (27 bytes)
  uint8_t crc;                   // 31
};
#pragma pack(pop)

static_assert(sizeof(NRFPacket) == NRF_PACKET_SIZE, "NRFPacket must be 32 bytes");

/* ========================================================================
 *  PAYLOAD STRUCTURES
 * ===================================================================== */

/* Pump command payload (5 bytes used) */
#pragma pack(push, 1)
struct PumpCmdPayload {
  uint8_t  cmd;          // PumpCmd enum
  uint8_t  reason;       // PumpReason enum
  uint16_t safetyToken;  // 0x55AA sentinel
  uint8_t  reserved[23];
};
#pragma pack(pop)
static_assert(sizeof(PumpCmdPayload) <= NRF_PAYLOAD_SIZE, "PumpCmdPayload too big");

/* Sensor data ESP32 -> Arduino (12 bytes used) */
#pragma pack(push, 1)
struct SensorDataPayload {
  uint8_t  sensorMode;    // SensorMode enum
  uint8_t  floatLowState; // 0/1
  uint8_t  floatHighState;// 0/1
  uint8_t  ultrasonicValid; // 0/1
  uint16_t ultrasonicMm;    // distance in mm
  uint16_t levelMm;         // computed water level (mm)
  uint8_t  levelPercent;    // 0-100
  uint8_t  mismatch;        // 0/1 (float vs ultrasonic)
  uint8_t  sensorFailFlag;  // bitfield
  uint16_t reserved1;
  uint8_t  reserved2[13];
};
#pragma pack(pop)
static_assert(sizeof(SensorDataPayload) <= NRF_PAYLOAD_SIZE, "SensorDataPayload too big");

/* Status response Arduino -> ESP32 (16 bytes used) */
#pragma pack(push, 1)
struct StatusRspPayload {
  uint8_t  pumpState;          // 0/1
  uint8_t  flowPulseDetected;  // 0/1
  uint16_t flowPulseCount;     // since last report
  uint16_t flowRateMlMin;      // current flow rate mL/min
  uint8_t  pumpOnMinutes;      // minutes since pump on
  uint16_t alarmFlags;         // AlarmFlag bitmask
  uint8_t  watchdogResets;     // total wd resets since boot
  uint8_t  nrfQuality;         // 0-100 percent
  uint16_t supplyMv;           // VCC in mV (read on Arduino)
  uint8_t  firmwareMajor;
  uint8_t  firmwareMinor;
  uint8_t  firmwarePatch;
  uint8_t  intakeWaterPresent; // 1=water present at intake, 0=dry
  uint8_t  reserved[9];
};
#pragma pack(pop)
static_assert(sizeof(StatusRspPayload) <= NRF_PAYLOAD_SIZE, "StatusRspPayload too big");

/* Config update ESP32 -> Arduino (11 bytes used + 16 reserved = 27 total) */
#pragma pack(push, 1)
struct ConfigUpdatePayload {
  uint16_t flowCheckSec;       // seconds to wait for flow (default 6)
  uint16_t pumpRetryMin;       // minutes between retries (default 30)
  uint16_t nrfTimeoutMs;       // NRF timeout in ms
  uint16_t flowPulsePerLiter;  // YF-S201 = ~450 (needs uint16_t, 450 > 255)
  uint8_t  pumpActiveHigh;     // 1 = active high relay
  uint8_t  enableWatchdog;     // 1/0
  uint8_t  intakeSensorEnabled;// 1/0
  uint16_t flowMinPulses;      // min pulses/sec for flow (0 = ignore pulse check)
  uint8_t  setControlEnabled;  // 1/0 dual reed switches from pump set-control
  uint16_t minFlowMlMin;       // min flow rate mL/min (e.g. 200 = 0.2 L/min; 0 = ignore)
  uint8_t  nrfChannel;         // 0..125 (255 = unchanged)
  uint8_t  nrfPaLevel;         // 0=MIN, 1=LOW, 2=HIGH, 3=MAX (255 = unchanged)
  uint8_t  nrfDataRate;        // 0=250KBPS, 1=1MBPS, 2=2MBPS (255 = unchanged)
  uint8_t  radioPendingFlag;   // 1 = stage new radio params & apply on disconnect
  uint8_t  reserved[7];
};
#pragma pack(pop)
static_assert(sizeof(ConfigUpdatePayload) <= NRF_PAYLOAD_SIZE, "ConfigUpdatePayload too big");

/* Ping payload (8 bytes used) */
#pragma pack(push, 1)
struct PingPayload {
  uint32_t senderUptimeMs;
  uint16_t senderRandom;
  uint8_t  reserved[21];
};
#pragma pack(pop)

/* Alarm payload (4 bytes used) */
#pragma pack(push, 1)
struct AlarmPayload {
  uint16_t alarmFlags;     // AlarmFlag bitmask
  uint8_t  alarmCode;      // specific code
  uint8_t  reserved[23];
};
#pragma pack(pop)

/* ========================================================================
 *  CRC8 (Maxim/Dallas polynomial)
 * ===================================================================== */
inline uint8_t crc8(const uint8_t* data, size_t len) {
  uint8_t crc = 0x00u;
  for (size_t i = 0; i < len; i++) {
    uint8_t inbyte = data[i];
    for (uint8_t j = 0; j < 8; j++) {
      uint8_t mix = (crc ^ inbyte) & 0x01u;
      crc >>= 1;
      if (mix) crc ^= 0x8Cu;
      inbyte >>= 1;
    }
  }
  return crc;
}

/* Build a packet (returns false if payload too big) */
inline bool buildPacket(NRFPacket& pkt, uint8_t msgType, uint8_t seq,
                        const uint8_t* payload, uint8_t payloadLen) {
  if (payloadLen > NRF_PAYLOAD_SIZE) return false;
  pkt.startByte  = NRF_START_BYTE;
  pkt.msgType    = msgType;
  pkt.seqNum     = seq;
  pkt.payloadLen = payloadLen;
  memset(pkt.payload, 0, NRF_PAYLOAD_SIZE);
  if (payloadLen > 0 && payload != nullptr) {
    memcpy(pkt.payload, payload, payloadLen);
  }
  pkt.crc = crc8(reinterpret_cast<const uint8_t*>(&pkt), NRF_PACKET_SIZE - 1);
  return true;
}

/* Verify a received packet */
inline bool verifyPacket(const NRFPacket& pkt) {
  if (pkt.startByte != NRF_START_BYTE) return false;
  if (pkt.payloadLen > NRF_PAYLOAD_SIZE) return false;
  uint8_t expected = crc8(reinterpret_cast<const uint8_t*>(&pkt), NRF_PACKET_SIZE - 1);
  return expected == pkt.crc;
}

/* ========================================================================
 *  BLE PROTOCOL DEFINITIONS
 * ===================================================================== */

/* Nordic UART-like custom service UUID */
#define BLE_SERVICE_UUID          "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
#define BLE_CHAR_TX_UUID          "6e400002-b5a3-f393-e0a9-e50e24dcca9e"  // ESP32 -> App (notify)
#define BLE_CHAR_RX_UUID          "6e400003-b5a3-f393-e0a9-e50e24dcca9e"  // App -> ESP32 (write)

#define BLE_DEVICE_NAME           "WaterTankCtrl"
#define BLE_MTU_SIZE              250u
#define BLE_MAX_MSG_SIZE          4096u

/* BLE message types (JSON "type" field) */
#define BLE_MSG_TELEMETRY    "telemetry"
#define BLE_MSG_STATUS       "status"
#define BLE_MSG_ALARM        "alarm"
#define BLE_MSG_DIAGNOSTICS  "diagnostics"
#define BLE_MSG_ACK          "ack"
#define BLE_MSG_NACK         "nack"
#define BLE_MSG_INFO         "info"

#endif /* PROTOCOL_H */
