/**
 * @file BLEManager.cpp
 * @brief Implementation of BLEManager
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 *
 * Compatible with ESP32 Arduino Core 2.x and 3.x:
 *  - Core 2.x: getValue() returns std::string, callbacks have single param
 *  - Core 3.x: getValue() returns String, callbacks have single param (still supported)
 */

#include "BLEManager.h"

BLEManager::BLEManager()
  : _server(nullptr)
  , _service(nullptr)
  , _txChar(nullptr)
  , _rxChar(nullptr)
  , _connected(false)
  , _qHead(0)
  , _qTail(0)
  , _qCount(0)
  , _lastNotifyMs(0)
{
}

void BLEManager::begin() {
  // Initialize BLE device with our custom name
  BLEDevice::init(BLE_DEVICE_NAME);
  // Note: setMTU() is called after connection in onConnect() in some Core versions
  // Calling it here before any connection may cause issues in Core 3.x

  _server = BLEDevice::createServer();
  _server->setCallbacks(this);

  _service = _server->createService(BLE_SERVICE_UUID);

  _txChar = _service->createCharacteristic(
    BLE_CHAR_TX_UUID,
    BLECharacteristic::PROPERTY_NOTIFY | BLECharacteristic::PROPERTY_READ
  );
  _txChar->addDescriptor(new BLE2902());

  _rxChar = _service->createCharacteristic(
    BLE_CHAR_RX_UUID,
    BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR
  );
  _rxChar->setCallbacks(this);

  _service->start();

  // Start advertising - this makes the ESP32 visible to the Android app
  BLEAdvertising* advertising = _server->getAdvertising();
  advertising->addServiceUUID(BLE_SERVICE_UUID);
  advertising->setScanResponse(true);
  // Use standard advertising interval for better compatibility
  advertising->setMinInterval(0x20);  // 20ms
  advertising->setMaxInterval(0x40);  // 40ms
  _server->startAdvertising();

  DBG_PRINTLN("[BLE] Advertising started - device name: WaterTankCtrl");
}

void BLEManager::update() {
  // Currently nothing periodic; can be extended
}

// Note: The single-argument callback overloads are still supported in
// both ESP32 Arduino Core 2.x and 3.x. We use them for portability.
void BLEManager::onConnect(BLEServer* server) {
  _connected = true;
  DBG_PRINTLN("[BLE] Client connected");
  // Stop advertising while connected (single client)
  _server->getAdvertising()->stop();
}

void BLEManager::onDisconnect(BLEServer* server) {
  _connected = false;
  DBG_PRINTLN("[BLE] Client disconnected, restarting advertising");
  _server->getAdvertising()->start();
}

void BLEManager::onWrite(BLECharacteristic* characteristic) {
  if (characteristic != _rxChar) return;

  // Get received data in a way compatible with both Core 2.x and 3.x.
  // - Core 2.x: getValue() returns std::string
  // - Core 3.x: getValue() returns Arduino String
  // We use getData()/getLength() which is available in 3.x and recent 2.x,
  // falling back to getValue() string form for older 2.x.
#if BLE_CORE_V3
  // Core 3.x: use getData()/getLength() (more reliable than getValue())
  size_t len = characteristic->getLength();
  if (len == 0) return;
  const uint8_t* data = characteristic->getData();
  if (data == nullptr) return;
  // Append to buffer
  for (size_t i = 0; i < len; i++) {
    _rxBuffer.concat((char)data[i]);
  }
#else
  // Core 2.x: getValue() returns std::string
  std::string val = characteristic->getValue();
  if (val.empty()) return;
  _rxBuffer += String(val.c_str());
#endif

  // Extract all complete JSON messages (balanced braces) currently in buffer
  while (true) {
    int braceLevel = 0;
    int startIdx = -1;
    int endIdx = -1;
    for (int i = 0; i < (int)_rxBuffer.length(); i++) {
      char c = _rxBuffer[i];
      if (c == '{') {
        if (braceLevel == 0) startIdx = i;
        braceLevel++;
      } else if (c == '}') {
        if (braceLevel > 0) braceLevel--;
        if (braceLevel == 0 && startIdx >= 0) {
          endIdx = i;
          break;
        }
      }
    }
    if (endIdx < 0) break;

    String msg = _rxBuffer.substring(startIdx, endIdx + 1);
    _rxBuffer = _rxBuffer.substring(endIdx + 1);

    portENTER_CRITICAL(&_qMux);
    if (_qCount < 4) {
      _msgQueue[_qTail] = msg;
      _qTail = (_qTail + 1) % 4;
      _qCount++;
    }
    portEXIT_CRITICAL(&_qMux);
  }

  // If buffer too large without finding JSON, discard
  if (_rxBuffer.length() > BLE_MAX_MSG_SIZE) {
    _rxBuffer = "";
  }
}

bool BLEManager::getIncomingJson(String& out) {
  portENTER_CRITICAL(&_qMux);
  if (_qCount == 0) {
    portEXIT_CRITICAL(&_qMux);
    return false;
  }
  out = _msgQueue[_qHead];
  _msgQueue[_qHead] = "";
  _qHead = (_qHead + 1) % 4;
  _qCount--;
  portEXIT_CRITICAL(&_qMux);
  return true;
}

bool BLEManager::sendJson(const String& json) {
  if (!_connected || !_txChar) return false;

  // Chunk if longer than MTU - 3
  const size_t chunkSize = BLE_MTU_SIZE - 3;
  size_t totalLen = json.length();
  size_t sent = 0;

  while (sent < totalLen) {
    size_t len = (totalLen - sent < chunkSize) ? (totalLen - sent) : chunkSize;
    // setValue(uint8_t*, size_t) in Core 2.x; setValue(const uint8_t*, size_t) in Core 3.x
    // Use const_cast to handle both signatures
    _txChar->setValue(const_cast<uint8_t*>(reinterpret_cast<const uint8_t*>(json.c_str() + sent)), len);
    _txChar->notify();
    sent += len;
    delay(5);  // give BLE stack time
  }
  // Send terminator newline
  const char nl = '\n';
  _txChar->setValue(const_cast<uint8_t*>(reinterpret_cast<const uint8_t*>(&nl)), 1);
  _txChar->notify();
  _lastNotifyMs = millis();
  return true;
}
