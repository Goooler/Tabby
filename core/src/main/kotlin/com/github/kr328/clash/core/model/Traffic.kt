package com.github.kr328.clash.core.model

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize data class Traffic(val upload: Long, val download: Long = 0) : Parcelable

data class TrafficSnapshot(val now: Traffic = Traffic(0), val total: Traffic = Traffic(0))
