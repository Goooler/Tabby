package com.github.kr328.clash.core.model

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
internal annotation class Parcelize

internal expect interface Parcelable
