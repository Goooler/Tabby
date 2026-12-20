package com.github.kr328.clash.profile.vm

import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.isEqualTo
import com.github.kr328.clash.common.util.ValidatorAutoUpdateInterval
import com.github.kr328.clash.profile.model.Profile
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.uuid.Uuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileTest {
  private val profile =
    Profile(
      Uuid.random(),
      "Original",
      Profile.Type.Url,
      "https://example.com",
      true,
      0,
      0,
      0,
      0,
      0,
      0,
      true,
      false,
    )
  private val pendingPatch = CompletableDeferred<Unit>()
  private val updates = mutableListOf<Uuid>()
  private val repository =
    object : ProfileRepository {
      override val events = emptyFlow<ProfileEvent>()

      override suspend fun list() =
        listOf(
          profile,
          profile.copy(type = Profile.Type.File),
          profile.copy(imported = false),
          profile.copy(encrypted = true),
        )

      override suspend fun get(uuid: Uuid) = profile

      override suspend fun update(uuid: Uuid) {
        updates += uuid
      }

      override suspend fun patch(profile: Profile) {
        pendingPatch.await()
      }

      override suspend fun activate(uuid: Uuid) = error("Unexpected activation")

      override suspend fun duplicate(uuid: Uuid): Uuid = error("Unexpected duplicate")

      override suspend fun delete(uuid: Uuid) = error("Unexpected delete")

      override suspend fun release(uuid: Uuid) = Unit

      override suspend fun commit(profile: Profile, onProgress: suspend (FetchProgress) -> Unit) =
        error("Unexpected commit")

      override suspend fun create(type: Profile.Type, name: String, source: String): Uuid =
        error("Unexpected creation")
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
  fun onlyImportedUnencryptedSubscriptionsRefresh() = runTest {
    val vm = ProfilesViewModel(repository)
    vm.onUpdateAll()
    vm.onUpdate(profile.copy(encrypted = true))
    assertThat(updates).isEqualTo(listOf(profile.uuid))
    assertThat(vm.uiState.value.allUpdating).isEqualTo(false)
    vm.viewModelScope.cancel()
  }

  @Test
  fun editsMadeDuringAutosaveRemainDirty() = runTest {
    val vm = PropertiesViewModel(repository, backgroundScope)
    vm.init(profile.uuid)
    vm.onNameChanged("First")
    vm.persist()
    vm.onNameChanged("Second")
    pendingPatch.complete(Unit)
    assertThat(vm.uiState.value.hasUnsavedChanges).isEqualTo(true)
    vm.onNameChanged("First")
    assertThat(vm.uiState.value.hasUnsavedChanges).isEqualTo(false)
    vm.viewModelScope.cancel()
  }

  @Test
  fun intervalCanBeClearedOrSetToAtLeastFifteenMinutes() {
    assertThat(listOf("", "14", "15", "bad").map(ValidatorAutoUpdateInterval))
      .isEqualTo(listOf(true, false, true, false))
  }
}
