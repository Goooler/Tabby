package com.github.kr328.clash.core.util

import com.github.kr328.clash.core.model.Traffic
import me.saket.bytesize.binaryBytes

fun Traffic.trafficUpload(): String = upload.binaryBytes.toString()

fun Traffic.trafficDownload(): String = download.binaryBytes.toString()

fun Traffic.trafficTotal(): String = (upload + download).binaryBytes.toString()
