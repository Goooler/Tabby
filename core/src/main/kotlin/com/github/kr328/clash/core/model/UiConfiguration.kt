package com.github.kr328.clash.core.model

import android.os.Parcel
import android.os.Parcelable
import com.github.kr328.clash.core.util.createListFromParcelSlice
import com.github.kr328.clash.core.util.writeToParcelSlice
import kotlinx.parcelize.Parceler
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.TypeParceler
import kotlinx.parcelize.parcelableCreator
import kotlinx.serialization.Serializable

@Parcelize
@Serializable
@TypeParceler<List<ProfileWarning>, WarningListParceler>
data class UiConfiguration(
  val warnings: List<ProfileWarning> = emptyList(),
  val ignoredSettings: List<String> = emptyList(),
) : Parcelable {
  val hasWarnings: Boolean
    get() = warnings.isNotEmpty() || ignoredSettings.isNotEmpty()
}

@Parcelize
@Serializable
data class ProfileWarning(
  val level: String,
  val code: String? = null,
  val path: String,
  val message: String,
  val key: String? = null,
  val subject: Subject? = null,
) : Parcelable {
  @Parcelize @Serializable data class Subject(val kind: String, val name: String) : Parcelable

  val quarantined: Boolean
    get() = code == "proxy_quarantined"
}

private object WarningListParceler : Parceler<List<ProfileWarning>> {
  override fun create(parcel: Parcel) =
    parcelableCreator<ProfileWarning>().createListFromParcelSlice(parcel, flags = 0, chunk = 25)

  override fun List<ProfileWarning>.write(parcel: Parcel, flags: Int) =
    writeToParcelSlice(parcel, flags)
}
