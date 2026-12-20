package com.github.kr328.clash.profile.vm

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.profile.model.ProfileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class AndroidProfileSources(private val application: Application) : ProfileSources {
  override suspend fun load(): List<ProfileProvider> =
    withContext(Dispatchers.IO) {
      val size = (30 * application.resources.displayMetrics.density).toInt().coerceAtLeast(1)
      val externalProviders =
        application.packageManager
          .queryIntentActivities(Intent(Intents.ACTION_PROVIDE_URL), 0)
          .map {
            val activity = it.activityInfo
            val name = activity.applicationInfo.loadLabel(application.packageManager)
            val summary = activity.loadLabel(application.packageManager)
            val icon =
              activity
                .loadIcon(application.packageManager)
                .toBitmap(width = size, height = size)
                .asImageBitmap()
            val id = ComponentName(activity.packageName, activity.name).flattenToString()
            ProfileProvider.External(name.toString(), summary.toString(), icon, id)
          }

      listOf(
        ProfileProvider.File,
        ProfileProvider.Url,
        ProfileProvider.QR,
      ) + externalProviders
    }
}
