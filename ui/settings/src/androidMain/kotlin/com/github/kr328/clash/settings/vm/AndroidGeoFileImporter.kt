package com.github.kr328.clash.settings.vm

import android.app.Application
import android.provider.OpenableColumns
import androidx.core.net.toUri
import co.touchlab.kermit.Logger
import com.github.kr328.clash.glue.util.coreDir
import com.github.kr328.clash.settings.vm.CoreSettingsViewModel.ImportResult
import com.github.kr328.clash.settings.vm.CoreSettingsViewModel.ImportType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class AndroidGeoFileImporter(private val application: Application) : GeoFileImporter {
  override suspend fun importFile(source: String, type: ImportType): ImportResult =
    withContext(Dispatchers.IO) {
      try {
        val uri = source.toUri()
        val resolver = application.contentResolver
        val name =
          resolver.query(uri, null, null, null, null)?.use {
            if (!it.moveToFirst()) return@withContext ImportResult.Failed
            val index = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index < 0) "" else it.getString(index).orEmpty()
          } ?: return@withContext ImportResult.Failed
        if (!type.accepts(name))
          return@withContext ImportResult.UnsupportedFormat(type.extensions.joinToString("/"))
        val output = application.coreDir.resolve(type.filename)
        output.parentFile?.mkdirs()
        val input = resolver.openInputStream(uri) ?: return@withContext ImportResult.Failed
        input.use { sourceStream -> output.outputStream().use { sourceStream.copyTo(it) } }
        ImportResult.Success(name)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Logger.e("Import geo database failed: ${e.message}", e)
        ImportResult.Failed
      }
    }
}
