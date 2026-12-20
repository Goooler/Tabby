package com.github.kr328.clash.app

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import com.github.kr328.clash.core.model.Profile
import com.github.kr328.clash.glue.remote.Remote
import com.github.kr328.clash.glue.util.withProfile
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

class ProfileIpcTest {
  @Test
  fun querySharedProfileAcrossProcesses() = runBlocking {
    Remote.service.bind()
    try {
      withTimeout(30.seconds) {
        withProfile {
          val uuid = create(Profile.Type.Url, "Fixture", "https://example.com/profile")
          try {
            val profile = checkNotNull(queryByUUID(uuid))
            assertThat(profile.uuid).isEqualTo(uuid)
            assertThat(profile.type).isEqualTo(Profile.Type.Url)
            assertThat(profile.source).isEqualTo("https://example.com/profile")
            assertThat(queryAll().single { it.uuid == uuid }).isEqualTo(profile)
            assertThat(queryActive()?.uuid).isNotEqualTo(uuid)
          } finally {
            release(uuid)
          }
          assertThat(queryByUUID(uuid)).isNull()
        }
      }
    } finally {
      Remote.service.unbind()
    }
  }
}
