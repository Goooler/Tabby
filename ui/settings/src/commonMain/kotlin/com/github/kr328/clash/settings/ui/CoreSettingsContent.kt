package com.github.kr328.clash.settings.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.AnnotatedString
import com.github.kr328.clash.common.Res as CommonRes
import com.github.kr328.clash.common.reset
import com.github.kr328.clash.settings.Res
import com.github.kr328.clash.settings.always
import com.github.kr328.clash.settings.concord_features
import com.github.kr328.clash.settings.dont_modify
import com.github.kr328.clash.settings.find_process_mode
import com.github.kr328.clash.settings.force_dns_mapping
import com.github.kr328.clash.settings.force_domain
import com.github.kr328.clash.settings.general
import com.github.kr328.clash.settings.geox_files
import com.github.kr328.clash.settings.import_asn_file
import com.github.kr328.clash.settings.import_country_file
import com.github.kr328.clash.settings.import_geoip_file
import com.github.kr328.clash.settings.import_geosite_file
import com.github.kr328.clash.settings.model.OverrideValues
import com.github.kr328.clash.settings.off
import com.github.kr328.clash.settings.override_destination
import com.github.kr328.clash.settings.parse_pure_ip
import com.github.kr328.clash.settings.press_to_import
import com.github.kr328.clash.settings.skip_domain
import com.github.kr328.clash.settings.skip_dst_address
import com.github.kr328.clash.settings.skip_src_address
import com.github.kr328.clash.settings.sniff_http_override_destination
import com.github.kr328.clash.settings.sniff_http_ports
import com.github.kr328.clash.settings.sniff_quic_override_destination
import com.github.kr328.clash.settings.sniff_quic_ports
import com.github.kr328.clash.settings.sniff_tls_override_destination
import com.github.kr328.clash.settings.sniff_tls_ports
import com.github.kr328.clash.settings.sniffer_setting
import com.github.kr328.clash.settings.strategy
import com.github.kr328.clash.settings.strict
import com.github.kr328.clash.settings.tcp_concurrent
import com.github.kr328.clash.settings.unified_delay
import com.github.kr328.clash.ui.component.TabbyScaffold
import com.github.kr328.clash.ui.icon.BaselineReplay
import com.github.kr328.clash.ui.icon.TabbyIcons
import me.zhanghai.compose.preference.ProvidePreferenceLocals
import me.zhanghai.compose.preference.listPreference
import me.zhanghai.compose.preference.preference
import me.zhanghai.compose.preference.preferenceCategory
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun CoreSettingsContent(
  configuration: OverrideValues,
  actions: CoreSettingsActions,
  snackbarHostState: SnackbarHostState,
  showResetConfirmDialog: Boolean,
  onShowResetConfirmDialogChange: (Boolean) -> Unit,
  onResetConfirmed: () -> Unit,
  onImportGeoIp: () -> Unit,
  onImportGeoSite: () -> Unit,
  onImportCountry: () -> Unit,
  onImportASN: () -> Unit,
  onOpenEditableTextList: (StringResource, List<String>?, (List<String>?) -> Unit) -> Unit,
  modifier: Modifier = Modifier,
) {
  val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
  TabbyScaffold(
    title = stringResource(Res.string.concord_features),
    modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    snackbarHostState = snackbarHostState,
    scrollBehavior = scrollBehavior,
    actions = {
      IconButton(onClick = { onShowResetConfirmDialogChange(true) }) {
        Icon(
          imageVector = TabbyIcons.BaselineReplay,
          contentDescription = stringResource(CommonRes.string.reset),
        )
      }
    },
  ) { innerPadding ->
    ProvidePreferenceLocals {
      LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = innerPadding) {
        basicPreferenceItems(configuration, actions)
        snifferPreferenceItems(configuration, actions, onOpenEditableTextList)
        geoFileItems(
          onImportGeoIp = onImportGeoIp,
          onImportGeoSite = onImportGeoSite,
          onImportCountry = onImportCountry,
          onImportASN = onImportASN,
        )
      }
    }

    if (showResetConfirmDialog) {
      ResetOverrideSettingsDialog(
        onConfirm = {
          onShowResetConfirmDialogChange(false)
          onResetConfirmed()
        },
        onDismiss = { onShowResetConfirmDialogChange(false) },
      )
    }
  }
}

private fun LazyListScope.basicPreferenceItems(
  configuration: OverrideValues,
  actions: CoreSettingsActions,
) {
  preferenceCategory(key = "cat_general", title = { Text(stringResource(Res.string.general)) })
  listPreference(
    key = "unifiedDelay",
    value = configuration.unifiedDelay,
    onValueChange = actions::updateUnifiedDelay,
    values = booleanOptions,
    title = { Text(stringResource(Res.string.unified_delay)) },
    summary = { Text(stringResource(configuration.unifiedDelay.textRes)) },
    valueToText = { AnnotatedString(stringResource(it.textRes)) },
  )
  listPreference(
    key = "tcpConcurrent",
    value = configuration.tcpConcurrent,
    onValueChange = actions::updateTcpConcurrent,
    values = booleanOptions,
    title = { Text(stringResource(Res.string.tcp_concurrent)) },
    summary = { Text(stringResource(configuration.tcpConcurrent.textRes)) },
    valueToText = { AnnotatedString(stringResource(it.textRes)) },
  )
  listPreference(
    key = "findProcessMode",
    value = configuration.findProcessMode,
    onValueChange = actions::updateFindProcessMode,
    values = OverrideValues.FindProcessMode.entries,
    title = { Text(stringResource(Res.string.find_process_mode)) },
    summary = { Text(stringResource(configuration.findProcessMode.textRes)) },
    valueToText = { AnnotatedString(stringResource(it.textRes)) },
  )
}

