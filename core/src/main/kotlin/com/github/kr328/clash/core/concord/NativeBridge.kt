package com.github.kr328.clash.core.concord

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.util.LruCache
import androidx.annotation.Keep
import androidx.core.content.ContextCompat
import com.github.kr328.clash.core.util.parseInetSocketAddress
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

@Keep
internal object NativeBridge {
  init {
    System.loadLibrary("concord_jni")
    check(start()) { "Cannot start Concord" }
  }

  private external fun start(): Boolean

  external fun open(receiver: NativeReceiver): Long

  external fun send(session: Long, message: ByteArray): Boolean

  external fun close(session: Long)

  external fun setHost(host: PlatformHost?): Boolean

  external fun adoptFd(fd: Int): Long
}

@Keep
internal class NativeReceiver {
  // Request permits and stream credits apply backpressure upstream. Returning false here
  // permanently closes the session, even when the consumer is only briefly descheduled.
  val frames = Channel<ByteArray>(Channel.UNLIMITED)

  fun deliver(message: ByteArray): Boolean = frames.trySend(message).isSuccess

  fun closed() {
    frames.close()
  }
}

internal class NativeTransport : ConcordTransport {
  private val receiver = NativeReceiver()
  private val session = NativeBridge.open(receiver).also { check(it != 0L) }
  override val frames = receiver.frames.receiveAsFlow()

  override fun send(message: ByteArray) = NativeBridge.send(session, message)

  override fun close() {
    NativeBridge.close(session)
    receiver.frames.cancel()
  }
}

@Keep
internal class PlatformHost(private val vpn: VpnService) {
  private val connectivity = vpn.getSystemService(ConnectivityManager::class.java)

  fun protect(fd: Int): Boolean = vpn.protect(fd)

  fun resolveUid(protocol: Int, source: String, target: String): Int {
    if (Build.VERSION.SDK_INT < 29) return -1
    return connectivity?.getConnectionOwnerUid(
      protocol,
      parseInetSocketAddress(source),
      parseInetSocketAddress(target),
    ) ?: -1
  }

  private val packages =
    object : LruCache<Int, ByteArray>(512) {
      override fun create(key: Int): ByteArray? =
        vpn.packageManager.getPackagesForUid(key)?.firstOrNull()?.encodeToByteArray()
    }

  private val changes =
    object : BroadcastReceiver() {
      override fun onReceive(context: Context, intent: Intent) {
        packages.remove(intent.getIntExtra(Intent.EXTRA_UID, -1))
      }
    }

  init {
    val filter =
      IntentFilter().apply {
        addAction(Intent.ACTION_PACKAGE_ADDED)
        addAction(Intent.ACTION_PACKAGE_REMOVED)
        addDataScheme("package")
      }
    ContextCompat.registerReceiver(vpn, changes, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
  }

  fun resolvePackage(uid: Int): ByteArray? = packages.get(uid)

  fun close() = vpn.unregisterReceiver(changes)
}
