/**
 * @file SensorManager.cpp
 * @brief Implementation of SensorManager
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#include "SensorManager.h"

SensorManager::SensorManager()
  : _ultrasonicMm(0)
  , _levelMm(0)
  , _levelPct(255)
  , _usValid(false)
  , _floatLowState(false)
  , _floatHighState(false)
  , _floatLowValid(false)
  , _floatHighValid(false)
  , _mismatch(false)
  , _usLatchedFallback(false)
  , _sensorFailFlags(0)
  , _rawFloatLow(false)
  , _rawFloatHigh(false)
  , _lastFloatLowChange(0)
  , _lastFloatHighChange(0)
  , _mode(static_cast<SensorMode>(DEFAULT_SENSOR_MODE))
  , _tankHeightMm(DEFAULT_TANK_HEIGHT_MM)
  , _tankDiameterMm(DEFAULT_TANK_DIAMETER_MM)
  , _sensorOffsetMm(DEFAULT_SENSOR_OFFSET_MM)
  , _fullDistMm(DEFAULT_FULL_DISTANCE_MM)
  , _offsetMm(0)
  , _calibration(1.0f)
  , _hallHighDistMm(DEFAULT_HALL_HIGH_DIST_MM)
  , _lastSampleMs(0)
  , _lastValidUsMs(0)
  , _lastValidFloatMs(0)
  , _totalUsReadings(0)
  , _failedUsReadings(0)
{
}

void SensorManager::begin() {
  // Bridge mode: sensors are read by Sender Arduino Uno and received via UART
  _rawFloatLow  = false;
  _rawFloatHigh = false;
  _floatLowState  = _rawFloatLow;
  _floatHighState = _rawFloatHigh;
  _floatLowValid  = true;
  _floatHighValid = true;
  _lastFloatLowChange  = millis();
  _lastFloatHighChange = millis();
  _lastValidUsMs       = millis();
  _lastValidFloatMs    = millis();

  DBG_PRINTLN("[Sensor] Initialized");
  DBG_PRINTF("[Sensor] Mode=%u TankH=%umm Dia=%umm\n",
             static_cast<uint8_t>(_mode), _tankHeightMm, _tankDiameterMm);
}

void SensorManager::update() {
  uint32_t now = millis();
  if (now - _lastSampleMs < SENSOR_SAMPLE_MS) return;
  _lastSampleMs = now;

  if (!_hasRemote) return;
  _floatLowState  = _remoteFloatLow;
  _floatHighState = _remoteFloatHigh;
  _floatLowValid  = true;
  _floatHighValid = true;
  _lastValidFloatMs = now;
  if (!_floatLowState && _floatHighState) {
    _sensorFailFlags |= ALARM_FLOAT_FAULT;
  } else {
    _sensorFailFlags &= ~ALARM_FLOAT_FAULT;
  }

  uint16_t dist = _remoteUsValid ? _remoteUsMm : 0;
  _totalUsReadings++;
  if (dist >= US_MIN_DISTANCE_MM && dist <= US_MAX_DISTANCE_MM) {
    _ultrasonicMm = dist;
    _usValid = true;
    _lastValidUsMs = now;
    _sensorFailFlags &= ~ALARM_ULTRASONIC_BAD;
  } else {
    _failedUsReadings++;
    if (now - _lastValidUsMs > SENSOR_INVALID_TIMEOUT) {
      _ultrasonicMm = 0;
      _usValid = false;
      if (_mode == SENSOR_MODE_ULTRASONIC || _mode == SENSOR_MODE_HYBRID) {
        _sensorFailFlags |= ALARM_ULTRASONIC_BAD;
        if (_mode == SENSOR_MODE_HYBRID) _usLatchedFallback = true;
      }
    }
  }

  // Validate float health (we always have them connected in hybrid/float modes)
  if (_mode == SENSOR_MODE_FLOAT || _mode == SENSOR_MODE_HYBRID) {
    if (now - _lastValidFloatMs > SENSOR_INVALID_TIMEOUT && !_floatLowValid) {
      _sensorFailFlags |= ALARM_FLOAT_FAULT;
    }
  }

  if (_mode == SENSOR_MODE_HYBRID) {
    // Ultrasonic is the primary source in Hybrid mode; only genuine ultrasonic
    // timeouts/faults (checked above) latch fallback to reed switches.
    _mismatch = false;
    if (_usLatchedFallback) {
      _sensorFailFlags |= ALARM_ULTRASONIC_BAD;
    }
  } else {
    _mismatch = false;
    _usLatchedFallback = false;
  }

  computeLevel();
}

uint16_t SensorManager::readUltrasonic() {
  // Clean trigger pulse (low for 5us, high for 10us, then low)
  digitalWrite(PIN_US_TRIG, LOW);
  delayMicroseconds(5);
  digitalWrite(PIN_US_TRIG, HIGH);
  delayMicroseconds(10);
  digitalWrite(PIN_US_TRIG, LOW);

  // Read echo with timeout
  uint32_t duration = pulseIn(PIN_US_ECHO, HIGH, US_TIMEOUT_US);
  if (duration == 0) return 0;

  // Convert to mm: distance = duration(us) * 0.343 mm/us / 2
  // = duration * 0.1715
  uint32_t mm = (duration * 343u) / 2000u;
  if (mm > US_MAX_DISTANCE_MM) return 0;
  return static_cast<uint16_t>(mm);
}

void SensorManager::readFloats() {
  uint32_t now = millis();

  bool rawLow  = (digitalRead(PIN_FLOAT_LOW)  == (FLOAT_ACTIVE_LOW ? LOW : HIGH));
  bool rawHigh = (digitalRead(PIN_FLOAT_HIGH) == (FLOAT_ACTIVE_LOW ? LOW : HIGH));

  if (rawLow != _rawFloatLow) {
    _rawFloatLow = rawLow;
    _lastFloatLowChange = now;
  }
  if (rawHigh != _rawFloatHigh) {
    _rawFloatHigh = rawHigh;
    _lastFloatHighChange = now;
  }

  // Apply debounce
  if (now - _lastFloatLowChange  >= FLOAT_DEBOUNCE_MS) _floatLowState  = _rawFloatLow;
  if (now - _lastFloatHighChange >= FLOAT_DEBOUNCE_MS) _floatHighState = _rawFloatHigh;

  _lastValidFloatMs = now;
  _floatLowValid  = true;
  _floatHighValid = true;

  // Impossible physical state: upper Hall sensor closed while lower Hall sensor is open
  if (!_floatLowState && _floatHighState) {
    _sensorFailFlags |= ALARM_FLOAT_FAULT;
  }
}

void SensorManager::computeLevel() {
  // _sensorOffsetMm is total distance from ultrasonic sensor to tank floor (e.g. 200cm)
  // _fullDistMm is distance from ultrasonic sensor to 100% full water (e.g. 30cm)
  uint16_t sensorToEmptyMm = (_sensorOffsetMm > 0) ? _sensorOffsetMm : _tankHeightMm;
  uint16_t usableSpanMm = (sensorToEmptyMm > _fullDistMm) ? (sensorToEmptyMm - _fullDistMm) : _tankHeightMm;
  if (usableSpanMm == 0) usableSpanMm = 1;

  uint16_t levelMm = 0;
  uint8_t  pct = 255;

  switch (_mode) {
    case SENSOR_MODE_ULTRASONIC: {
      if (_usValid) {
        int32_t lv = static_cast<int32_t>(sensorToEmptyMm)
                   - static_cast<int32_t>(_ultrasonicMm)
                   + static_cast<int32_t>(_offsetMm);
        lv = static_cast<int32_t>(lv * _calibration);
        if (lv < 0) lv = 0;
        if (lv > usableSpanMm) lv = usableSpanMm;
        levelMm = static_cast<uint16_t>(lv);
        pct = static_cast<uint8_t>((uint32_t)levelMm * 100u / usableSpanMm);
      }
      break;
    }

    case SENSOR_MODE_FLOAT: {
      // Two Hall-effect switches on fixed bracket (500mm apart, upper at _hallHighDistMm from US)
      uint16_t hallLowDist = _hallHighDistMm + HALL_SPACING_MM;
      if (_floatHighState) {
        int32_t lv = static_cast<int32_t>(sensorToEmptyMm) - static_cast<int32_t>(_hallHighDistMm);
        if (lv < 0) lv = 0;
        if (lv > _tankHeightMm) lv = _tankHeightMm;
        levelMm = static_cast<uint16_t>(lv);
        pct = static_cast<uint8_t>((uint32_t)levelMm * 100u / _tankHeightMm);
      } else if (_floatLowState) {
        // Water is between lower and upper Hall sensors
        int32_t midDist = static_cast<int32_t>(_hallHighDistMm) + (HALL_SPACING_MM / 2);
        int32_t lv = static_cast<int32_t>(sensorToEmptyMm) - midDist;
        if (lv < 0) lv = 0;
        if (lv > _tankHeightMm) lv = _tankHeightMm;
        levelMm = static_cast<uint16_t>(lv);
        pct = static_cast<uint8_t>((uint32_t)levelMm * 100u / _tankHeightMm);
      } else {
        // Below lower Hall sensor
        int32_t lv = static_cast<int32_t>(sensorToEmptyMm) - static_cast<int32_t>(hallLowDist) - 100;
        if (lv < 0) lv = 0;
        levelMm = static_cast<uint16_t>(lv);
        pct = static_cast<uint8_t>((uint32_t)levelMm * 100u / _tankHeightMm);
      }
      break;
    }

    case SENSOR_MODE_HYBRID: {
      // If ultrasonic is valid AND agrees with reed switches (_mismatch == false), use ultrasonic.
      // If ultrasonic faults or gives mismatched/erroneous readings, take ultrasonic out of service
      // and seamlessly fall back to the reed switches for level control.
      if (_usValid && !_usLatchedFallback) {
        int32_t lv = static_cast<int32_t>(sensorToEmptyMm)
                   - static_cast<int32_t>(_ultrasonicMm)
                   + static_cast<int32_t>(_offsetMm);
        lv = static_cast<int32_t>(lv * _calibration);
        if (lv < 0) lv = 0;
        if (lv > usableSpanMm) lv = usableSpanMm;
        levelMm = static_cast<uint16_t>(lv);
        pct = static_cast<uint8_t>((uint32_t)levelMm * 100u / usableSpanMm);
      } else {
        uint16_t hallLowDist = _hallHighDistMm + HALL_SPACING_MM;
        if (_floatHighState) {
          int32_t lv = static_cast<int32_t>(sensorToEmptyMm) - static_cast<int32_t>(_hallHighDistMm);
          if (lv < 0) lv = 0;
          if (lv > _tankHeightMm) lv = _tankHeightMm;
          levelMm = static_cast<uint16_t>(lv);
          pct = static_cast<uint8_t>((uint32_t)levelMm * 100u / _tankHeightMm);
        } else if (_floatLowState) {
          int32_t midDist = static_cast<int32_t>(_hallHighDistMm) + (HALL_SPACING_MM / 2);
          int32_t lv = static_cast<int32_t>(sensorToEmptyMm) - midDist;
          if (lv < 0) lv = 0;
          if (lv > _tankHeightMm) lv = _tankHeightMm;
          levelMm = static_cast<uint16_t>(lv);
          pct = static_cast<uint8_t>((uint32_t)levelMm * 100u / _tankHeightMm);
        } else {
          int32_t lv = static_cast<int32_t>(sensorToEmptyMm) - static_cast<int32_t>(hallLowDist) - 100;
          if (lv < 0) lv = 0;
          levelMm = static_cast<uint16_t>(lv);
          pct = static_cast<uint8_t>((uint32_t)levelMm * 100u / _tankHeightMm);
        }
      }
      break;
    }
  }

  _levelMm = levelMm;
  _levelPct = pct;
}

void SensorManager::crossCheck() {
  // In hybrid mode, cross-validate ultrasonic with floats
  if (!_usValid) {
    _mismatch = false;
    return;
  }

  // Exact physical comparison against fixed Hall-effect sensor positions
  // Upper Hall is at _hallHighDistMm from ultrasonic; Lower Hall is 500mm below it.
  // Smaller _ultrasonicMm = higher water level!
  const uint16_t hallHighDist = _hallHighDistMm;
  const uint16_t hallLowDist  = _hallHighDistMm + HALL_SPACING_MM;

  bool mismatch = false;

  if (_floatLowState && _ultrasonicMm > hallLowDist + MISMATCH_TOLERANCE_MM) {
    mismatch = true;
  }
  if (!_floatLowState && _ultrasonicMm + MISMATCH_TOLERANCE_MM < hallLowDist) {
    mismatch = true;
  }
  if (_floatHighState && _ultrasonicMm > hallHighDist + MISMATCH_TOLERANCE_MM) {
    mismatch = true;
  }
  if (!_floatHighState && _ultrasonicMm + MISMATCH_TOLERANCE_MM < hallHighDist) {
    mismatch = true;
  }

  // Never emit ALARM_MISMATCH (0x40); hybrid mode latches to reed switches instead
  _mismatch = mismatch;
  _sensorFailFlags &= ~ALARM_MISMATCH;
}

void SensorManager::setTankParams(uint16_t heightMm, uint16_t diameterMm,
                                  uint16_t sensorOffsetMm, uint16_t fullDistMm,
                                  int16_t offsetMm, float calibration) {
  if (heightMm > 0) _tankHeightMm = heightMm;
  if (diameterMm > 0) _tankDiameterMm = diameterMm;
  _sensorOffsetMm = sensorOffsetMm;
  _fullDistMm     = fullDistMm;
  _offsetMm       = offsetMm;
  if (calibration > 0.1f && calibration < 10.0f) {
    _calibration = calibration;
  }
  DBG_PRINTF("[Sensor] Params updated: H=%umm D=%umm Offset=%umm Cal=%.2f\n",
             _tankHeightMm, _tankDiameterMm, _sensorOffsetMm, _calibration);
}
