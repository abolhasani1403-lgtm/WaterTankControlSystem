/**
 * @file FlowMeter.h
 * @brief YF-S201 flow meter driver using interrupt
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 */

#ifndef FLOW_METER_H
#define FLOW_METER_H

#include <Arduino.h>
#include "Config.h"

/**
 * @brief ISR-based flow pulse counter for YF-S201
 */
class FlowMeter {
public:
  FlowMeter();

  /// Initialize pin and attach interrupt
  void begin();

  /// Must be called from ISR — DO NOT call directly
  void isr();

  /// Get total pulses accumulated (and reset accumulator)
  uint32_t getAndResetPulses();

  /// Get current flow rate in mL/min (computed from last interval)
  uint16_t getFlowRateMlMin() const { return _flowRateMlMin; }

  /// True if flow meets both pulse and mL/min thresholds (0 on both = disabled)
  bool isFlowing() const {
    if (_minPulses == 0 && _minFlowMlMin == 0) return true;
    if (_minPulses > 0 && _lastIntervalPulses < _minPulses) return false;
    if (_minFlowMlMin > 0 && _flowRateMlMin < _minFlowMlMin) return false;
    return true;
  }

  /// Set minimum pulses/sec to consider flowing (0 = ignore)
  void setMinPulses(uint16_t minP) { _minPulses = minP; }
  uint16_t getMinPulses() const { return _minPulses; }

  /// Set minimum flow rate in mL/min (e.g. 200 = 0.2 L/min; 0 = ignore)
  void setMinFlowMlMin(uint16_t minMl) { _minFlowMlMin = minMl; }
  uint16_t getMinFlowMlMin() const { return _minFlowMlMin; }

  /// Update flow rate (call once per second)
  void update();

  /// Set calibration factor (pulses per liter) - from app config
  void setPulsePerLiter(uint16_t ppl) { _pulsePerLiter = ppl; }

  /// Total pulses since boot
  uint32_t getTotalPulses() const { return _totalPulses; }

  /// Total mL passed since boot
  uint32_t getTotalMl() const { return _totalMl; }

private:
  volatile uint32_t _pulseCounter;  // accumulator, reset on read
  volatile uint32_t _totalPulses;   // since boot
  uint32_t _lastIntervalPulses;     // pulses in last 1s window
  uint16_t _flowRateMlMin;          // current rate
  uint32_t _totalMl;                // total volume since boot
  uint16_t _pulsePerLiter;          // calibration factor (default FLOW_PULSE_PER_LITER)
  uint16_t _minPulses;              // min pulses/sec for dry-run detection (0 = off)
  uint16_t _minFlowMlMin;           // min flow rate mL/min (0 = off)
  uint32_t _lastUpdateMs;
};

// Global ISR shim — required because attachInterrupt needs a free function
extern FlowMeter g_flowMeter;
inline void flowMeterIsr() { g_flowMeter.isr(); }

#endif /* FLOW_METER_H */
