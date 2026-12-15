/**
 * @file SimpleJson.h
 * @brief Lightweight JSON parser/serializer - NO external dependency
 * @author Ehsan Abolhasani (احسان ابوالحسنی)
 *
 * This is a minimal JSON parser sufficient for our BLE protocol needs.
 * It does NOT depend on ArduinoJson library, making it compatible with
 * ArduinoDroid and minimal Arduino installations.
 *
 * Supports:
 *  - Parsing flat JSON objects with string/number/bool values
 *  - Serializing flat JSON objects
 *  - One level of nested objects (for "data": {...})
 */

#ifndef SIMPLE_JSON_H
#define SIMPLE_JSON_H

#include <Arduino.h>

class SimpleJsonParser {
public:
  /// Parse a JSON string and look for a key at the top level.
  /// Returns the value as String (for strings, the quotes are stripped).
  /// Returns empty String if not found.
  static String getString(const String& json, const char* key) {
    String k = "\"" + String(key) + "\"";
    int idx = findKey(json, k);
    if (idx < 0) return "";
    int valStart = skipWhitespace(json, idx);
    if (valStart >= (int)json.length()) return "";
    char c = json[valStart];
    if (c == '"') {
      // String value
      int end = json.indexOf('"', valStart + 1);
      if (end < 0) return "";
      return json.substring(valStart + 1, end);
    }
    // Non-string value (number/bool/null) - return until , or }
    int end = valStart;
    while (end < (int)json.length()) {
      char ch = json[end];
      if (ch == ',' || ch == '}' || ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t') break;
      end++;
    }
    return json.substring(valStart, end);
  }

  /// Get a long/int value
  static long getLong(const String& json, const char* key, long defaultVal = 0) {
    String v = getString(json, key);
    if (v.length() == 0) return defaultVal;
    return v.toInt();
  }

  /// Get an int value
  static int getInt(const String& json, const char* key, int defaultVal = 0) {
    return (int)getLong(json, key, defaultVal);
  }

  /// Get a bool value (true/false or 1/0)
  static bool getBool(const String& json, const char* key, bool defaultVal = false) {
    String v = getString(json, key);
    v.toLowerCase();
    if (v == "true" || v == "1") return true;
    if (v == "false" || v == "0") return false;
    return defaultVal;
  }

  /// Get a float value
  static float getFloat(const String& json, const char* key, float defaultVal = 0.0f) {
    String v = getString(json, key);
    if (v.length() == 0) return defaultVal;
    return v.toFloat();
  }

  /// Extract a nested object body as a String (without outer braces).
  /// Returns empty String if not found or not an object.
  static String getObject(const String& json, const char* key) {
    String k = "\"" + String(key) + "\"";
    int idx = findKey(json, k);
    if (idx < 0) return "";
    int valStart = skipWhitespace(json, idx);
    if (valStart >= (int)json.length() || json[valStart] != '{') return "";
    // Find matching closing brace
    int depth = 0;
    int end = valStart;
    for (int i = valStart; i < (int)json.length(); i++) {
      char ch = json[i];
      if (ch == '{') depth++;
      else if (ch == '}') {
        depth--;
        if (depth == 0) { end = i; break; }
      }
    }
    return json.substring(valStart + 1, end);
  }

private:
  /// Find the position of a key in the JSON, return position of value start
  /// (after the colon), or -1 if not found.
  static int findKey(const String& json, const String& key) {
    int searchFrom = 0;
    while (true) {
      int kIdx = json.indexOf(key, searchFrom);
      if (kIdx < 0) return -1;
      // Make sure it's actually a key (followed by optional whitespace then ':')
      int i = kIdx + key.length();
      while (i < (int)json.length() && (json[i] == ' ' || json[i] == '\t' ||
                                         json[i] == '\n' || json[i] == '\r')) i++;
      if (i < (int)json.length() && json[i] == ':') {
        return i + 1;  // position after colon
      }
      searchFrom = kIdx + 1;
    }
  }

  /// Skip whitespace starting at pos, return first non-whitespace position
  static int skipWhitespace(const String& json, int pos) {
    while (pos < (int)json.length() && (json[pos] == ' ' || json[pos] == '\t' ||
                                         json[pos] == '\n' || json[pos] == '\r')) {
      pos++;
    }
    return pos;
  }
};

/**
 * @brief Simple JSON string builder
 */
class SimpleJsonBuilder {
public:
  SimpleJsonBuilder() : _buf() {
    _buf.reserve(512);
    _buf = "{";
    _first = true;
  }

  /// Add a string field
  void add(const char* key, const String& value) {
    if (!_first) _buf += ",";
    _first = false;
    _buf += "\"";
    _buf += key;
    _buf += "\":\"";
    // Escape any quotes/backslashes in value
    for (size_t i = 0; i < value.length(); i++) {
      char c = value[i];
      if (c == '"' || c == '\\') _buf += "\\";
      _buf += c;
    }
    _buf += "\"";
  }

  /// Add a C-string field
  void add(const char* key, const char* value) {
    add(key, String(value));
  }

  /// Add a long field
  void add(const char* key, long value) {
    if (!_first) _buf += ",";
    _first = false;
    _buf += "\"";
    _buf += key;
    _buf += "\":";
    _buf += String(value);
  }

  /// Add an int field
  void add(const char* key, int value) {
    add(key, (long)value);
  }

  /// Add an unsigned int field
  void add(const char* key, unsigned int value) {
    if (!_first) _buf += ",";
    _first = false;
    _buf += "\"";
    _buf += key;
    _buf += "\":";
    _buf += String((long)value);
  }

  /// Add a uint32_t field
  void add(const char* key, uint32_t value) {
    if (!_first) _buf += ",";
    _first = false;
    _buf += "\"";
    _buf += key;
    _buf += "\":";
    _buf += String((long)value);
  }

  /// Add a uint16_t field
  void add(const char* key, uint16_t value) {
    add(key, (long)value);
  }

  /// Add a bool field
  void add(const char* key, bool value) {
    if (!_first) _buf += ",";
    _first = false;
    _buf += "\"";
    _buf += key;
    _buf += "\":";
    _buf += value ? "true" : "false";
  }

  /// Add a float field (with 2 decimal places)
  void addFloat(const char* key, float value) {
    if (!_first) _buf += ",";
    _first = false;
    _buf += "\"";
    _buf += key;
    _buf += "\":";
    // Print float with 2 decimal places
    char fbuf[20];
    snprintf(fbuf, sizeof(fbuf), "%.2f", value);
    _buf += fbuf;
  }

  /// Add a raw JSON fragment (already-formatted JSON value)
  void addRaw(const char* key, const String& rawJson) {
    if (!_first) _buf += ",";
    _first = false;
    _buf += "\"";
    _buf += key;
    _buf += "\":";
    _buf += rawJson;
  }

  /// Begin a nested object field. Returns a marker; call endObject() after adding fields.
  void beginObject(const char* key) {
    if (!_first) _buf += ",";
    _first = false;
    _buf += "\"";
    _buf += key;
    _buf += "\":{";
    _first = true;  // reset for inner object
  }

  /// End a nested object. After this, the next add() goes to the outer object.
  void endObject() {
    _buf += "}";
    _first = false;
  }

  /// Get the final JSON string
  String toString() {
    return _buf + "}";
  }

  /// Reset for reuse
  void reset() {
    _buf = "{";
    _first = true;
  }

private:
  String _buf;
  bool _first;
};

#endif // SIMPLE_JSON_H
