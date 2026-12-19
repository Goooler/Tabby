package com.github.kr328.clash.glue.util

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import co.touchlab.kermit.Logger
import java.util.zip.ZipFile

object ApplicationObserver {
  private val _visibleActivities: MutableSet<Activity> = mutableSetOf()

  private var visibleChanged: (Boolean) -> Unit = {}

  private var appVisible = false
    set(value) {
      if (field != value) {
        field = value

        visibleChanged(value)
      }
    }

  val createdActivities: Set<Activity>
    field: MutableSet<Activity> = mutableSetOf()

  private val activityObserver =
    object : Application.ActivityLifecycleCallbacks {
      @Synchronized
      override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        createdActivities.add(activity)
      }

      @Synchronized
      override fun onActivityDestroyed(activity: Activity) {
        createdActivities.remove(activity)
        _visibleActivities.remove(activity)
        appVisible = _visibleActivities.isNotEmpty()
      }

      override fun onActivityStarted(activity: Activity) {
        _visibleActivities.add(activity)
        appVisible = true
      }

      override fun onActivityStopped(activity: Activity) {
        _visibleActivities.remove(activity)
        appVisible = _visibleActivities.isNotEmpty()
      }

      override fun onActivityPaused(activity: Activity) {}

      override fun onActivityResumed(activity: Activity) {}

      override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    }

  fun onVisibleChanged(visibleChanged: (Boolean) -> Unit) {
    this.visibleChanged = visibleChanged
  }

  fun attach(application: Application) {
    application.registerActivityLifecycleCallbacks(activityObserver)
  }
}

fun Context.verifyApk(): Boolean {
  return try {
    val info = applicationInfo
    val sources = listOfNotNull(info.sourceDir) + info.splitSourceDirs.orEmpty()
    val libraries = setOf("libconcord.so", "libconcord_tsnet.so", "libconcord_jni.so")
    val missing = Build.SUPPORTED_ABIS.associateWith { libraries.toMutableSet() }
    for (source in sources) {
      ZipFile(source).use { apk ->
        for ((abi, names) in missing) {
          names.removeAll { apk.getEntry("lib/$abi/$it") != null }
          if (names.isEmpty()) return true
        }
      }
    }
    false
  } catch (e: Exception) {
    Logger.e("Verify apk failed: ${e.message}", e)
    false
  }
}
