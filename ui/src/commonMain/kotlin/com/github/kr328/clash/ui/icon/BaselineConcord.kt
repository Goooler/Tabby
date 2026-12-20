package com.github.kr328.clash.ui.icon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

@Suppress("UnusedReceiverParameter")
val TabbyIcons.BaselineConcord: ImageVector
  get() {
    if (_BaselineConcord != null) {
      return _BaselineConcord!!
    }
    _BaselineConcord =
      ImageVector.Builder(
          name = "BaselineConcord",
          defaultWidth = 24.dp,
          defaultHeight = 24.dp,
          viewportWidth = 168f,
          viewportHeight = 168f,
        )
        .apply {
          path(fill = SolidColor(Color.White), pathFillType = PathFillType.EvenOdd) {
            moveTo(152f, 41f)
            lineToRelative(-18f, 16f)
            quadToRelative(-4f, 4f, -8f, 0f)
            curveToRelative(-11f, -10f, -19f, -15f, -31f, -15f)
            curveToRelative(-21f, 0f, -43f, 17f, -57f, 39f)
            quadToRelative(-2f, 3f, 0f, 6f)
            curveToRelative(14f, 22f, 36f, 39f, 57f, 39f)
            curveToRelative(12f, 0f, 20f, -5f, 31f, -15f)
            quadToRelative(4f, -4f, 8f, 0f)
            lineToRelative(18f, 16f)
            curveToRelative(-17f, 20f, -36f, 29f, -66f, 29f)
            curveToRelative(-43f, 0f, -81f, -34f, -67f, -72f)
            curveToRelative(-14f, -38f, 24f, -72f, 67f, -72f)
            curveToRelative(30f, 0f, 49f, 9f, 66f, 29f)
            close()
            moveTo(27f, 72f)
            quadToRelative(25f, -36f, 61f, -47f)
            curveToRelative(-33f, -1f, -60f, 19f, -61f, 47f)
            close()
            moveTo(27f, 96f)
            curveToRelative(1f, 28f, 28f, 48f, 61f, 47f)
            quadToRelative(-36f, -11f, -61f, -47f)
            close()
          }
        }
        .build()

    return _BaselineConcord!!
  }

@Suppress("ObjectPropertyName") private var _BaselineConcord: ImageVector? = null
