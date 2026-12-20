package com.github.kr328.clash.profile.vm

import com.github.kr328.clash.core.model.Provider as RemoteProvider
import com.github.kr328.clash.glue.remote.Broadcasts
import com.github.kr328.clash.glue.remote.Remote
import com.github.kr328.clash.glue.util.withCore
import com.github.kr328.clash.profile.model.Provider
import kotlinx.coroutines.flow.mapNotNull

internal class AndroidProviderRepository : ProviderRepository {
  override val profileLoaded =
    Remote.broadcasts.event.mapNotNull { if (it == Broadcasts.Event.ProfileLoaded) Unit else null }

  override suspend fun list() = withCore {
    queryProviders().sorted().map {
      Provider(
        it.name,
        Provider.Type.valueOf(it.type.name),
        Provider.VehicleType.valueOf(it.vehicleType.name),
        it.updatedAt,
      )
    }
  }

  override suspend fun update(provider: Provider) = withCore {
    updateProvider(RemoteProvider.Type.valueOf(provider.type.name), provider.name)
  }
}
