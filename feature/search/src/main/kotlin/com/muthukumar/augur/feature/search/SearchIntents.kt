package com.muthukumar.augur.feature.search

import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock

internal fun Ask.Alarm.intent(): Intent = Intent(AlarmClock.ACTION_SET_ALARM)
    .putExtra(AlarmClock.EXTRA_HOUR, hour)
    .putExtra(AlarmClock.EXTRA_MINUTES, minute)
    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)

internal fun Ask.Timer.intent(): Intent = Intent(AlarmClock.ACTION_SET_TIMER)
    .putExtra(AlarmClock.EXTRA_LENGTH, length.seconds.toInt())
    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)

/** Opens the dialler or a new message; it never calls or sends by itself. */
internal fun Reach.intent(number: String): Intent = when (this) {
    Reach.CALL -> Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
    Reach.MESSAGE -> Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
}

internal fun SearchResult.Web.intent(): Intent = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, text)

internal fun SearchResult.Store.intent(): Intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=${Uri.encode(text)}"))
