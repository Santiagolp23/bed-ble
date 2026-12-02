package dev.santi.bed.ble

/** What the connection chip shows. One value at a time. */
enum class LinkState {
    NEEDS_PERMISSION,
    BLUETOOTH_OFF,
    CHOOSING, // no saved bed yet: scanning for "Smartbed…" names, user picks one
    SEARCHING, // looking for the saved bed's advertisement
    NOT_FOUND, // not seen advertising: out of range, or another phone holds the link
    CONNECTING,
    REFUSED, // seen, but the connection failed: another device is probably connected
    CONNECTED,
    PAUSED, // app in background, link released
}

data class FoundBed(val name: String, val address: String)
