package com.watertank.control.util;

/**
 * Maps alarm flag bitmask to human-readable names (Persian).
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class AlarmMapper {

    private AlarmMapper() {}

    public static String getName(int flag) {
        if (flag == 0) return "بدون آلارم";
        if ((flag & Constants.ALARM_NRF_TIMEOUT) != 0)
            return "قطع ارتباط فرستنده و گیرنده — خاموشی اضطراری پمپ";
        if ((flag & Constants.ALARM_WATCHDOG_RESET) != 0)
            return "ریست Watchdog";
        if ((flag & Constants.ALARM_DRY_RUN) != 0)
            return "خشک‌کار پمپ";
        if ((flag & Constants.ALARM_PUMP_FAULT) != 0)
            return "خطای پمپ";
        if ((flag & Constants.ALARM_FLOW_TIMEOUT) != 0)
            return "قطع فلومتر";
        if ((flag & Constants.ALARM_SENSOR_FAIL) != 0)
            return "خرابی سنسور";
        if ((flag & Constants.ALARM_MISMATCH) != 0)
            return "عدم تطابق سنسورها";
        if ((flag & Constants.ALARM_FLOAT_FAULT) != 0)
            return "خرابی رید سوئیچ";
        if ((flag & Constants.ALARM_OVERCURRENT) != 0)
            return "جریان بیش از حد";
        if ((flag & Constants.ALARM_SYSTEM) != 0)
            return "خطای سیستم";
        if ((flag & Constants.ALARM_ULTRASONIC_BAD) != 0)
            return "خطای اولتراسونیک — انتقال خودکار به رید سوئیچ‌ها";
        if ((flag & Constants.ALARM_CONFIG_ERROR) != 0)
            return "خطای پیکربندی";
        if ((flag & Constants.ALARM_US_OVERFLOW) != 0 && (flag & Constants.ALARM_EMERGENCY) != 0)
            return "هشدار اضطراری: سطح مخزن ۱۰۰٪+ است! پمپ را خاموش کنید";
        if ((flag & Constants.ALARM_EMERGENCY) != 0)
            return "خاموش اضطراری";
        if ((flag & Constants.ALARM_US_LOW_LEVEL) != 0)
            return "سطح بحرانی اولتراسونیک";
        if ((flag & Constants.ALARM_US_OVERFLOW) != 0)
            return "سرریز مخزن (سطح ۱۰۰٪+)";
        return "آلارم ناشناخته (0x" + Integer.toHexString(flag) + ")";
    }

    public static String getAllNames(int flags) {
        if (flags == 0) return "بدون آلارم";
        StringBuilder sb = new StringBuilder();
        if ((flags & Constants.ALARM_NRF_TIMEOUT) != 0)    sb.append("قطع NRF، ");
        if ((flags & Constants.ALARM_WATCHDOG_RESET) != 0) sb.append("Watchdog، ");
        if ((flags & Constants.ALARM_DRY_RUN) != 0)        sb.append("خشک‌کار، ");
        if ((flags & Constants.ALARM_PUMP_FAULT) != 0)     sb.append("خطای پمپ، ");
        if ((flags & Constants.ALARM_FLOW_TIMEOUT) != 0)   sb.append("قطع فلومتر، ");
        if ((flags & Constants.ALARM_SENSOR_FAIL) != 0)    sb.append("خرابی سنسور، ");
        if ((flags & Constants.ALARM_MISMATCH) != 0)       sb.append("تطابق نکرده، ");
        if ((flags & Constants.ALARM_FLOAT_FAULT) != 0)    sb.append("خرابی رید سوئیچ، ");
        if ((flags & Constants.ALARM_OVERCURRENT) != 0)    sb.append("جریان بیش‌ازحد، ");
        if ((flags & Constants.ALARM_SYSTEM) != 0)         sb.append("خطای سیستم، ");
        if ((flags & Constants.ALARM_ULTRASONIC_BAD) != 0) sb.append("اولتراسونیک بد، ");
        if ((flags & Constants.ALARM_CONFIG_ERROR) != 0)   sb.append("خطای کانفیگ، ");
        if ((flags & Constants.ALARM_EMERGENCY) != 0)      sb.append("اضطراری، ");
        if ((flags & Constants.ALARM_US_LOW_LEVEL) != 0)   sb.append("سطح بحرانی اولتراسونیک، ");
        if ((flags & Constants.ALARM_US_OVERFLOW) != 0)    sb.append("سرریز اولتراسونیک، ");
        // Trim trailing comma
        if (sb.length() > 2) sb.setLength(sb.length() - 2);
        return sb.toString();
    }
}
