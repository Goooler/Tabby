package com.github.kr328.clash.profile.vm

import android.app.Application
import androidx.core.net.toUri
import com.github.kr328.clash.glue.remote.FilesClient
import com.github.kr328.clash.glue.util.fileName

internal class AndroidProfileFiles(application: Application) : ProfileFiles {
  private val client = FilesClient(application)

  override fun buildDocumentUri(id: String) = client.buildDocumentUri(id).toString()

  override suspend fun list(id: String) = client.list(id)

  override suspend fun renameDocument(id: String, name: String) {
    client.renameDocument(id, name)
  }

  override suspend fun deleteDocument(id: String) {
    client.deleteDocument(id)
  }

  override suspend fun importFile(parent: String, source: String, target: String?) {
    val uri = source.toUri()
    if (target == null) client.importDocument(parent, uri, uri.fileName ?: "File")
    else client.copyDocument(target, uri)
  }

  override suspend fun exportFile(destination: String, id: String) =
    client.copyDocument(destination.toUri(), id)
}
