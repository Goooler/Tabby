package com.github.kr328.clash.app

import android.app.ActivityManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotEmpty
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import com.github.kr328.clash.core.database.Imported
import com.github.kr328.clash.core.database.ImportedDao
import com.github.kr328.clash.core.database.initializeDatabase
import com.github.kr328.clash.core.model.Profile
import com.github.kr328.clash.glue.remote.Remote
import com.github.kr328.clash.glue.util.withCore
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.service.util.importedDir
import com.github.kr328.clash.service.util.sendOverrideChanged
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeNotNull
import org.junit.Test

// Run through .github/scripts/test_concord_vpn.py, which checks for existing installs before setup.
class VpnIntegrationTest {
  private val instrumentation = InstrumentationRegistry.getInstrumentation()
  private val context = instrumentation.targetContext

  private fun shell(command: String): String {
    val output = instrumentation.uiAutomation.executeShellCommand(command)
    return ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().use { it.readText() }
  }

  @Test
  fun blockRepairReloadAndStop() = runBlocking {
    val args = InstrumentationRegistry.getArguments()
    assumeNotNull(args.getString("fixturePort"))
    val port = checkNotNull(args.getString("fixturePort")).toInt()
    val proxy = checkNotNull(args.getString("proxyPort")).toInt()
    val store = ServiceStore(context)
    // The app initializes Room in the worker. This fixture runs in the main process.
    initializeDatabase(context)
    val dao = ImportedDao()
    assertThat(store.activeProfile).isNull()
    assertThat(dao.queryAllUUIDs()).isEmpty()
    val uuid = Uuid.random()
    val dir = context.importedDir.resolve(uuid.toString()).apply { mkdirs() }
    val config = dir.resolve("config.yaml")
    val invalid = "proxies: ["
    val valid =
      """
      proxies:
        - {name: Fixture, type: socks5, server: 127.0.0.1, port: $proxy}
      rules: ['MATCH,Fixture']
    """
        .trimIndent()
    val broadcasts = Remote.broadcasts
    fun command(action: String) {
      val name = context.packageName
      shell("am start -W -p $name -a $name.intent.action.$action")
    }

    // Probe as the shell UID, outside Tabby's process and its protected sockets.
    fun probe(): String {
      check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
      val (output, input) = instrumentation.uiAutomation.executeShellCommandRw("sh")
      return ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().use { reader ->
        ParcelFileDescriptor.AutoCloseOutputStream(input).bufferedWriter().use { writer ->
          writer.write(
            """(printf 'GET /check HTTP/1.0\r\n\r\n'; sleep .3) | timeout 4 nc -w 2 10.0.2.2 $port""",
          )
        }
        reader.readText().substringAfter("\r\n\r\n").trim()
      }
    }

    suspend fun expectExit(expected: String) {
      withTimeout(10.seconds) {
        while (true) {
          val actual = probe()
          if (actual == expected) break
          assertThat(actual, "unexpected route while waiting for $expected").isEmpty()
          delay(100.milliseconds)
        }
      }
    }

    config.writeText(invalid)
    dao.insert(Imported(uuid, "Fixture", Profile.Type.File, "", 0, 0, 0, 0, 0, 0))
    store.bypassPrivateNetwork = false
    store.activeProfile = uuid
    try {
      val version = readCoreVersion()
      assertThat(version).isNotEmpty()
      expectExit("DIRECT")
      command("START_CORE")
      withTimeout(15.seconds) { broadcasts.trafficBlockedFlow.first { it } }
      val connectivity = checkNotNull(context.getSystemService(ConnectivityManager::class.java))
      val firstVpn = checkNotNull(connectivity.activeNetwork)
      val caps = connectivity.getNetworkCapabilities(firstVpn)
      assertThat(caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN), "VPN routing when blocked")
        .isEqualTo(true)
      assertThat(probe(), "traffic while blocked").isEmpty()
      config.writeText(valid)
      context.sendOverrideChanged()
      withTimeout(15.seconds) { broadcasts.profileLoadedFlow.first { it } }
      expectExit("PROXY")

      // Kill only this app's worker. No new start command or IPC query should be
      // needed for Android to recreate the session and install a fresh VPN.
      val activity = checkNotNull(context.getSystemService(ActivityManager::class.java))
      fun workerPid() =
        activity.runningAppProcesses
          .single {
            it.uid == Process.myUid() && it.processName == context.packageName + ":background"
          }
          .pid
      val oldPid = workerPid()
      assertThat(oldPid).isNotEqualTo(Process.myPid())
      // Model a worker killed between writing the recipe and finishing the apply.
      val snapshots = context.filesDir.resolve("profile-snapshots").apply { mkdirs() }
      val abandoned =
        listOf(context.filesDir, snapshots).flatMap { root ->
          val source = File.createTempFile("profile-", ".yaml", root).apply { writeText(valid) }
          val recipe =
            source.resolveSibling("${source.nameWithoutExtension}.json").apply { writeText("{}") }
          listOf(source, recipe)
        }
      Process.killProcess(oldPid)
      withTimeout(30.seconds) {
        while (true) {
          val network = connectivity.activeNetwork
          if (
            network != null &&
              network != firstVpn &&
              connectivity
                .getNetworkCapabilities(network)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
          )
            break
          delay(100.milliseconds)
        }
        broadcasts.profileLoadedFlow.first { it }
      }
      assertThat(workerPid()).isNotEqualTo(oldPid)
      for (file in abandoned) assertThat(file.exists(), file.name).isFalse()
      assertThat(config.readText()).isEqualTo(valid)
      assertThat(readCoreVersion()).isEqualTo(version)
      expectExit("PROXY")
      config.writeText(invalid)
      context.sendOverrideChanged()
      repeat(3) { assertThat(probe(), "last valid route during reload").isEqualTo("PROXY") }
      command("STOP_CORE")
      withTimeout(15.seconds) { broadcasts.coreRunningFlow.first { !it } }
      expectExit("DIRECT")
      config.writeText(valid)
      command("START_CORE")
      withTimeout(15.seconds) { broadcasts.profileLoadedFlow.first { it } }
      expectExit("PROXY")
      command("STOP_CORE")
      withTimeout(15.seconds) { broadcasts.coreRunningFlow.first { !it } }
      expectExit("DIRECT")
    } finally {
      if (broadcasts.coreRunning) command("STOP_CORE")
      store.activeProfile = null
      dao.remove(uuid)
      dir.deleteRecursively()
    }
  }

  private suspend fun readCoreVersion(): String {
    Remote.service.bind()
    try {
      return withTimeout(10.seconds) { withCore { queryCoreVersion() } }
    } finally {
      Remote.service.unbind()
    }
  }
}
