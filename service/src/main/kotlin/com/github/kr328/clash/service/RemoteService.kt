package com.github.kr328.clash.service

import android.content.Intent
import android.os.IBinder
import com.github.kr328.clash.service.remote.ICoreManager
import com.github.kr328.clash.service.remote.IProfileManager
import com.github.kr328.clash.service.remote.IRemoteService
import com.github.kr328.clash.service.remote.wrap
import com.github.kr328.clash.service.util.cancelAndJoinBlocking

class RemoteService : BaseService(), IRemoteService {
  private val binder = this.wrap()

  private var core: CoreManager? = null
  private var profile: ProfileManager? = null
  private var coreBinder: ICoreManager? = null
  private var profileBinder: IProfileManager? = null

  override fun onCreate() {
    super.onCreate()

    core = CoreManager(this)
    profile = ProfileManager(this)
    coreBinder = core?.wrap() as ICoreManager?
    profileBinder = profile?.wrap() as IProfileManager?
  }

  override fun onDestroy() {
    super.onDestroy()

    core?.cancelAndJoinBlocking()
    profile?.cancelAndJoinBlocking()
  }

  override fun onBind(intent: Intent?): IBinder {
    return binder
  }

  override fun core(): ICoreManager {
    return coreBinder!!
  }

  override fun profile(): IProfileManager {
    return profileBinder!!
  }
}
