/**
 * @file FlowMeter.cpp
 * @brief Implementation of FlowMeter
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#include "FlowMeter.h"

FlowMeter g_flowMeter;

FlowMeter::FlowMeter()
  : _pulseCounter(0)
  , _totalPulses(0)
  , _lastIntervalPulses(0)
  , _flowRateMlMin(0)
  , _totalMl(0)
  , _pulsePerLiter(FLOW_PULSE_PER_LITER)
  , _minPulses(FLOW_MIN_PULSES_DEFAULT)
  , _minFlowMlMin(FLOW_MIN_RATE_ML_MIN)
  , _lastUpdateMs(0)
{
}

void FlowMeter::begin() {
  pinMode(PIN_FLOW_METER, INPUT_PULLUP);
  attachInterrupt(digitalPinToInterrupt(PIN_FLOW_METER),
                  flowMeterIsr, FALLING);
  _lastUpdateMs = millis();
}

void FlowMeter::isr() {
  // Simple increment; debounce handled by sensor hardware typically
  // For software debounce, check micros() since last pulse
  static volatile uint32_t lastPulseUs = 0;
  uint32_t now = micros();
  if (now - lastPulseUs >= FLOW_DEBOUNCE_US) {
    _pulseCounter++;
    _totalPulses++;
    lastPulseUs = now;
  }
}

uint32_t FlowMeter::getAndResetPulses() {
  noInterrupts();
  uint32_t p = _pulseCounter;
  _pulseCounter = 0;
  interrupts();
  return p;
}

void FlowMeter::update() {
  uint32_t now = millis();
  if (now - _lastUpdateMs < 1000u) return;

  uint32_t elapsed = now - _lastUpdateMs;
  _lastUpdateMs = now;

  uint32_t pulses = getAndResetPulses();
  _lastIntervalPulses = pulses;

  // Flow rate calculation:
  // pulsesPerLiter = _pulsePerLiter (e.g. 450, configurable from app)
  // rate (mL/min)  = pulses * 60000 * 1000 / (elapsed_ms * _pulsePerLiter)
  if (pulses > 0 && elapsed > 0 && _pulsePerLiter > 0) {
    uint64_t mlPerMin = ((uint64_t)pulses * 60000000ULL) /
                        ((uint64_t)elapsed * (uint64_t)_pulsePerLiter);
    _flowRateMlMin = (mlPerMin > 65535u) ? 65535u : (uint16_t)mlPerMin;

    // Accumulate total mL
    uint32_t mlAdded = (pulses * 1000UL) / (uint32_t)_pulsePerLiter;
    _totalMl += mlAdded;
  } else {
    _flowRateMlMin = 0;
  }
}
