package com.github.kr328.clash.glue.remote

import android.content.Context
import android.net.Uri
import co.touchlab.kermit.Logger
import com.github.kr328.clash.common.constants.Authorities
import com.github.kr328.clash.service.StatusProvider

class StatusClient(private val context: Context) {
  private val uri: Uri
    get() {
      return Uri.Builder().scheme("content").authority(Authorities.STATUS_PROVIDER).build()
    }

  fun status(): StatusProvider.Profile? {
    return try {
      val result =
        context.contentResolver.call(uri, StatusProvider.METHOD_CURRENT_PROFILE, null, null)

      result?.let { StatusProvider.Profile(it.getString("name"), it.getBoolean("blocked")) }
    } catch (e: Exception) {
      Logger.w("Query current profile: $e", e)

      null
    }
  }
}
