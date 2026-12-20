package com.github.kr328.clash.settings.vm

import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.github.kr328.clash.settings.model.OverrideValues
import com.github.kr328.clash.settings.vm.CoreSettingsViewModel.ImportType
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class OverrideEditorTest {
  private val initial = CompletableDeferred<OverrideValues>()
  private var saved: OverrideValues? = null
  private var clears = 0
  private val repository =
    object : OverrideRepository {
      override suspend fun load() = initial.await()

      override suspend fun save(values: OverrideValues) {
        saved = values
      }

      override suspend fun clear() {
        clears++
      }
    }

  @BeforeTest
  fun setup() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @AfterTest
  fun cleanup() {
    Dispatchers.resetMain()
  }

  @Test
  fun leavingBeforeLoadDoesNotOverwriteStoredOverrides() = runTest {
    val vm = OverrideSettingsViewModel(repository, this)
    vm.persist()
    vm.viewModelScope.cancel()
    testScheduler.runCurrent()
    assertThat(saved).isNull()
  }

  @Test
  fun reorderingHostsAndEditingDnsPreserveOtherSettings() = runTest {
    initial.complete(OverrideValues(httpPort = 7890, hosts = mapOf("a" to "1", "b" to "2")))
    val vm = OverrideSettingsViewModel(repository, this)
    vm.updateHosts(linkedMapOf("b" to "2", "a" to "1"))
    vm.updateDnsEnable(true)
    vm.persist()
    vm.viewModelScope.cancel()
    testScheduler.runCurrent()
    val values = checkNotNull(saved)
    assertThat(values.hosts?.keys?.toList()).isEqualTo(listOf("b", "a"))
    assertThat(values.dns.enable).isEqualTo(true)
    assertThat(values.httpPort).isEqualTo(7890)
  }

  @Test
  fun resetClearsInsteadOfWritingEditedState() = runTest {
    initial.complete(OverrideValues())
    val vm = CoreSettingsViewModel(repository, this) { _, _ -> error("Unexpected import") }
    vm.updateSniffTlsPorts(listOf("443"))
    assertThat(vm.configuration.value.sniffer.sniff.tls.ports).isEqualTo(listOf("443"))
    vm.resetOverride()
    vm.persist()
    vm.viewModelScope.cancel()
    testScheduler.runCurrent()
    assertThat(clears).isEqualTo(1)
    assertThat(saved).isNull()
  }

  @Test
  fun geoImportsCheckTheFinalExtension() {
    assertThat(ImportType.GeoSite.accepts("site.DAT")).isEqualTo(true)
    assertThat(ImportType.GeoIp.accepts("ip.mmdb.zip")).isEqualTo(false)
    assertThat(ImportType.ASN.accepts("geoip.metadb")).isEqualTo(false)
  }
}
