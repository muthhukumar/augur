package com.muthukumar.augur.feature.search

import android.content.Intent
import android.provider.Settings
import com.muthukumar.augur.core.design.AugurIcons
import dev.tint.Icons
import dev.tint.TintIcon

/**
 * Pages of Android's settings, found by [label] or one of [keywords]. Wi-Fi, Bluetooth, internet and
 * Do Not Disturb aren't here: a built-in action already covers them.
 */
enum class SettingsPage(val label: String, val keywords: String, val action: String, val icon: TintIcon) {
    ABOUT("About phone", "version android model device", Settings.ACTION_DEVICE_INFO_SETTINGS, Icons.Phone),
    ACCESSIBILITY("Accessibility", "talkback magnification captions", Settings.ACTION_ACCESSIBILITY_SETTINGS, Icons.Eye),
    ACCOUNTS("Accounts", "sync google", Settings.ACTION_SYNC_SETTINGS, Icons.User),
    AIRPLANE("Airplane mode", "flight aeroplane", Settings.ACTION_AIRPLANE_MODE_SETTINGS, AugurIcons.Navigate),
    APPS("Apps", "applications uninstall", Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS, AugurIcons.Dock),
    BATTERY("Battery", "power charge usage", Intent.ACTION_POWER_USAGE_SUMMARY, Icons.Battery),
    CAST("Cast", "chromecast screen tv", Settings.ACTION_CAST_SETTINGS, Icons.Play),
    DATA_USAGE("Data usage", "mobile saver roaming", Settings.ACTION_DATA_USAGE_SETTINGS, Icons.Chart),
    DATE("Date and time", "clock timezone zone", Settings.ACTION_DATE_SETTINGS, Icons.Clock),
    DEFAULT_APPS("Default apps", "browser launcher home", Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Icons.Star),
    DEVELOPER("Developer options", "debugging usb adb", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, Icons.Branch),
    DISPLAY("Display", "screen font dark theme wallpaper", Settings.ACTION_DISPLAY_SETTINGS, AugurIcons.Sun),
    KEYBOARD("Keyboard", "input typing gboard", Settings.ACTION_INPUT_METHOD_SETTINGS, AugurIcons.Label),
    LANGUAGE("Language", "locale region", Settings.ACTION_LOCALE_SETTINGS, AugurIcons.Globe),
    LOCATION("Location", "gps maps", Settings.ACTION_LOCATION_SOURCE_SETTINGS, AugurIcons.Place),
    NFC("NFC", "contactless tap pay", Settings.ACTION_NFC_SETTINGS, Icons.Card),
    NOTIFICATIONS("Notifications", "alerts", Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS, Icons.Bell),
    PRIVACY("Privacy", "permissions camera microphone", Settings.ACTION_PRIVACY_SETTINGS, Icons.EyeOff),
    SECURITY("Security", "fingerprint face pin password", Settings.ACTION_SECURITY_SETTINGS, Icons.Shield),
    SOUND("Sound", "volume ringtone vibration", Settings.ACTION_SOUND_SETTINGS, Icons.Vibrate),
    STORAGE("Storage", "space disk memory full", Settings.ACTION_INTERNAL_STORAGE_SETTINGS, AugurIcons.Database),
    VPN("VPN", "tunnel private network", Settings.ACTION_VPN_SETTINGS, Icons.Key),
}
