#ifndef BLE_MANAGER_H
#define BLE_MANAGER_H

#include <Arduino.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>
#include "Config.h"
#include "Protocol.h"

// ESP32 Arduino Core 3.x detection
#if defined(ESP_ARDUINO_VERSION_MAJOR) && (ESP_ARDUINO_VERSION_MAJOR >= 3)
  #define BLE_CORE_V3 1
#else
  #define BLE_CORE_V3 0
#endif

/**
 * @brief BLE GATT server with Nordic-UART-like service
 *
 * JSON-based bidirectional messaging with Android app
 *
 * Note: We override the single-argument versions of the callbacks
 * (onConnect(BLEServer*), onDisconnect(BLEServer*), onWrite(BLECharacteristic*)).
 * These overloads are available in BOTH Core 2.x and Core 3.x, which
 * keeps the code portable without needing #ifdefs on signatures.
 */
class BLEManager : public BLEServerCallbacks, public BLECharacteristicCallbacks {
public:
  BLEManager();

  /// Start BLE advertising
  void begin();

  /// Called from main loop
  void update();

  /// True if a phone is connected
  bool isConnected() const { return _connected; }

  /// Send a JSON string to the connected client (chunked if needed)
  bool sendJson(const String& json);

  /// Returns true if a complete JSON message has been received, fills @p out
  bool getIncomingJson(String& out);

private:
  // BLEServerCallbacks - single-argument overloads (work in both Core 2.x and 3.x)
  void onConnect(BLEServer* server) override;
  void onDisconnect(BLEServer* server) override;

  // BLECharacteristicCallbacks - single-argument overload (work in both Core 2.x and 3.x)
  void onWrite(BLECharacteristic* characteristic) override;

  BLEServer*         _server;
  BLEService*        _service;
  BLECharacteristic* _txChar;  // notify to phone
  BLECharacteristic* _rxChar;  // write from phone

  bool     _connected;
  String   _rxBuffer;       // accumulates incoming JSON
  String   _msgQueue[4];
  uint8_t  _qHead = 0;
  uint8_t  _qTail = 0;
  uint8_t  _qCount = 0;
  portMUX_TYPE _qMux = portMUX_INITIALIZER_UNLOCKED;
  uint32_t _lastNotifyMs;
};

#endif /* BLE_MANAGER_H */