private fun LazyListScope.snifferPreferenceItems(
  configuration: OverrideValues,
  actions: CoreSettingsActions,
  onOpenEditableTextList: (StringResource, List<String>?, (List<String>?) -> Unit) -> Unit,
) {
  val enabled = configuration.sniffer.enable != false
  preferenceCategory(
    key = "cat_sniffer",
    title = { Text(stringResource(Res.string.sniffer_setting)) },
  )
  listPreference(
    key = "snifferEnable",
    value = configuration.sniffer.enable,
    onValueChange = actions::updateSnifferEnable,
    values = booleanOptions,
    title = { Text(stringResource(Res.string.strategy)) },
    summary = { Text(stringResource(configuration.sniffer.enable.textRes)) },
    valueToText = { AnnotatedString(stringResource(it.textRes)) },
  )
  preference(
    key = "sniffHttpPorts",
    title = { Text(stringResource(Res.string.sniff_http_ports)) },
    summary = { Text(configuration.sniffer.sniff.http.ports.listSummary(Res.string.dont_modify)) },
    enabled = enabled,
    onClick = {
      onOpenEditableTextList(
        Res.string.sniff_http_ports,
        configuration.sniffer.sniff.http.ports,
        actions::updateSniffHttpPorts,
      )
    },
  )
  listPreference(
    key = "sniffHttpOverrideDestination",
    value = configuration.sniffer.sniff.http.overrideDestination,
    onValueChange = actions::updateSniffHttpOverrideDestination,
    values = booleanOptions,
    enabled = enabled,
    title = { Text(stringResource(Res.string.sniff_http_override_destination)) },
    summary = {
      Text(stringResource(configuration.sniffer.sniff.http.overrideDestination.textRes))
    },
    valueToText = { AnnotatedString(stringResource(it.textRes)) },
  )
  preference(
    key = "sniffTlsPorts",
    title = { Text(stringResource(Res.string.sniff_tls_ports)) },
    summary = { Text(configuration.sniffer.sniff.tls.ports.listSummary(Res.string.dont_modify)) },
    enabled = enabled,
    onClick = {
      onOpenEditableTextList(
        Res.string.sniff_tls_ports,
        configuration.sniffer.sniff.tls.ports,
        actions::updateSniffTlsPorts,
      )
    },
  )
  listPreference(
    key = "sniffTlsOverrideDestination",
    value = configuration.sniffer.sniff.tls.overrideDestination,
    onValueChange = actions::updateSniffTlsOverrideDestination,
    values = booleanOptions,
    enabled = enabled,
    title = { Text(stringResource(Res.string.sniff_tls_override_destination)) },
    summary = {
      Text(stringResource(configuration.sniffer.sniff.tls.overrideDestination.textRes))
    },
    valueToText = { AnnotatedString(stringResource(it.textRes)) },
  )
  preference(
    key = "sniffQuicPorts",
    title = { Text(stringResource(Res.string.sniff_quic_ports)) },
    summary = { Text(configuration.sniffer.sniff.quic.ports.listSummary(Res.string.dont_modify)) },
    enabled = enabled,
    onClick = {
      onOpenEditableTextList(
        Res.string.sniff_quic_ports,
        configuration.sniffer.sniff.quic.ports,
        actions::updateSniffQuicPorts,
      )
    },
  )
  listPreference(
    key = "sniffQuicOverrideDestination",
    value = configuration.sniffer.sniff.quic.overrideDestination,
    onValueChange = actions::updateSniffQuicOverrideDestination,
    values = booleanOptions,
    enabled = enabled,
    title = { Text(stringResource(Res.string.sniff_quic_override_destination)) },
    summary = {
      Text(stringResource(configuration.sniffer.sniff.quic.overrideDestination.textRes))
    },
    valueToText = { AnnotatedString(stringResource(it.textRes)) },
  )
  listPreference(
    key = "forceDnsMapping",
    value = configuration.sniffer.forceDnsMapping,
    onValueChange = actions::updateForceDnsMapping,
    values = booleanOptions,
    enabled = enabled,
    title = { Text(stringResource(Res.string.force_dns_mapping)) },
    summary = { Text(stringResource(configuration.sniffer.forceDnsMapping.textRes)) },
    valueToText = { AnnotatedString(stringResource(it.textRes)) },
  )
  listPreference(
    key = "parsePureIp",
    value = configuration.sniffer.parsePureIp,
    onValueChange = actions::updateParsePureIp,
    values = booleanOptions,
    enabled = enabled,
    title = { Text(stringResource(Res.string.parse_pure_ip)) },
    summary = { Text(stringResource(configuration.sniffer.parsePureIp.textRes)) },
    valueToText = { AnnotatedString(stringResource(it.textRes)) },
  )
  listPreference(
    key = "overrideDestination",
    value = configuration.sniffer.overrideDestination,
    onValueChange = actions::updateOverrideDestination,
    values = booleanOptions,
    enabled = enabled,
    title = { Text(stringResource(Res.string.override_destination)) },
    summary = { Text(stringResource(configuration.sniffer.overrideDestination.textRes)) },
    valueToText = { AnnotatedString(stringResource(it.textRes)) },
  )
  preference(
    key = "forceDomain",
    title = { Text(stringResource(Res.string.force_domain)) },
    summary = { Text(configuration.sniffer.forceDomain.listSummary(Res.string.dont_modify)) },
    enabled = enabled,
    onClick = {
      onOpenEditableTextList(
        Res.string.force_domain,
        configuration.sniffer.forceDomain,
        actions::updateForceDomain,
      )
    },
  )
  preference(
    key = "skipDomain",
    title = { Text(stringResource(Res.string.skip_domain)) },
    summary = { Text(configuration.sniffer.skipDomain.listSummary(Res.string.dont_modify)) },
    enabled = enabled,
    onClick = {
      onOpenEditableTextList(
        Res.string.skip_domain,
        configuration.sniffer.skipDomain,
        actions::updateSkipDomain,
      )
    },
  )
  preference(
    key = "skipSrcAddress",
    title = { Text(stringResource(Res.string.skip_src_address)) },
    summary = { Text(configuration.sniffer.skipSrcAddress.listSummary(Res.string.dont_modify)) },
    enabled = enabled,
    onClick = {
      onOpenEditableTextList(
        Res.string.skip_src_address,
        configuration.sniffer.skipSrcAddress,
        actions::updateSkipSrcAddress,
      )
    },
  )
  preference(
    key = "skipDstAddress",
    title = { Text(stringResource(Res.string.skip_dst_address)) },
    summary = { Text(configuration.sniffer.skipDstAddress.listSummary(Res.string.dont_modify)) },
    enabled = enabled,
    onClick = {
      onOpenEditableTextList(
        Res.string.skip_dst_address,
        configuration.sniffer.skipDstAddress,
        actions::updateSkipDstAddress,
      )
    },
  )
}

