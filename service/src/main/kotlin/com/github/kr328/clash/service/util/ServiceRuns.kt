package com.github.kr328.clash.service.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Main-thread owner of the single embedded core shared by both foreground services. */
internal class ServiceRuns(private val scope: CoroutineScope) {
  interface Owner {
    fun started()

    suspend fun run(revoke: () -> Unit): String?

    fun stopping()

    fun stopped(reason: String?)

    fun release(startId: Int)
  }

  // Object identity distinguishes two runs even when Android reuses the same Service.
  private class Run(val owner: Owner, var startId: Int) {
    lateinit var job: Job
  }

  private val core = Mutex()
  private var current: Run? = null

  fun start(owner: Owner, startId: Int) {
    val old = current
    if (old != null && old.owner === owner && old.job.isActive) {
      old.startId = startId
      return
    }

    val run = Run(owner, startId)
    current = run
    if (old != null) {
      old.job.cancel()
      if (old.owner !== owner) old.owner.release(old.startId)
    }
    owner.started()
    // Enter the finally block's scope even if stopped before acquiring the core.
    run.job =
      scope.launch(start = CoroutineStart.UNDISPATCHED) {
        var reason: String? = null
        try {
          core.withLock { reason = owner.run { revoke(run) } }
        } finally {
          if (current === run) {
            current = null
            owner.stopped(reason)
            owner.release(run.startId)
          }
        }
      }
  }

  // A delayed sticky restart must not replace a newer command or undo a stop
  // that arrived while the previous process was shutting down.
  fun restore(owner: Owner, startId: Int, requested: Boolean): Boolean {
    val run = current
    if (run != null && run.owner === owner) {
      run.startId = startId
      return run.job.isActive
    }
    if (run != null || !requested) {
      owner.release(startId)
      return false
    }
    start(owner, startId)
    return true
  }

  fun stop(owner: Owner, startId: Int) {
    val run = current
    (run?.owner ?: owner).stopping()
    if (run != null && run.owner === owner) run.startId = startId else owner.release(startId)
    run?.job?.cancel()
  }

  // The VPN binding can outlive its run, and Android may revoke it on a Binder thread.
  private fun revoke(run: Run) {
    scope.launch {
      if (current === run) stop(run.owner, run.startId)
    }
  }

  fun destroy(owner: Owner) {
    val run = current ?: return
    if (run.owner !== owner) return
    current = null
    run.job.cancel()
    owner.stopped(null)
  }
}
