package com.github.kr328.clash.settings.vm

import androidx.lifecycle.viewModelScope
import com.github.kr328.clash.settings.model.OverrideValues
import com.github.kr328.clash.settings.ui.CoreSettingsActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun interface GeoFileImporter {
  suspend fun importFile(
    source: String,
    type: CoreSettingsViewModel.ImportType,
  ): CoreSettingsViewModel.ImportResult
}

internal class CoreSettingsViewModel(
  repository: OverrideRepository,
  scope: CoroutineScope,
  private val importer: GeoFileImporter,
) : OverrideEditor(repository, scope), CoreSettingsActions {
  val importResult: StateFlow<ImportResult>
    field = MutableStateFlow<ImportResult>(ImportResult.Idle)

  fun importGeoFile(source: String, type: ImportType) {
    viewModelScope.launch {
      importResult.value = ImportResult.InProgress
      importResult.value = importer.importFile(source, type)
    }
  }

  override fun updateUnifiedDelay(value: Boolean?) = values.update {
    it.copy(unifiedDelay = value)
  }

  override fun updateTcpConcurrent(value: Boolean?) = values.update {
    it.copy(tcpConcurrent = value)
  }

  override fun updateFindProcessMode(value: OverrideValues.FindProcessMode?) = values.update {
    it.copy(findProcessMode = value)
  }

  override fun updateSnifferEnable(value: Boolean?) = values.update {
    it.copy(sniffer = it.sniffer.copy(enable = value))
  }

  override fun updateSniffHttpPorts(value: List<String>?) = values.update {
    it.copy(
      sniffer =
        it.sniffer.copy(
          sniff = it.sniffer.sniff.copy(http = it.sniffer.sniff.http.copy(ports = value)),
        ),
    )
  }

  override fun updateSniffHttpOverrideDestination(value: Boolean?) = values.update {
    it.copy(
      sniffer =
        it.sniffer.copy(
          sniff =
            it.sniffer.sniff.copy(http = it.sniffer.sniff.http.copy(overrideDestination = value)),
        ),
    )
  }

  override fun updateSniffTlsPorts(value: List<String>?) = values.update {
    it.copy(
      sniffer =
        it.sniffer.copy(
          sniff = it.sniffer.sniff.copy(tls = it.sniffer.sniff.tls.copy(ports = value)),
        ),
    )
  }

  override fun updateSniffTlsOverrideDestination(value: Boolean?) = values.update {
    it.copy(
      sniffer =
        it.sniffer.copy(
          sniff =
            it.sniffer.sniff.copy(tls = it.sniffer.sniff.tls.copy(overrideDestination = value)),
        ),
    )
  }

  override fun updateSniffQuicPorts(value: List<String>?) = values.update {
    it.copy(
      sniffer =
        it.sniffer.copy(
          sniff = it.sniffer.sniff.copy(quic = it.sniffer.sniff.quic.copy(ports = value)),
        ),
    )
  }

  override fun updateSniffQuicOverrideDestination(value: Boolean?) = values.update {
    it.copy(
      sniffer =
        it.sniffer.copy(
          sniff =
            it.sniffer.sniff.copy(quic = it.sniffer.sniff.quic.copy(overrideDestination = value)),
        ),
    )
  }

  override fun updateForceDnsMapping(value: Boolean?) = values.update {
    it.copy(sniffer = it.sniffer.copy(forceDnsMapping = value))
  }

  override fun updateParsePureIp(value: Boolean?) = values.update {
    it.copy(sniffer = it.sniffer.copy(parsePureIp = value))
  }

  override fun updateOverrideDestination(value: Boolean?) = values.update {
    it.copy(sniffer = it.sniffer.copy(overrideDestination = value))
  }

  override fun updateForceDomain(value: List<String>?) = values.update {
    it.copy(sniffer = it.sniffer.copy(forceDomain = value))
  }

  override fun updateSkipDomain(value: List<String>?) = values.update {
    it.copy(sniffer = it.sniffer.copy(skipDomain = value))
  }

  override fun updateSkipSrcAddress(value: List<String>?) = values.update {
    it.copy(sniffer = it.sniffer.copy(skipSrcAddress = value))
  }

  override fun updateSkipDstAddress(value: List<String>?) = values.update {
    it.copy(sniffer = it.sniffer.copy(skipDstAddress = value))
  }

  enum class ImportType(val filename: String, val extensions: List<String>) {
    GeoIp("geoip.metadb", listOf(".metadb", ".db", ".mmdb")),
    GeoSite("geosite.dat", listOf(".dat")),
    Country("Country.mmdb", listOf(".mmdb")),
    ASN("ASN.mmdb", listOf(".mmdb"));

    fun accepts(name: String) = extensions.any { name.endsWith(it, ignoreCase = true) }
  }

  sealed interface ImportResult {
    data object Idle : ImportResult

    data object InProgress : ImportResult

    data class Success(val displayName: String) : ImportResult

    data class UnsupportedFormat(val summary: String) : ImportResult

    data object Failed : ImportResult
  }
}
