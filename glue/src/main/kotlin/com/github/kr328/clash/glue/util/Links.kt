package com.github.kr328.clash.glue.util

import android.content.Context
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri

const val CONCORD_GITHUB = "https://github.com/concord-net/concord"
const val CONCORD_COMPATIBILITY = "$CONCORD_GITHUB/blob/main/docs/compatibility.md"
const val TABBY_REPO = "Goooler/Tabby"
const val TABBY_GITHUB = "https://github.com/$TABBY_REPO"
const val TABBY_RELEASES_LATEST = "$TABBY_GITHUB/releases/latest"

fun Context.openLink(link: String) {
  CustomTabsIntent.Builder().build().launchUrl(this, link.toUri())
}