private fun LazyListScope.geoFileItems(
  onImportGeoIp: () -> Unit,
  onImportGeoSite: () -> Unit,
  onImportCountry: () -> Unit,
  onImportASN: () -> Unit,
) {
  preferenceCategory(key = "cat_geox", title = { Text(stringResource(Res.string.geox_files)) })
  preference(
    key = "importGeoIp",
    title = { Text(stringResource(Res.string.import_geoip_file)) },
    summary = { Text(stringResource(Res.string.press_to_import)) },
    onClick = onImportGeoIp,
  )
  preference(
    key = "importGeoSite",
    title = { Text(stringResource(Res.string.import_geosite_file)) },
    summary = { Text(stringResource(Res.string.press_to_import)) },
    onClick = onImportGeoSite,
  )
  preference(
    key = "importCountry",
    title = { Text(stringResource(Res.string.import_country_file)) },
    summary = { Text(stringResource(Res.string.press_to_import)) },
    onClick = onImportCountry,
  )
  preference(
    key = "importASN",
    title = { Text(stringResource(Res.string.import_asn_file)) },
    summary = { Text(stringResource(Res.string.press_to_import)) },
    onClick = onImportASN,
  )
}

private val OverrideValues.FindProcessMode?.textRes: StringResource
  get() =
    when (this) {
      Off -> Res.string.off
      Strict -> Res.string.strict
      Always -> Res.string.always
      null -> Res.string.dont_modify
    }

internal interface CoreSettingsActions {
  fun updateUnifiedDelay(value: Boolean?) = Unit

  fun updateTcpConcurrent(value: Boolean?) = Unit

  fun updateFindProcessMode(value: OverrideValues.FindProcessMode?) = Unit

  fun updateSnifferEnable(value: Boolean?) = Unit

  fun updateSniffHttpPorts(value: List<String>?) = Unit

  fun updateSniffHttpOverrideDestination(value: Boolean?) = Unit

  fun updateSniffTlsPorts(value: List<String>?) = Unit

  fun updateSniffTlsOverrideDestination(value: Boolean?) = Unit

  fun updateSniffQuicPorts(value: List<String>?) = Unit

  fun updateSniffQuicOverrideDestination(value: Boolean?) = Unit

  fun updateForceDnsMapping(value: Boolean?) = Unit

  fun updateParsePureIp(value: Boolean?) = Unit

  fun updateOverrideDestination(value: Boolean?) = Unit

  fun updateForceDomain(value: List<String>?) = Unit

  fun updateSkipDomain(value: List<String>?) = Unit

  fun updateSkipSrcAddress(value: List<String>?) = Unit

  fun updateSkipDstAddress(value: List<String>?) = Unit
}
