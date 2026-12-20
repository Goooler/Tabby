package com.github.kr328.clash.core.model

import android.os.Parcel
import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.Uuid
import kotlinx.parcelize.parcelableCreator
import org.junit.Test

class ProfileParcelTest {
  @Test
  fun sharedProfileRoundTripsThroughAndroidParcel() {
    val original =
      Profile(
        uuid = Uuid.random(),
        name = "Fixture",
        type = Profile.Type.Url,
        source = "https://example.com/profile",
        active = false,
        interval = 15.minutes.inWholeMilliseconds,
        upload = 1,
        download = 2,
        total = 5_000_000_000,
        expire = 1_800_000_000,
        updatedAt = 1_700_000_000_000,
        imported = true,
        pending = false,
        encrypted = true,
      )
    val parcel = Parcel.obtain()
    try {
      original.writeToParcel(parcel, 0)
      parcel.setDataPosition(0)
      assertThat(parcelableCreator<Profile>().createFromParcel(parcel)).isEqualTo(original)
      assertThat(parcel.dataAvail()).isEqualTo(0)
    } finally {
      parcel.recycle()
    }
  }
}
