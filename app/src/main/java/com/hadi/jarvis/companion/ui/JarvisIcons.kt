package com.hadi.jarvis.companion.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Clean Material-Symbols-style 24dp vector icons (zero emoji icons, zero extra icon-pack bloat).
 */
object JarvisIcons {
    private fun strokeIcon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()
    }

    private fun ImageVector.Builder.stroke(pathData: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) {
        path(
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.85f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = pathData,
        )
    }

    private fun ImageVector.Builder.filled(pathData: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) {
        path(fill = SolidColor(Color.White), pathBuilder = pathData)
    }

    val Home: ImageVector by lazy {
        strokeIcon("JarvisHome") {
            stroke {
                moveTo(3f, 11f)
                lineTo(12f, 3.5f)
                lineTo(21f, 11f)
                moveTo(5.5f, 9.5f)
                verticalLineTo(20f)
                horizontalLineTo(9.5f)
                verticalLineTo(14.5f)
                horizontalLineTo(14.5f)
                verticalLineTo(20f)
                horizontalLineTo(18.5f)
                verticalLineTo(9.5f)
            }
        }
    }

    val Console: ImageVector by lazy {
        strokeIcon("JarvisConsole") {
            stroke {
                moveTo(4f, 6.5f)
                curveTo(4f, 5.1f, 5.1f, 4f, 6.5f, 4f)
                horizontalLineTo(17.5f)
                curveTo(18.9f, 4f, 20f, 5.1f, 20f, 6.5f)
                verticalLineTo(14.5f)
                curveTo(20f, 15.9f, 18.9f, 17f, 17.5f, 17f)
                horizontalLineTo(9f)
                lineTo(4.5f, 20.5f)
                verticalLineTo(17f)
                curveTo(4.2f, 16.4f, 4f, 15.5f, 4f, 14.5f)
                close()
                moveTo(8f, 9f)
                lineTo(10.5f, 11f)
                lineTo(8f, 13f)
                moveTo(12.5f, 13f)
                horizontalLineTo(16f)
            }
        }
    }

    val Features: ImageVector by lazy {
        strokeIcon("JarvisFeatures") {
            stroke {
                moveTo(4f, 4f); horizontalLineTo(10f); verticalLineTo(10f); horizontalLineTo(4f); close()
                moveTo(14f, 4f); horizontalLineTo(20f); verticalLineTo(10f); horizontalLineTo(14f); close()
                moveTo(4f, 14f); horizontalLineTo(10f); verticalLineTo(20f); horizontalLineTo(4f); close()
                moveTo(14f, 14f); horizontalLineTo(20f); verticalLineTo(20f); horizontalLineTo(14f); close()
            }
        }
    }

    val Models: ImageVector by lazy {
        strokeIcon("JarvisModels") {
            stroke {
                moveTo(12f, 3f)
                lineTo(20f, 7.5f)
                verticalLineTo(16.5f)
                lineTo(12f, 21f)
                lineTo(4f, 16.5f)
                verticalLineTo(7.5f)
                close()
                moveTo(12f, 12f)
                lineTo(20f, 7.5f)
                moveTo(12f, 12f)
                lineTo(4f, 7.5f)
                moveTo(12f, 12f)
                verticalLineTo(21f)
            }
        }
    }

    val Settings: ImageVector by lazy {
        strokeIcon("JarvisSettings") {
            stroke {
                moveTo(12f, 15.2f)
                curveTo(13.77f, 15.2f, 15.2f, 13.77f, 15.2f, 12f)
                curveTo(15.2f, 10.23f, 13.77f, 8.8f, 12f, 8.8f)
                curveTo(10.23f, 8.8f, 8.8f, 10.23f, 8.8f, 12f)
                curveTo(8.8f, 13.77f, 10.23f, 15.2f, 12f, 15.2f)
                close()
                moveTo(12f, 3f); verticalLineTo(5.2f)
                moveTo(12f, 18.8f); verticalLineTo(21f)
                moveTo(3f, 12f); horizontalLineTo(5.2f)
                moveTo(18.8f, 12f); horizontalLineTo(21f)
                moveTo(5.6f, 5.6f); lineTo(7.2f, 7.2f)
                moveTo(16.8f, 16.8f); lineTo(18.4f, 18.4f)
                moveTo(18.4f, 5.6f); lineTo(16.8f, 7.2f)
                moveTo(7.2f, 16.8f); lineTo(5.6f, 18.4f)
            }
        }
    }

    val Mic: ImageVector by lazy {
        strokeIcon("JarvisMic") {
            stroke {
                moveTo(12f, 3f)
                curveTo(10.34f, 3f, 9f, 4.34f, 9f, 6f)
                verticalLineTo(11f)
                curveTo(9f, 12.66f, 10.34f, 14f, 12f, 14f)
                curveTo(13.66f, 14f, 15f, 12.66f, 15f, 11f)
                verticalLineTo(6f)
                curveTo(15f, 4.34f, 13.66f, 3f, 12f, 3f)
                close()
                moveTo(5.5f, 10.5f)
                curveTo(5.5f, 14.09f, 8.41f, 17f, 12f, 17f)
                curveTo(15.59f, 17f, 18.5f, 14.09f, 18.5f, 10.5f)
                moveTo(12f, 17f); verticalLineTo(21f)
                moveTo(8.5f, 21f); horizontalLineTo(15.5f)
            }
        }
    }

    val Stop: ImageVector by lazy {
        strokeIcon("JarvisStop") {
            filled {
                moveTo(6.5f, 6.5f)
                horizontalLineTo(17.5f)
                verticalLineTo(17.5f)
                horizontalLineTo(6.5f)
                close()
            }
        }
    }

    val Send: ImageVector by lazy {
        strokeIcon("JarvisSend") {
            stroke {
                moveTo(21f, 3f)
                lineTo(10f, 14f)
                moveTo(21f, 3f)
                lineTo(14.5f, 21f)
                lineTo(10f, 14f)
                lineTo(3f, 9.5f)
                close()
            }
        }
    }

    val Prayer: ImageVector by lazy {
        strokeIcon("JarvisPrayer") {
            stroke {
                moveTo(18.5f, 14.5f)
                curveTo(16.9f, 15.6f, 14.9f, 16f, 12.8f, 15.4f)
                curveTo(9.4f, 14.4f, 7.6f, 10.8f, 8.6f, 7.4f)
                curveTo(9.1f, 5.7f, 10.2f, 4.4f, 11.7f, 3.6f)
                curveTo(7.4f, 3.7f, 4f, 7.2f, 4f, 11.5f)
                curveTo(4f, 15.9f, 7.6f, 19.5f, 12f, 19.5f)
                curveTo(15.1f, 19.5f, 17.8f, 17.7f, 19f, 15f)
                close()
                moveTo(17f, 5.5f); lineTo(17.7f, 7.3f); lineTo(19.5f, 8f); lineTo(17.7f, 8.7f); lineTo(17f, 10.5f); lineTo(16.3f, 8.7f); lineTo(14.5f, 8f); lineTo(16.3f, 7.3f); close()
            }
        }
    }

    val Focus: ImageVector by lazy {
        strokeIcon("JarvisFocus") {
            stroke {
                moveTo(12f, 21f)
                curveTo(16.97f, 21f, 21f, 16.97f, 21f, 12f)
                curveTo(21f, 7.03f, 16.97f, 3f, 12f, 3f)
                curveTo(7.03f, 3f, 3f, 7.03f, 3f, 12f)
                curveTo(3f, 16.97f, 7.03f, 21f, 12f, 21f)
                close()
                moveTo(12f, 16.5f)
                curveTo(14.49f, 16.5f, 16.5f, 14.49f, 16.5f, 12f)
                curveTo(16.5f, 9.51f, 14.49f, 7.5f, 12f, 7.5f)
                curveTo(9.51f, 7.5f, 7.5f, 9.51f, 7.5f, 12f)
                curveTo(7.5f, 14.49f, 9.51f, 16.5f, 12f, 16.5f)
                close()
                moveTo(12f, 12f); lineTo(12f, 12.1f)
            }
        }
    }

    val Organizer: ImageVector by lazy {
        strokeIcon("JarvisOrganizer") {
            stroke {
                moveTo(3f, 7f)
                curveTo(3f, 5.9f, 3.9f, 5f, 5f, 5f)
                horizontalLineTo(9.5f)
                lineTo(11.5f, 7.5f)
                horizontalLineTo(19f)
                curveTo(20.1f, 7.5f, 21f, 8.4f, 21f, 9.5f)
                verticalLineTo(17.5f)
                curveTo(21f, 18.6f, 20.1f, 19.5f, 19f, 19.5f)
                horizontalLineTo(5f)
                curveTo(3.9f, 19.5f, 3f, 18.6f, 3f, 17.5f)
                close()
            }
        }
    }

    val Bell: ImageVector by lazy {
        strokeIcon("JarvisBell") {
            stroke {
                moveTo(18f, 16f)
                verticalLineTo(11f)
                curveTo(18f, 7.7f, 15.3f, 5f, 12f, 5f)
                curveTo(8.7f, 5f, 6f, 7.7f, 6f, 11f)
                verticalLineTo(16f)
                lineTo(4f, 18f)
                horizontalLineTo(20f)
                close()
                moveTo(10f, 18f)
                curveTo(10f, 19.1f, 10.9f, 20f, 12f, 20f)
                curveTo(13.1f, 20f, 14f, 19.1f, 14f, 18f)
                moveTo(12f, 3f); verticalLineTo(5f)
            }
        }
    }

    val ScreenControl: ImageVector by lazy {
        strokeIcon("JarvisScreenControl") {
            stroke {
                moveTo(6f, 3f); horizontalLineTo(18f); verticalLineTo(21f); horizontalLineTo(6f); close()
                moveTo(10f, 18f); horizontalLineTo(14f)
                moveTo(12f, 9.5f); curveTo(13.1f, 9.5f, 14f, 10.4f, 14f, 11.5f); curveTo(14f, 12.6f, 13.1f, 13.5f, 12f, 13.5f); curveTo(10.9f, 13.5f, 10f, 12.6f, 10f, 11.5f); curveTo(10f, 10.4f, 10.9f, 9.5f, 12f, 9.5f); close()
            }
        }
    }

    val Ledger: ImageVector by lazy {
        strokeIcon("JarvisLedger") {
            stroke {
                moveTo(5f, 4f); horizontalLineTo(19f); verticalLineTo(20f); horizontalLineTo(5f); close()
                moveTo(9f, 8.5f); horizontalLineTo(15f)
                moveTo(9f, 12.5f); horizontalLineTo(15f)
                moveTo(9f, 16f); horizontalLineTo(12.5f)
            }
        }
    }

    val Health: ImageVector by lazy {
        strokeIcon("JarvisHealth") {
            stroke {
                moveTo(3f, 12f)
                horizontalLineTo(7f)
                lineTo(9.5f, 6.5f)
                lineTo(13.5f, 17.5f)
                lineTo(16f, 12f)
                horizontalLineTo(21f)
            }
        }
    }

    val Companion: ImageVector by lazy {
        strokeIcon("JarvisCompanion") {
            stroke {
                moveTo(12f, 3.5f)
                lineTo(14.1f, 9.4f)
                lineTo(20f, 11.5f)
                lineTo(14.1f, 13.6f)
                lineTo(12f, 19.5f)
                lineTo(9.9f, 13.6f)
                lineTo(4f, 11.5f)
                lineTo(9.9f, 9.4f)
                close()
            }
        }
    }

    val Shield: ImageVector by lazy {
        strokeIcon("JarvisShield") {
            stroke {
                moveTo(12f, 3f)
                lineTo(19.5f, 6.2f)
                verticalLineTo(11.8f)
                curveTo(19.5f, 16.2f, 16.3f, 19.8f, 12f, 21f)
                curveTo(7.7f, 19.8f, 4.5f, 16.2f, 4.5f, 11.8f)
                verticalLineTo(6.2f)
                close()
            }
        }
    }

    val Emergency: ImageVector by lazy {
        strokeIcon("JarvisEmergency") {
            stroke {
                moveTo(12f, 3f)
                lineTo(19.5f, 6.2f)
                verticalLineTo(11.8f)
                curveTo(19.5f, 16.2f, 16.3f, 19.8f, 12f, 21f)
                curveTo(7.7f, 19.8f, 4.5f, 16.2f, 4.5f, 11.8f)
                verticalLineTo(6.2f)
                close()
                moveTo(12f, 8.5f); verticalLineTo(13f)
                moveTo(12f, 15.8f); verticalLineTo(16f)
            }
        }
    }

    val Doctor: ImageVector by lazy {
        strokeIcon("JarvisDoctor") {
            stroke {
                moveTo(6f, 4f); verticalLineTo(9f)
                curveTo(6f, 11.2f, 7.8f, 13f, 10f, 13f)
                curveTo(12.2f, 13f, 14f, 11.2f, 14f, 9f)
                verticalLineTo(4f)
                moveTo(10f, 13f); verticalLineTo(16f)
                curveTo(10f, 18.2f, 11.8f, 20f, 14f, 20f)
                curveTo(16.2f, 20f, 18f, 18.2f, 18f, 16f)
                verticalLineTo(13f)
                moveTo(18f, 10f); curveTo(19.1f, 10f, 20f, 10.9f, 20f, 12f); curveTo(20f, 13.1f, 19.1f, 14f, 18f, 14f); curveTo(16.9f, 14f, 16f, 13.1f, 16f, 12f); curveTo(16f, 10.9f, 16.9f, 10f, 18f, 10f); close()
            }
        }
    }

    val Paper: ImageVector by lazy {
        strokeIcon("JarvisPaper") {
            stroke {
                moveTo(6f, 3f); horizontalLineTo(14.5f); lineTo(18.5f, 7f); verticalLineTo(21f); horizontalLineTo(6f); close()
                moveTo(14f, 3f); verticalLineTo(7.5f); horizontalLineTo(18.5f)
                moveTo(9f, 12f); horizontalLineTo(15.5f)
                moveTo(9f, 16f); horizontalLineTo(14f)
            }
        }
    }

    val Voice: ImageVector by lazy {
        strokeIcon("JarvisVoice") {
            stroke {
                moveTo(4f, 10.5f); verticalLineTo(13.5f)
                moveTo(8f, 6.5f); verticalLineTo(17.5f)
                moveTo(12f, 4f); verticalLineTo(20f)
                moveTo(16f, 7.5f); verticalLineTo(16.5f)
                moveTo(20f, 10f); verticalLineTo(14f)
            }
        }
    }

    val Brain: ImageVector by lazy {
        strokeIcon("JarvisBrain") {
            stroke {
                moveTo(8f, 8f); horizontalLineTo(16f); verticalLineTo(16f); horizontalLineTo(8f); close()
                moveTo(10f, 4f); verticalLineTo(8f)
                moveTo(14f, 4f); verticalLineTo(8f)
                moveTo(10f, 16f); verticalLineTo(20f)
                moveTo(14f, 16f); verticalLineTo(20f)
                moveTo(4f, 10f); horizontalLineTo(8f)
                moveTo(4f, 14f); horizontalLineTo(8f)
                moveTo(16f, 10f); horizontalLineTo(20f)
                moveTo(16f, 14f); horizontalLineTo(20f)
            }
        }
    }

    val Battery: ImageVector by lazy {
        strokeIcon("JarvisBattery") {
            stroke {
                moveTo(3f, 8f); horizontalLineTo(18f); verticalLineTo(16f); horizontalLineTo(3f); close()
                moveTo(20.5f, 10.5f); verticalLineTo(13.5f)
                moveTo(6.5f, 10.5f); horizontalLineTo(13f)
            }
        }
    }

    val Key: ImageVector by lazy {
        strokeIcon("JarvisKey") {
            stroke {
                moveTo(8f, 15.5f)
                curveTo(10.2f, 15.5f, 12f, 13.7f, 12f, 11.5f)
                curveTo(12f, 9.3f, 10.2f, 7.5f, 8f, 7.5f)
                curveTo(5.8f, 7.5f, 4f, 9.3f, 4f, 11.5f)
                curveTo(4f, 13.7f, 5.8f, 15.5f, 8f, 15.5f)
                close()
                moveTo(12f, 11.5f); horizontalLineTo(20.5f)
                moveTo(17.5f, 11.5f); verticalLineTo(14.5f)
                moveTo(20f, 11.5f); verticalLineTo(14f)
            }
        }
    }

    val Lock: ImageVector by lazy {
        strokeIcon("JarvisLock") {
            stroke {
                moveTo(6f, 11f); horizontalLineTo(18f); verticalLineTo(20f); horizontalLineTo(6f); close()
                moveTo(8.5f, 11f); verticalLineTo(8f)
                curveTo(8.5f, 6.07f, 10.07f, 4.5f, 12f, 4.5f)
                curveTo(13.93f, 4.5f, 15.5f, 6.07f, 15.5f, 8f)
                verticalLineTo(11f)
            }
        }
    }

    val Trash: ImageVector by lazy {
        strokeIcon("JarvisTrash") {
            stroke {
                moveTo(4f, 7f); horizontalLineTo(20f)
                moveTo(9f, 4f); horizontalLineTo(15f)
                moveTo(6.5f, 7f); lineTo(7.5f, 20f); horizontalLineTo(16.5f); lineTo(17.5f, 7f)
                moveTo(10f, 11f); verticalLineTo(16.5f)
                moveTo(14f, 11f); verticalLineTo(16.5f)
            }
        }
    }

    val Check: ImageVector by lazy {
        strokeIcon("JarvisCheck") {
            stroke {
                moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f)
            }
        }
    }

    val Refresh: ImageVector by lazy {
        strokeIcon("JarvisRefresh") {
            stroke {
                moveTo(19f, 12f)
                curveTo(19f, 15.87f, 15.87f, 19f, 12f, 19f)
                curveTo(8.13f, 19f, 5f, 15.87f, 5f, 12f)
                curveTo(5f, 8.13f, 8.13f, 5f, 12f, 5f)
                curveTo(14.3f, 5f, 16.3f, 6.1f, 17.6f, 7.8f)
                moveTo(18f, 4.5f); verticalLineTo(8.2f); horizontalLineTo(14.3f)
            }
        }
    }

    val Plus: ImageVector by lazy {
        strokeIcon("JarvisPlus") {
            stroke {
                moveTo(12f, 5f); verticalLineTo(19f)
                moveTo(5f, 12f); horizontalLineTo(19f)
            }
        }
    }

    val Location: ImageVector by lazy {
        strokeIcon("JarvisLocation") {
            stroke {
                moveTo(12f, 21f)
                curveTo(12f, 21f, 18.5f, 15.2f, 18.5f, 10.2f)
                curveTo(18.5f, 6.5f, 15.6f, 3.5f, 12f, 3.5f)
                curveTo(8.4f, 3.5f, 5.5f, 6.5f, 5.5f, 10.2f)
                curveTo(5.5f, 15.2f, 12f, 21f, 12f, 21f)
                close()
                moveTo(12f, 12.2f)
                curveTo(13.1f, 12.2f, 14f, 11.3f, 14f, 10.2f)
                curveTo(14f, 9.1f, 13.1f, 8.2f, 12f, 8.2f)
                curveTo(10.9f, 8.2f, 10f, 9.1f, 10f, 10.2f)
                curveTo(10f, 11.3f, 10.9f, 12.2f, 12f, 12.2f)
                close()
            }
        }
    }

    val Download: ImageVector by lazy {
        strokeIcon("JarvisDownload") {
            stroke {
                moveTo(12f, 4f); verticalLineTo(15f)
                moveTo(7.5f, 10.5f); lineTo(12f, 15f); lineTo(16.5f, 10.5f)
                moveTo(5f, 19.5f); horizontalLineTo(19f)
            }
        }
    }

    val Diagnostics: ImageVector by lazy {
        strokeIcon("JarvisDiagnostics") {
            stroke {
                moveTo(4f, 19f); horizontalLineTo(20f)
                moveTo(7f, 15f); verticalLineTo(12f)
                moveTo(12f, 15f); verticalLineTo(7f)
                moveTo(17f, 15f); verticalLineTo(10f)
            }
        }
    }
}
