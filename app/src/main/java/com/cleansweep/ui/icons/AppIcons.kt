/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathFillType.Companion.EvenOdd
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.DefaultFillType
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The Material icons actually used by the app, vendored as vector paths so the
 * frozen 11k-class material-icons-extended artifact is no longer a dependency.
 * Path data copied from androidx.compose.material:material-icons-{core,extended}:1.7.8 (Apache-2.0).
 */
object AppIcons {
    object Filled {
        val AccountTree: ImageVector by lazy {
            icon(name = "AccountTree") {
                iconPath {
                    moveTo(22.0f, 11.0f)
                    verticalLineTo(3.0f)
                    horizontalLineToRelative(-7.0f)
                    verticalLineToRelative(3.0f)
                    horizontalLineTo(9.0f)
                    verticalLineTo(3.0f)
                    horizontalLineTo(2.0f)
                    verticalLineToRelative(8.0f)
                    horizontalLineToRelative(7.0f)
                    verticalLineTo(8.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(10.0f)
                    horizontalLineToRelative(4.0f)
                    verticalLineToRelative(3.0f)
                    horizontalLineToRelative(7.0f)
                    verticalLineToRelative(-8.0f)
                    horizontalLineToRelative(-7.0f)
                    verticalLineToRelative(3.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineTo(8.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(3.0f)
                    close()
                }
            }
        }
        val Add: ImageVector by lazy {
            icon(name = "Add") {
                iconPath {
                    moveTo(19.0f, 13.0f)
                    horizontalLineToRelative(-6.0f)
                    verticalLineToRelative(6.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(-6.0f)
                    horizontalLineTo(5.0f)
                    verticalLineToRelative(-2.0f)
                    horizontalLineToRelative(6.0f)
                    verticalLineTo(5.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(6.0f)
                    horizontalLineToRelative(6.0f)
                    verticalLineToRelative(2.0f)
                    close()
                }
            }
        }
        val Apps: ImageVector by lazy {
            icon(name = "Apps") {
                iconPath {
                    moveTo(4.0f, 8.0f)
                    horizontalLineToRelative(4.0f)
                    lineTo(8.0f, 4.0f)
                    lineTo(4.0f, 4.0f)
                    verticalLineToRelative(4.0f)
                    close()
                    moveTo(10.0f, 20.0f)
                    horizontalLineToRelative(4.0f)
                    verticalLineToRelative(-4.0f)
                    horizontalLineToRelative(-4.0f)
                    verticalLineToRelative(4.0f)
                    close()
                    moveTo(4.0f, 20.0f)
                    horizontalLineToRelative(4.0f)
                    verticalLineToRelative(-4.0f)
                    lineTo(4.0f, 16.0f)
                    verticalLineToRelative(4.0f)
                    close()
                    moveTo(4.0f, 14.0f)
                    horizontalLineToRelative(4.0f)
                    verticalLineToRelative(-4.0f)
                    lineTo(4.0f, 10.0f)
                    verticalLineToRelative(4.0f)
                    close()
                    moveTo(10.0f, 14.0f)
                    horizontalLineToRelative(4.0f)
                    verticalLineToRelative(-4.0f)
                    horizontalLineToRelative(-4.0f)
                    verticalLineToRelative(4.0f)
                    close()
                    moveTo(16.0f, 4.0f)
                    verticalLineToRelative(4.0f)
                    horizontalLineToRelative(4.0f)
                    lineTo(20.0f, 4.0f)
                    horizontalLineToRelative(-4.0f)
                    close()
                    moveTo(10.0f, 8.0f)
                    horizontalLineToRelative(4.0f)
                    lineTo(14.0f, 4.0f)
                    horizontalLineToRelative(-4.0f)
                    verticalLineToRelative(4.0f)
                    close()
                    moveTo(16.0f, 14.0f)
                    horizontalLineToRelative(4.0f)
                    verticalLineToRelative(-4.0f)
                    horizontalLineToRelative(-4.0f)
                    verticalLineToRelative(4.0f)
                    close()
                    moveTo(16.0f, 20.0f)
                    horizontalLineToRelative(4.0f)
                    verticalLineToRelative(-4.0f)
                    horizontalLineToRelative(-4.0f)
                    verticalLineToRelative(4.0f)
                    close()
                }
            }
        }
        val Check: ImageVector by lazy {
            icon(name = "Check") {
                iconPath {
                    moveTo(9.0f, 16.17f)
                    lineTo(4.83f, 12.0f)
                    lineToRelative(-1.42f, 1.41f)
                    lineTo(9.0f, 19.0f)
                    lineTo(21.0f, 7.0f)
                    lineToRelative(-1.41f, -1.41f)
                    close()
                }
            }
        }
        val CheckBox: ImageVector by lazy {
            icon(name = "CheckBox") {
                iconPath {
                    moveTo(19.0f, 3.0f)
                    lineTo(5.0f, 3.0f)
                    curveToRelative(-1.11f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    verticalLineToRelative(14.0f)
                    curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(14.0f)
                    curveToRelative(1.11f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    lineTo(21.0f, 5.0f)
                    curveToRelative(0.0f, -1.1f, -0.89f, -2.0f, -2.0f, -2.0f)
                    close()
                    moveTo(10.0f, 17.0f)
                    lineToRelative(-5.0f, -5.0f)
                    lineToRelative(1.41f, -1.41f)
                    lineTo(10.0f, 14.17f)
                    lineToRelative(7.59f, -7.59f)
                    lineTo(19.0f, 8.0f)
                    lineToRelative(-9.0f, 9.0f)
                    close()
                }
            }
        }
        val CheckBoxOutlineBlank: ImageVector by lazy {
            icon(name = "CheckBoxOutlineBlank") {
                iconPath {
                    moveTo(19.0f, 5.0f)
                    verticalLineToRelative(14.0f)
                    horizontalLineTo(5.0f)
                    verticalLineTo(5.0f)
                    horizontalLineToRelative(14.0f)
                    moveToRelative(0.0f, -2.0f)
                    horizontalLineTo(5.0f)
                    curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    verticalLineToRelative(14.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(14.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    verticalLineTo(5.0f)
                    curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
                    close()
                }
            }
        }
        val CheckCircle: ImageVector by lazy {
            icon(name = "CheckCircle") {
                iconPath {
                    moveTo(12.0f, 2.0f)
                    curveTo(6.48f, 2.0f, 2.0f, 6.48f, 2.0f, 12.0f)
                    reflectiveCurveToRelative(4.48f, 10.0f, 10.0f, 10.0f)
                    reflectiveCurveToRelative(10.0f, -4.48f, 10.0f, -10.0f)
                    reflectiveCurveTo(17.52f, 2.0f, 12.0f, 2.0f)
                    close()
                    moveTo(10.0f, 17.0f)
                    lineToRelative(-5.0f, -5.0f)
                    lineToRelative(1.41f, -1.41f)
                    lineTo(10.0f, 14.17f)
                    lineToRelative(7.59f, -7.59f)
                    lineTo(19.0f, 8.0f)
                    lineToRelative(-9.0f, 9.0f)
                    close()
                }
            }
        }
        val CheckCircleOutline: ImageVector by lazy {
            icon(name = "CheckCircleOutline") {
                iconPath {
                    moveTo(16.59f, 7.58f)
                    lineTo(10.0f, 14.17f)
                    lineToRelative(-3.59f, -3.58f)
                    lineTo(5.0f, 12.0f)
                    lineToRelative(5.0f, 5.0f)
                    lineToRelative(8.0f, -8.0f)
                    close()
                    moveTo(12.0f, 2.0f)
                    curveTo(6.48f, 2.0f, 2.0f, 6.48f, 2.0f, 12.0f)
                    reflectiveCurveToRelative(4.48f, 10.0f, 10.0f, 10.0f)
                    reflectiveCurveToRelative(10.0f, -4.48f, 10.0f, -10.0f)
                    reflectiveCurveTo(17.52f, 2.0f, 12.0f, 2.0f)
                    close()
                    moveTo(12.0f, 20.0f)
                    curveToRelative(-4.42f, 0.0f, -8.0f, -3.58f, -8.0f, -8.0f)
                    reflectiveCurveToRelative(3.58f, -8.0f, 8.0f, -8.0f)
                    reflectiveCurveToRelative(8.0f, 3.58f, 8.0f, 8.0f)
                    reflectiveCurveToRelative(-3.58f, 8.0f, -8.0f, 8.0f)
                    close()
                }
            }
        }
        val Clear: ImageVector by lazy {
            icon(name = "Clear") {
                iconPath {
                    moveTo(19.0f, 6.41f)
                    lineTo(17.59f, 5.0f)
                    lineTo(12.0f, 10.59f)
                    lineTo(6.41f, 5.0f)
                    lineTo(5.0f, 6.41f)
                    lineTo(10.59f, 12.0f)
                    lineTo(5.0f, 17.59f)
                    lineTo(6.41f, 19.0f)
                    lineTo(12.0f, 13.41f)
                    lineTo(17.59f, 19.0f)
                    lineTo(19.0f, 17.59f)
                    lineTo(13.41f, 12.0f)
                    close()
                }
            }
        }
        val Close: ImageVector by lazy {
            icon(name = "Close") {
                iconPath {
                    moveTo(19.0f, 6.41f)
                    lineTo(17.59f, 5.0f)
                    lineTo(12.0f, 10.59f)
                    lineTo(6.41f, 5.0f)
                    lineTo(5.0f, 6.41f)
                    lineTo(10.59f, 12.0f)
                    lineTo(5.0f, 17.59f)
                    lineTo(6.41f, 19.0f)
                    lineTo(12.0f, 13.41f)
                    lineTo(17.59f, 19.0f)
                    lineTo(19.0f, 17.59f)
                    lineTo(13.41f, 12.0f)
                    close()
                }
            }
        }
        val ContentCopy: ImageVector by lazy {
            icon(name = "ContentCopy") {
                iconPath {
                    moveTo(16.0f, 1.0f)
                    lineTo(4.0f, 1.0f)
                    curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    verticalLineToRelative(14.0f)
                    horizontalLineToRelative(2.0f)
                    lineTo(4.0f, 3.0f)
                    horizontalLineToRelative(12.0f)
                    lineTo(16.0f, 1.0f)
                    close()
                    moveTo(19.0f, 5.0f)
                    lineTo(8.0f, 5.0f)
                    curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    verticalLineToRelative(14.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(11.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    lineTo(21.0f, 7.0f)
                    curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
                    close()
                    moveTo(19.0f, 21.0f)
                    lineTo(8.0f, 21.0f)
                    lineTo(8.0f, 7.0f)
                    horizontalLineToRelative(11.0f)
                    verticalLineToRelative(14.0f)
                    close()
                }
            }
        }
        val ControlPointDuplicate: ImageVector by lazy {
            icon(name = "ControlPointDuplicate") {
                iconPath {
                    moveTo(16.0f, 8.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(3.0f)
                    horizontalLineToRelative(-3.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(3.0f)
                    verticalLineToRelative(3.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(-3.0f)
                    horizontalLineToRelative(3.0f)
                    verticalLineToRelative(-2.0f)
                    horizontalLineToRelative(-3.0f)
                    close()
                    moveTo(2.0f, 12.0f)
                    curveToRelative(0.0f, -2.79f, 1.64f, -5.2f, 4.01f, -6.32f)
                    lineTo(6.01f, 3.52f)
                    curveTo(2.52f, 4.76f, 0.0f, 8.09f, 0.0f, 12.0f)
                    reflectiveCurveToRelative(2.52f, 7.24f, 6.01f, 8.48f)
                    verticalLineToRelative(-2.16f)
                    curveTo(3.64f, 17.2f, 2.0f, 14.79f, 2.0f, 12.0f)
                    close()
                    moveTo(15.0f, 3.0f)
                    curveToRelative(-4.96f, 0.0f, -9.0f, 4.04f, -9.0f, 9.0f)
                    reflectiveCurveToRelative(4.04f, 9.0f, 9.0f, 9.0f)
                    reflectiveCurveToRelative(9.0f, -4.04f, 9.0f, -9.0f)
                    reflectiveCurveToRelative(-4.04f, -9.0f, -9.0f, -9.0f)
                    close()
                    moveTo(15.0f, 19.0f)
                    curveToRelative(-3.86f, 0.0f, -7.0f, -3.14f, -7.0f, -7.0f)
                    reflectiveCurveToRelative(3.14f, -7.0f, 7.0f, -7.0f)
                    reflectiveCurveToRelative(7.0f, 3.14f, 7.0f, 7.0f)
                    reflectiveCurveToRelative(-3.14f, 7.0f, -7.0f, 7.0f)
                    close()
                }
            }
        }
        val CreateNewFolder: ImageVector by lazy {
            icon(name = "CreateNewFolder") {
                iconPath {
                    moveTo(20.0f, 6.0f)
                    horizontalLineToRelative(-8.0f)
                    lineToRelative(-2.0f, -2.0f)
                    lineTo(4.0f, 4.0f)
                    curveToRelative(-1.11f, 0.0f, -1.99f, 0.89f, -1.99f, 2.0f)
                    lineTo(2.0f, 18.0f)
                    curveToRelative(0.0f, 1.11f, 0.89f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(16.0f)
                    curveToRelative(1.11f, 0.0f, 2.0f, -0.89f, 2.0f, -2.0f)
                    lineTo(22.0f, 8.0f)
                    curveToRelative(0.0f, -1.11f, -0.89f, -2.0f, -2.0f, -2.0f)
                    close()
                    moveTo(19.0f, 14.0f)
                    horizontalLineToRelative(-3.0f)
                    verticalLineToRelative(3.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(-3.0f)
                    horizontalLineToRelative(-3.0f)
                    verticalLineToRelative(-2.0f)
                    horizontalLineToRelative(3.0f)
                    lineTo(14.0f, 9.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(3.0f)
                    horizontalLineToRelative(3.0f)
                    verticalLineToRelative(2.0f)
                    close()
                }
            }
        }
        val Delete: ImageVector by lazy {
            icon(name = "Delete") {
                iconPath {
                    moveTo(6.0f, 19.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(8.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    verticalLineTo(7.0f)
                    horizontalLineTo(6.0f)
                    verticalLineToRelative(12.0f)
                    close()
                    moveTo(19.0f, 4.0f)
                    horizontalLineToRelative(-3.5f)
                    lineToRelative(-1.0f, -1.0f)
                    horizontalLineToRelative(-5.0f)
                    lineToRelative(-1.0f, 1.0f)
                    horizontalLineTo(5.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(14.0f)
                    verticalLineTo(4.0f)
                    close()
                }
            }
        }
        val DeleteForever: ImageVector by lazy {
            icon(name = "DeleteForever") {
                iconPath {
                    moveTo(6.0f, 19.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(8.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    lineTo(18.0f, 7.0f)
                    lineTo(6.0f, 7.0f)
                    verticalLineToRelative(12.0f)
                    close()
                    moveTo(8.46f, 11.88f)
                    lineToRelative(1.41f, -1.41f)
                    lineTo(12.0f, 12.59f)
                    lineToRelative(2.12f, -2.12f)
                    lineToRelative(1.41f, 1.41f)
                    lineTo(13.41f, 14.0f)
                    lineToRelative(2.12f, 2.12f)
                    lineToRelative(-1.41f, 1.41f)
                    lineTo(12.0f, 15.41f)
                    lineToRelative(-2.12f, 2.12f)
                    lineToRelative(-1.41f, -1.41f)
                    lineTo(10.59f, 14.0f)
                    lineToRelative(-2.13f, -2.12f)
                    close()
                    moveTo(15.5f, 4.0f)
                    lineToRelative(-1.0f, -1.0f)
                    horizontalLineToRelative(-5.0f)
                    lineToRelative(-1.0f, 1.0f)
                    lineTo(5.0f, 4.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(14.0f)
                    lineTo(19.0f, 4.0f)
                    close()
                }
            }
        }
        val DeleteOutline: ImageVector by lazy {
            icon(name = "DeleteOutline") {
                iconPath {
                    moveTo(6.0f, 19.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(8.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    lineTo(18.0f, 7.0f)
                    lineTo(6.0f, 7.0f)
                    verticalLineToRelative(12.0f)
                    close()
                    moveTo(8.0f, 9.0f)
                    horizontalLineToRelative(8.0f)
                    verticalLineToRelative(10.0f)
                    lineTo(8.0f, 19.0f)
                    lineTo(8.0f, 9.0f)
                    close()
                    moveTo(15.5f, 4.0f)
                    lineToRelative(-1.0f, -1.0f)
                    horizontalLineToRelative(-5.0f)
                    lineToRelative(-1.0f, 1.0f)
                    lineTo(5.0f, 4.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(14.0f)
                    lineTo(19.0f, 4.0f)
                    close()
                }
            }
        }
        val Edit: ImageVector by lazy {
            icon(name = "Edit") {
                iconPath {
                    moveTo(3.0f, 17.25f)
                    verticalLineTo(21.0f)
                    horizontalLineToRelative(3.75f)
                    lineTo(17.81f, 9.94f)
                    lineToRelative(-3.75f, -3.75f)
                    lineTo(3.0f, 17.25f)
                    close()
                    moveTo(20.71f, 7.04f)
                    curveToRelative(0.39f, -0.39f, 0.39f, -1.02f, 0.0f, -1.41f)
                    lineToRelative(-2.34f, -2.34f)
                    curveToRelative(-0.39f, -0.39f, -1.02f, -0.39f, -1.41f, 0.0f)
                    lineToRelative(-1.83f, 1.83f)
                    lineToRelative(3.75f, 3.75f)
                    lineToRelative(1.83f, -1.83f)
                    close()
                }
            }
        }
        val ExpandLess: ImageVector by lazy {
            icon(name = "ExpandLess") {
                iconPath {
                    moveTo(12.0f, 8.0f)
                    lineToRelative(-6.0f, 6.0f)
                    lineToRelative(1.41f, 1.41f)
                    lineTo(12.0f, 10.83f)
                    lineToRelative(4.59f, 4.58f)
                    lineTo(18.0f, 14.0f)
                    close()
                }
            }
        }
        val ExpandMore: ImageVector by lazy {
            icon(name = "ExpandMore") {
                iconPath {
                    moveTo(16.59f, 8.59f)
                    lineTo(12.0f, 13.17f)
                    lineTo(7.41f, 8.59f)
                    lineTo(6.0f, 10.0f)
                    lineToRelative(6.0f, 6.0f)
                    lineToRelative(6.0f, -6.0f)
                    close()
                }
            }
        }
        val FilterAlt: ImageVector by lazy {
            icon(name = "FilterAlt") {
                iconPath {
                    moveTo(4.25f, 5.61f)
                    curveTo(6.27f, 8.2f, 10.0f, 13.0f, 10.0f, 13.0f)
                    verticalLineToRelative(6.0f)
                    curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
                    horizontalLineToRelative(2.0f)
                    curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
                    verticalLineToRelative(-6.0f)
                    curveToRelative(0.0f, 0.0f, 3.72f, -4.8f, 5.74f, -7.39f)
                    curveTo(20.25f, 4.95f, 19.78f, 4.0f, 18.95f, 4.0f)
                    horizontalLineTo(5.04f)
                    curveTo(4.21f, 4.0f, 3.74f, 4.95f, 4.25f, 5.61f)
                    close()
                }
            }
        }
        val Folder: ImageVector by lazy {
            icon(name = "Folder") {
                iconPath {
                    moveTo(10.0f, 4.0f)
                    horizontalLineTo(4.0f)
                    curveToRelative(-1.1f, 0.0f, -1.99f, 0.9f, -1.99f, 2.0f)
                    lineTo(2.0f, 18.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(16.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    verticalLineTo(8.0f)
                    curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
                    horizontalLineToRelative(-8.0f)
                    lineToRelative(-2.0f, -2.0f)
                    close()
                }
            }
        }
        val FolderOff: ImageVector by lazy {
            icon(name = "FolderOff") {
                iconPath {
                    moveTo(20.0f, 6.0f)
                    horizontalLineToRelative(-8.0f)
                    lineToRelative(-2.0f, -2.0f)
                    horizontalLineTo(6.83f)
                    lineToRelative(14.93f, 14.93f)
                    curveTo(21.91f, 18.65f, 22.0f, 18.34f, 22.0f, 18.0f)
                    verticalLineTo(8.0f)
                    curveTo(22.0f, 6.9f, 21.1f, 6.0f, 20.0f, 6.0f)
                    close()
                }
                iconPath {
                    moveTo(2.1f, 2.1f)
                    lineTo(0.69f, 3.51f)
                    lineToRelative(1.56f, 1.56f)
                    curveTo(2.1f, 5.35f, 2.01f, 5.66f, 2.01f, 6.0f)
                    lineTo(2.0f, 18.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(13.17f)
                    lineToRelative(3.31f, 3.31f)
                    lineToRelative(1.41f, -1.41f)
                    lineTo(2.1f, 2.1f)
                    close()
                }
            }
        }
        val FolderOpen: ImageVector by lazy {
            icon(name = "FolderOpen") {
                iconPath {
                    moveTo(20.0f, 6.0f)
                    horizontalLineToRelative(-8.0f)
                    lineToRelative(-2.0f, -2.0f)
                    lineTo(4.0f, 4.0f)
                    curveToRelative(-1.1f, 0.0f, -1.99f, 0.9f, -1.99f, 2.0f)
                    lineTo(2.0f, 18.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(16.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    lineTo(22.0f, 8.0f)
                    curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
                    close()
                    moveTo(20.0f, 18.0f)
                    lineTo(4.0f, 18.0f)
                    lineTo(4.0f, 8.0f)
                    horizontalLineToRelative(16.0f)
                    verticalLineToRelative(10.0f)
                    close()
                }
            }
        }
        val GridView: ImageVector by lazy {
            icon(name = "GridView") {
                iconPath(pathFillType = EvenOdd) {
                    moveTo(3.0f, 3.0f)
                    verticalLineToRelative(8.0f)
                    horizontalLineToRelative(8.0f)
                    lineTo(11.0f, 3.0f)
                    lineTo(3.0f, 3.0f)
                    close()
                    moveTo(9.0f, 9.0f)
                    lineTo(5.0f, 9.0f)
                    lineTo(5.0f, 5.0f)
                    horizontalLineToRelative(4.0f)
                    verticalLineToRelative(4.0f)
                    close()
                    moveTo(3.0f, 13.0f)
                    verticalLineToRelative(8.0f)
                    horizontalLineToRelative(8.0f)
                    verticalLineToRelative(-8.0f)
                    lineTo(3.0f, 13.0f)
                    close()
                    moveTo(9.0f, 19.0f)
                    lineTo(5.0f, 19.0f)
                    verticalLineToRelative(-4.0f)
                    horizontalLineToRelative(4.0f)
                    verticalLineToRelative(4.0f)
                    close()
                    moveTo(13.0f, 3.0f)
                    verticalLineToRelative(8.0f)
                    horizontalLineToRelative(8.0f)
                    lineTo(21.0f, 3.0f)
                    horizontalLineToRelative(-8.0f)
                    close()
                    moveTo(19.0f, 9.0f)
                    horizontalLineToRelative(-4.0f)
                    lineTo(15.0f, 5.0f)
                    horizontalLineToRelative(4.0f)
                    verticalLineToRelative(4.0f)
                    close()
                    moveTo(13.0f, 13.0f)
                    verticalLineToRelative(8.0f)
                    horizontalLineToRelative(8.0f)
                    verticalLineToRelative(-8.0f)
                    horizontalLineToRelative(-8.0f)
                    close()
                    moveTo(19.0f, 19.0f)
                    horizontalLineToRelative(-4.0f)
                    verticalLineToRelative(-4.0f)
                    horizontalLineToRelative(4.0f)
                    verticalLineToRelative(4.0f)
                    close()
                }
            }
        }
        val History: ImageVector by lazy {
            icon(name = "History") {
                iconPath {
                    moveTo(13.0f, 3.0f)
                    curveToRelative(-4.97f, 0.0f, -9.0f, 4.03f, -9.0f, 9.0f)
                    lineTo(1.0f, 12.0f)
                    lineToRelative(3.89f, 3.89f)
                    lineToRelative(0.07f, 0.14f)
                    lineTo(9.0f, 12.0f)
                    lineTo(6.0f, 12.0f)
                    curveToRelative(0.0f, -3.87f, 3.13f, -7.0f, 7.0f, -7.0f)
                    reflectiveCurveToRelative(7.0f, 3.13f, 7.0f, 7.0f)
                    reflectiveCurveToRelative(-3.13f, 7.0f, -7.0f, 7.0f)
                    curveToRelative(-1.93f, 0.0f, -3.68f, -0.79f, -4.94f, -2.06f)
                    lineToRelative(-1.42f, 1.42f)
                    curveTo(8.27f, 19.99f, 10.51f, 21.0f, 13.0f, 21.0f)
                    curveToRelative(4.97f, 0.0f, 9.0f, -4.03f, 9.0f, -9.0f)
                    reflectiveCurveToRelative(-4.03f, -9.0f, -9.0f, -9.0f)
                    close()
                    moveTo(12.0f, 8.0f)
                    verticalLineToRelative(5.0f)
                    lineToRelative(4.28f, 2.54f)
                    lineToRelative(0.72f, -1.21f)
                    lineToRelative(-3.5f, -2.08f)
                    lineTo(13.5f, 8.0f)
                    lineTo(12.0f, 8.0f)
                    close()
                }
            }
        }
        val Image: ImageVector by lazy {
            icon(name = "Image") {
                iconPath {
                    moveTo(21.0f, 19.0f)
                    verticalLineTo(5.0f)
                    curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
                    horizontalLineTo(5.0f)
                    curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    verticalLineToRelative(14.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(14.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    close()
                    moveTo(8.5f, 13.5f)
                    lineToRelative(2.5f, 3.01f)
                    lineTo(14.5f, 12.0f)
                    lineToRelative(4.5f, 6.0f)
                    horizontalLineTo(5.0f)
                    lineToRelative(3.5f, -4.5f)
                    close()
                }
            }
        }
        val Info: ImageVector by lazy {
            icon(name = "Info") {
                iconPath {
                    moveTo(12.0f, 2.0f)
                    curveTo(6.48f, 2.0f, 2.0f, 6.48f, 2.0f, 12.0f)
                    reflectiveCurveToRelative(4.48f, 10.0f, 10.0f, 10.0f)
                    reflectiveCurveToRelative(10.0f, -4.48f, 10.0f, -10.0f)
                    reflectiveCurveTo(17.52f, 2.0f, 12.0f, 2.0f)
                    close()
                    moveTo(13.0f, 17.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(-6.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(6.0f)
                    close()
                    moveTo(13.0f, 9.0f)
                    horizontalLineToRelative(-2.0f)
                    lineTo(11.0f, 7.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(2.0f)
                    close()
                }
            }
        }
        val InsertDriveFile: ImageVector by lazy {
            icon(name = "InsertDriveFile") {
                iconPath {
                    moveTo(6.0f, 2.0f)
                    curveToRelative(-1.1f, 0.0f, -1.99f, 0.9f, -1.99f, 2.0f)
                    lineTo(4.0f, 20.0f)
                    curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 1.99f, 2.0f)
                    lineTo(18.0f, 22.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    lineTo(20.0f, 8.0f)
                    lineToRelative(-6.0f, -6.0f)
                    lineTo(6.0f, 2.0f)
                    close()
                    moveTo(13.0f, 9.0f)
                    lineTo(13.0f, 3.5f)
                    lineTo(18.5f, 9.0f)
                    lineTo(13.0f, 9.0f)
                    close()
                }
            }
        }
        val KeyboardArrowUp: ImageVector by lazy {
            icon(name = "KeyboardArrowUp") {
                iconPath {
                    moveTo(7.41f, 15.41f)
                    lineTo(12.0f, 10.83f)
                    lineToRelative(4.59f, 4.58f)
                    lineTo(18.0f, 14.0f)
                    lineToRelative(-6.0f, -6.0f)
                    lineToRelative(-6.0f, 6.0f)
                    close()
                }
            }
        }
        val MoreVert: ImageVector by lazy {
            icon(name = "MoreVert") {
                iconPath {
                    moveTo(12.0f, 8.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
                    reflectiveCurveToRelative(-2.0f, 0.9f, -2.0f, 2.0f)
                    reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
                    close()
                    moveTo(12.0f, 10.0f)
                    curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
                    reflectiveCurveToRelative(2.0f, -0.9f, 2.0f, -2.0f)
                    reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
                    close()
                    moveTo(12.0f, 16.0f)
                    curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    reflectiveCurveToRelative(0.9f, 2.0f, 2.0f, 2.0f)
                    reflectiveCurveToRelative(2.0f, -0.9f, 2.0f, -2.0f)
                    reflectiveCurveToRelative(-0.9f, -2.0f, -2.0f, -2.0f)
                    close()
                }
            }
        }
        val NotInterested: ImageVector by lazy {
            icon(name = "NotInterested") {
                iconPath {
                    moveTo(12.0f, 2.0f)
                    curveTo(6.48f, 2.0f, 2.0f, 6.48f, 2.0f, 12.0f)
                    reflectiveCurveToRelative(4.48f, 10.0f, 10.0f, 10.0f)
                    reflectiveCurveToRelative(10.0f, -4.48f, 10.0f, -10.0f)
                    reflectiveCurveTo(17.52f, 2.0f, 12.0f, 2.0f)
                    close()
                    moveTo(12.0f, 20.0f)
                    curveToRelative(-4.42f, 0.0f, -8.0f, -3.58f, -8.0f, -8.0f)
                    curveToRelative(0.0f, -1.85f, 0.63f, -3.55f, 1.69f, -4.9f)
                    lineTo(16.9f, 18.31f)
                    curveTo(15.55f, 19.37f, 13.85f, 20.0f, 12.0f, 20.0f)
                    close()
                    moveTo(18.31f, 16.9f)
                    lineTo(7.1f, 5.69f)
                    curveTo(8.45f, 4.63f, 10.15f, 4.0f, 12.0f, 4.0f)
                    curveToRelative(4.42f, 0.0f, 8.0f, 3.58f, 8.0f, 8.0f)
                    curveToRelative(0.0f, 1.85f, -0.63f, 3.55f, -1.69f, 4.9f)
                    close()
                }
            }
        }
        val OpenInFull: ImageVector by lazy {
            icon(name = "OpenInFull") {
                iconPath {
                    moveTo(21.0f, 11.0f)
                    lineToRelative(0.0f, -8.0f)
                    lineToRelative(-8.0f, 0.0f)
                    lineToRelative(3.29f, 3.29f)
                    lineToRelative(-10.0f, 10.0f)
                    lineToRelative(-3.29f, -3.29f)
                    lineToRelative(0.0f, 8.0f)
                    lineToRelative(8.0f, 0.0f)
                    lineToRelative(-3.29f, -3.29f)
                    lineToRelative(10.0f, -10.0f)
                    close()
                }
            }
        }
        val Photo: ImageVector by lazy {
            icon(name = "Photo") {
                iconPath {
                    moveTo(21.0f, 19.0f)
                    verticalLineTo(5.0f)
                    curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
                    horizontalLineTo(5.0f)
                    curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    verticalLineToRelative(14.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(14.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    close()
                    moveTo(8.5f, 13.5f)
                    lineToRelative(2.5f, 3.01f)
                    lineTo(14.5f, 12.0f)
                    lineToRelative(4.5f, 6.0f)
                    horizontalLineTo(5.0f)
                    lineToRelative(3.5f, -4.5f)
                    close()
                }
            }
        }
        val PhotoLibrary: ImageVector by lazy {
            icon(name = "PhotoLibrary") {
                iconPath {
                    moveTo(22.0f, 16.0f)
                    lineTo(22.0f, 4.0f)
                    curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
                    lineTo(8.0f, 2.0f)
                    curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    verticalLineToRelative(12.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(12.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    close()
                    moveTo(11.0f, 12.0f)
                    lineToRelative(2.03f, 2.71f)
                    lineTo(16.0f, 11.0f)
                    lineToRelative(4.0f, 5.0f)
                    lineTo(8.0f, 16.0f)
                    lineToRelative(3.0f, -4.0f)
                    close()
                    moveTo(2.0f, 6.0f)
                    verticalLineToRelative(14.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(14.0f)
                    verticalLineToRelative(-2.0f)
                    lineTo(4.0f, 20.0f)
                    lineTo(4.0f, 6.0f)
                    lineTo(2.0f, 6.0f)
                    close()
                }
            }
        }
        val Preview: ImageVector by lazy {
            icon(name = "Preview") {
                iconPath {
                    moveTo(19.0f, 3.0f)
                    horizontalLineTo(5.0f)
                    curveTo(3.89f, 3.0f, 3.0f, 3.9f, 3.0f, 5.0f)
                    verticalLineToRelative(14.0f)
                    curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(14.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    verticalLineTo(5.0f)
                    curveTo(21.0f, 3.9f, 20.11f, 3.0f, 19.0f, 3.0f)
                    close()
                    moveTo(19.0f, 19.0f)
                    horizontalLineTo(5.0f)
                    verticalLineTo(7.0f)
                    horizontalLineToRelative(14.0f)
                    verticalLineTo(19.0f)
                    close()
                    moveTo(13.5f, 13.0f)
                    curveToRelative(0.0f, 0.83f, -0.67f, 1.5f, -1.5f, 1.5f)
                    reflectiveCurveToRelative(-1.5f, -0.67f, -1.5f, -1.5f)
                    curveToRelative(0.0f, -0.83f, 0.67f, -1.5f, 1.5f, -1.5f)
                    reflectiveCurveTo(13.5f, 12.17f, 13.5f, 13.0f)
                    close()
                    moveTo(12.0f, 9.0f)
                    curveToRelative(-2.73f, 0.0f, -5.06f, 1.66f, -6.0f, 4.0f)
                    curveToRelative(0.94f, 2.34f, 3.27f, 4.0f, 6.0f, 4.0f)
                    reflectiveCurveToRelative(5.06f, -1.66f, 6.0f, -4.0f)
                    curveTo(17.06f, 10.66f, 14.73f, 9.0f, 12.0f, 9.0f)
                    close()
                    moveTo(12.0f, 15.5f)
                    curveToRelative(-1.38f, 0.0f, -2.5f, -1.12f, -2.5f, -2.5f)
                    curveToRelative(0.0f, -1.38f, 1.12f, -2.5f, 2.5f, -2.5f)
                    curveToRelative(1.38f, 0.0f, 2.5f, 1.12f, 2.5f, 2.5f)
                    curveTo(14.5f, 14.38f, 13.38f, 15.5f, 12.0f, 15.5f)
                    close()
                }
            }
        }
        val Refresh: ImageVector by lazy {
            icon(name = "Refresh") {
                iconPath {
                    moveTo(17.65f, 6.35f)
                    curveTo(16.2f, 4.9f, 14.21f, 4.0f, 12.0f, 4.0f)
                    curveToRelative(-4.42f, 0.0f, -7.99f, 3.58f, -7.99f, 8.0f)
                    reflectiveCurveToRelative(3.57f, 8.0f, 7.99f, 8.0f)
                    curveToRelative(3.73f, 0.0f, 6.84f, -2.55f, 7.73f, -6.0f)
                    horizontalLineToRelative(-2.08f)
                    curveToRelative(-0.82f, 2.33f, -3.04f, 4.0f, -5.65f, 4.0f)
                    curveToRelative(-3.31f, 0.0f, -6.0f, -2.69f, -6.0f, -6.0f)
                    reflectiveCurveToRelative(2.69f, -6.0f, 6.0f, -6.0f)
                    curveToRelative(1.66f, 0.0f, 3.14f, 0.69f, 4.22f, 1.78f)
                    lineTo(13.0f, 11.0f)
                    horizontalLineToRelative(7.0f)
                    verticalLineTo(4.0f)
                    lineToRelative(-2.35f, 2.35f)
                    close()
                }
            }
        }
        val Restore: ImageVector by lazy {
            icon(name = "Restore") {
                iconPath {
                    moveTo(13.0f, 3.0f)
                    curveToRelative(-4.97f, 0.0f, -9.0f, 4.03f, -9.0f, 9.0f)
                    lineTo(1.0f, 12.0f)
                    lineToRelative(3.89f, 3.89f)
                    lineToRelative(0.07f, 0.14f)
                    lineTo(9.0f, 12.0f)
                    lineTo(6.0f, 12.0f)
                    curveToRelative(0.0f, -3.87f, 3.13f, -7.0f, 7.0f, -7.0f)
                    reflectiveCurveToRelative(7.0f, 3.13f, 7.0f, 7.0f)
                    reflectiveCurveToRelative(-3.13f, 7.0f, -7.0f, 7.0f)
                    curveToRelative(-1.93f, 0.0f, -3.68f, -0.79f, -4.94f, -2.06f)
                    lineToRelative(-1.42f, 1.42f)
                    curveTo(8.27f, 19.99f, 10.51f, 21.0f, 13.0f, 21.0f)
                    curveToRelative(4.97f, 0.0f, 9.0f, -4.03f, 9.0f, -9.0f)
                    reflectiveCurveToRelative(-4.03f, -9.0f, -9.0f, -9.0f)
                    close()
                    moveTo(12.0f, 8.0f)
                    verticalLineToRelative(5.0f)
                    lineToRelative(4.28f, 2.54f)
                    lineToRelative(0.72f, -1.21f)
                    lineToRelative(-3.5f, -2.08f)
                    lineTo(13.5f, 8.0f)
                    lineTo(12.0f, 8.0f)
                    close()
                }
            }
        }
        val Search: ImageVector by lazy {
            icon(name = "Search") {
                iconPath {
                    moveTo(15.5f, 14.0f)
                    horizontalLineToRelative(-0.79f)
                    lineToRelative(-0.28f, -0.27f)
                    curveTo(15.41f, 12.59f, 16.0f, 11.11f, 16.0f, 9.5f)
                    curveTo(16.0f, 5.91f, 13.09f, 3.0f, 9.5f, 3.0f)
                    reflectiveCurveTo(3.0f, 5.91f, 3.0f, 9.5f)
                    reflectiveCurveTo(5.91f, 16.0f, 9.5f, 16.0f)
                    curveToRelative(1.61f, 0.0f, 3.09f, -0.59f, 4.23f, -1.57f)
                    lineToRelative(0.27f, 0.28f)
                    verticalLineToRelative(0.79f)
                    lineToRelative(5.0f, 4.99f)
                    lineTo(20.49f, 19.0f)
                    lineToRelative(-4.99f, -5.0f)
                    close()
                    moveTo(9.5f, 14.0f)
                    curveTo(7.01f, 14.0f, 5.0f, 11.99f, 5.0f, 9.5f)
                    reflectiveCurveTo(7.01f, 5.0f, 9.5f, 5.0f)
                    reflectiveCurveTo(14.0f, 7.01f, 14.0f, 9.5f)
                    reflectiveCurveTo(11.99f, 14.0f, 9.5f, 14.0f)
                    close()
                }
            }
        }
        val SearchOff: ImageVector by lazy {
            icon(name = "SearchOff") {
                iconPath {
                    moveTo(15.5f, 14.0f)
                    horizontalLineToRelative(-0.79f)
                    lineToRelative(-0.28f, -0.27f)
                    curveTo(15.41f, 12.59f, 16.0f, 11.11f, 16.0f, 9.5f)
                    curveTo(16.0f, 5.91f, 13.09f, 3.0f, 9.5f, 3.0f)
                    curveTo(6.08f, 3.0f, 3.28f, 5.64f, 3.03f, 9.0f)
                    horizontalLineToRelative(2.02f)
                    curveTo(5.3f, 6.75f, 7.18f, 5.0f, 9.5f, 5.0f)
                    curveTo(11.99f, 5.0f, 14.0f, 7.01f, 14.0f, 9.5f)
                    reflectiveCurveTo(11.99f, 14.0f, 9.5f, 14.0f)
                    curveToRelative(-0.17f, 0.0f, -0.33f, -0.03f, -0.5f, -0.05f)
                    verticalLineToRelative(2.02f)
                    curveTo(9.17f, 15.99f, 9.33f, 16.0f, 9.5f, 16.0f)
                    curveToRelative(1.61f, 0.0f, 3.09f, -0.59f, 4.23f, -1.57f)
                    lineTo(14.0f, 14.71f)
                    verticalLineToRelative(0.79f)
                    lineToRelative(5.0f, 4.99f)
                    lineTo(20.49f, 19.0f)
                    lineTo(15.5f, 14.0f)
                    close()
                }
                iconPath {
                    moveTo(6.47f, 10.82f)
                    lineToRelative(-2.47f, 2.47f)
                    lineToRelative(-2.47f, -2.47f)
                    lineToRelative(-0.71f, 0.71f)
                    lineToRelative(2.47f, 2.47f)
                    lineToRelative(-2.47f, 2.47f)
                    lineToRelative(0.71f, 0.71f)
                    lineToRelative(2.47f, -2.47f)
                    lineToRelative(2.47f, 2.47f)
                    lineToRelative(0.71f, -0.71f)
                    lineToRelative(-2.47f, -2.47f)
                    lineToRelative(2.47f, -2.47f)
                    close()
                }
            }
        }
        val SelectAll: ImageVector by lazy {
            icon(name = "SelectAll") {
                iconPath {
                    moveTo(3.0f, 5.0f)
                    horizontalLineToRelative(2.0f)
                    lineTo(5.0f, 3.0f)
                    curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    close()
                    moveTo(3.0f, 13.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(-2.0f)
                    lineTo(3.0f, 11.0f)
                    verticalLineToRelative(2.0f)
                    close()
                    moveTo(7.0f, 21.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(-2.0f)
                    lineTo(7.0f, 19.0f)
                    verticalLineToRelative(2.0f)
                    close()
                    moveTo(3.0f, 9.0f)
                    horizontalLineToRelative(2.0f)
                    lineTo(5.0f, 7.0f)
                    lineTo(3.0f, 7.0f)
                    verticalLineToRelative(2.0f)
                    close()
                    moveTo(13.0f, 3.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(2.0f)
                    lineTo(13.0f, 3.0f)
                    close()
                    moveTo(19.0f, 3.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(2.0f)
                    curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
                    close()
                    moveTo(5.0f, 21.0f)
                    verticalLineToRelative(-2.0f)
                    lineTo(3.0f, 19.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    close()
                    moveTo(3.0f, 17.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(-2.0f)
                    lineTo(3.0f, 15.0f)
                    verticalLineToRelative(2.0f)
                    close()
                    moveTo(9.0f, 3.0f)
                    lineTo(7.0f, 3.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(2.0f)
                    lineTo(9.0f, 3.0f)
                    close()
                    moveTo(11.0f, 21.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(-2.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(2.0f)
                    close()
                    moveTo(19.0f, 13.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(-2.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(2.0f)
                    close()
                    moveTo(19.0f, 21.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(2.0f)
                    close()
                    moveTo(19.0f, 9.0f)
                    horizontalLineToRelative(2.0f)
                    lineTo(21.0f, 7.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(2.0f)
                    close()
                    moveTo(19.0f, 17.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(-2.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(2.0f)
                    close()
                    moveTo(15.0f, 21.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(-2.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(2.0f)
                    close()
                    moveTo(15.0f, 5.0f)
                    horizontalLineToRelative(2.0f)
                    lineTo(17.0f, 3.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(2.0f)
                    close()
                    moveTo(7.0f, 17.0f)
                    horizontalLineToRelative(10.0f)
                    lineTo(17.0f, 7.0f)
                    lineTo(7.0f, 7.0f)
                    verticalLineToRelative(10.0f)
                    close()
                    moveTo(9.0f, 9.0f)
                    horizontalLineToRelative(6.0f)
                    verticalLineToRelative(6.0f)
                    lineTo(9.0f, 15.0f)
                    lineTo(9.0f, 9.0f)
                    close()
                }
            }
        }
        val Settings: ImageVector by lazy {
            icon(name = "Settings") {
                iconPath {
                    moveTo(19.14f, 12.94f)
                    curveToRelative(0.04f, -0.3f, 0.06f, -0.61f, 0.06f, -0.94f)
                    curveToRelative(0.0f, -0.32f, -0.02f, -0.64f, -0.07f, -0.94f)
                    lineToRelative(2.03f, -1.58f)
                    curveToRelative(0.18f, -0.14f, 0.23f, -0.41f, 0.12f, -0.61f)
                    lineToRelative(-1.92f, -3.32f)
                    curveToRelative(-0.12f, -0.22f, -0.37f, -0.29f, -0.59f, -0.22f)
                    lineToRelative(-2.39f, 0.96f)
                    curveToRelative(-0.5f, -0.38f, -1.03f, -0.7f, -1.62f, -0.94f)
                    lineTo(14.4f, 2.81f)
                    curveToRelative(-0.04f, -0.24f, -0.24f, -0.41f, -0.48f, -0.41f)
                    horizontalLineToRelative(-3.84f)
                    curveToRelative(-0.24f, 0.0f, -0.43f, 0.17f, -0.47f, 0.41f)
                    lineTo(9.25f, 5.35f)
                    curveTo(8.66f, 5.59f, 8.12f, 5.92f, 7.63f, 6.29f)
                    lineTo(5.24f, 5.33f)
                    curveToRelative(-0.22f, -0.08f, -0.47f, 0.0f, -0.59f, 0.22f)
                    lineTo(2.74f, 8.87f)
                    curveTo(2.62f, 9.08f, 2.66f, 9.34f, 2.86f, 9.48f)
                    lineToRelative(2.03f, 1.58f)
                    curveTo(4.84f, 11.36f, 4.8f, 11.69f, 4.8f, 12.0f)
                    reflectiveCurveToRelative(0.02f, 0.64f, 0.07f, 0.94f)
                    lineToRelative(-2.03f, 1.58f)
                    curveToRelative(-0.18f, 0.14f, -0.23f, 0.41f, -0.12f, 0.61f)
                    lineToRelative(1.92f, 3.32f)
                    curveToRelative(0.12f, 0.22f, 0.37f, 0.29f, 0.59f, 0.22f)
                    lineToRelative(2.39f, -0.96f)
                    curveToRelative(0.5f, 0.38f, 1.03f, 0.7f, 1.62f, 0.94f)
                    lineToRelative(0.36f, 2.54f)
                    curveToRelative(0.05f, 0.24f, 0.24f, 0.41f, 0.48f, 0.41f)
                    horizontalLineToRelative(3.84f)
                    curveToRelative(0.24f, 0.0f, 0.44f, -0.17f, 0.47f, -0.41f)
                    lineToRelative(0.36f, -2.54f)
                    curveToRelative(0.59f, -0.24f, 1.13f, -0.56f, 1.62f, -0.94f)
                    lineToRelative(2.39f, 0.96f)
                    curveToRelative(0.22f, 0.08f, 0.47f, 0.0f, 0.59f, -0.22f)
                    lineToRelative(1.92f, -3.32f)
                    curveToRelative(0.12f, -0.22f, 0.07f, -0.47f, -0.12f, -0.61f)
                    lineTo(19.14f, 12.94f)
                    close()
                    moveTo(12.0f, 15.6f)
                    curveToRelative(-1.98f, 0.0f, -3.6f, -1.62f, -3.6f, -3.6f)
                    reflectiveCurveToRelative(1.62f, -3.6f, 3.6f, -3.6f)
                    reflectiveCurveToRelative(3.6f, 1.62f, 3.6f, 3.6f)
                    reflectiveCurveTo(13.98f, 15.6f, 12.0f, 15.6f)
                    close()
                }
            }
        }
        val Share: ImageVector by lazy {
            icon(name = "Share") {
                iconPath {
                    moveTo(18.0f, 16.08f)
                    curveToRelative(-0.76f, 0.0f, -1.44f, 0.3f, -1.96f, 0.77f)
                    lineTo(8.91f, 12.7f)
                    curveToRelative(0.05f, -0.23f, 0.09f, -0.46f, 0.09f, -0.7f)
                    reflectiveCurveToRelative(-0.04f, -0.47f, -0.09f, -0.7f)
                    lineToRelative(7.05f, -4.11f)
                    curveToRelative(0.54f, 0.5f, 1.25f, 0.81f, 2.04f, 0.81f)
                    curveToRelative(1.66f, 0.0f, 3.0f, -1.34f, 3.0f, -3.0f)
                    reflectiveCurveToRelative(-1.34f, -3.0f, -3.0f, -3.0f)
                    reflectiveCurveToRelative(-3.0f, 1.34f, -3.0f, 3.0f)
                    curveToRelative(0.0f, 0.24f, 0.04f, 0.47f, 0.09f, 0.7f)
                    lineTo(8.04f, 9.81f)
                    curveTo(7.5f, 9.31f, 6.79f, 9.0f, 6.0f, 9.0f)
                    curveToRelative(-1.66f, 0.0f, -3.0f, 1.34f, -3.0f, 3.0f)
                    reflectiveCurveToRelative(1.34f, 3.0f, 3.0f, 3.0f)
                    curveToRelative(0.79f, 0.0f, 1.5f, -0.31f, 2.04f, -0.81f)
                    lineToRelative(7.12f, 4.16f)
                    curveToRelative(-0.05f, 0.21f, -0.08f, 0.43f, -0.08f, 0.65f)
                    curveToRelative(0.0f, 1.61f, 1.31f, 2.92f, 2.92f, 2.92f)
                    curveToRelative(1.61f, 0.0f, 2.92f, -1.31f, 2.92f, -2.92f)
                    reflectiveCurveToRelative(-1.31f, -2.92f, -2.92f, -2.92f)
                    close()
                }
            }
        }
        val Speed: ImageVector by lazy {
            icon(name = "Speed") {
                iconPath {
                    moveTo(20.38f, 8.57f)
                    lineToRelative(-1.23f, 1.85f)
                    arcToRelative(8.0f, 8.0f, 0.0f, false, true, -0.22f, 7.58f)
                    lineTo(5.07f, 18.0f)
                    arcTo(8.0f, 8.0f, 0.0f, false, true, 15.58f, 6.85f)
                    lineToRelative(1.85f, -1.23f)
                    arcTo(10.0f, 10.0f, 0.0f, false, false, 3.35f, 19.0f)
                    arcToRelative(2.0f, 2.0f, 0.0f, false, false, 1.72f, 1.0f)
                    horizontalLineToRelative(13.85f)
                    arcToRelative(2.0f, 2.0f, 0.0f, false, false, 1.74f, -1.0f)
                    arcToRelative(10.0f, 10.0f, 0.0f, false, false, -0.27f, -10.44f)
                    close()
                    moveTo(10.59f, 15.41f)
                    arcToRelative(2.0f, 2.0f, 0.0f, false, false, 2.83f, 0.0f)
                    lineToRelative(5.66f, -8.49f)
                    lineToRelative(-8.49f, 5.66f)
                    arcToRelative(2.0f, 2.0f, 0.0f, false, false, 0.0f, 2.83f)
                    close()
                }
            }
        }
        val Star: ImageVector by lazy {
            icon(name = "Star") {
                iconPath {
                    moveTo(12.0f, 17.27f)
                    lineTo(18.18f, 21.0f)
                    lineToRelative(-1.64f, -7.03f)
                    lineTo(22.0f, 9.24f)
                    lineToRelative(-7.19f, -0.61f)
                    lineTo(12.0f, 2.0f)
                    lineTo(9.19f, 8.63f)
                    lineTo(2.0f, 9.24f)
                    lineToRelative(5.46f, 4.73f)
                    lineTo(5.82f, 21.0f)
                    close()
                }
            }
        }
        val StarOutline: ImageVector by lazy {
            icon(name = "StarOutline") {
                iconPath {
                    moveTo(22.0f, 9.24f)
                    lineToRelative(-7.19f, -0.62f)
                    lineTo(12.0f, 2.0f)
                    lineTo(9.19f, 8.63f)
                    lineTo(2.0f, 9.24f)
                    lineToRelative(5.46f, 4.73f)
                    lineTo(5.82f, 21.0f)
                    lineTo(12.0f, 17.27f)
                    lineTo(18.18f, 21.0f)
                    lineToRelative(-1.63f, -7.03f)
                    lineTo(22.0f, 9.24f)
                    close()
                    moveTo(12.0f, 15.4f)
                    lineToRelative(-3.76f, 2.27f)
                    lineToRelative(1.0f, -4.28f)
                    lineToRelative(-3.32f, -2.88f)
                    lineToRelative(4.38f, -0.38f)
                    lineTo(12.0f, 6.1f)
                    lineToRelative(1.71f, 4.04f)
                    lineToRelative(4.38f, 0.38f)
                    lineToRelative(-3.32f, 2.88f)
                    lineToRelative(1.0f, 4.28f)
                    lineTo(12.0f, 15.4f)
                    close()
                }
            }
        }
        val Storage: ImageVector by lazy {
            icon(name = "Storage") {
                iconPath {
                    moveTo(2.0f, 20.0f)
                    horizontalLineToRelative(20.0f)
                    verticalLineToRelative(-4.0f)
                    lineTo(2.0f, 16.0f)
                    verticalLineToRelative(4.0f)
                    close()
                    moveTo(4.0f, 17.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(2.0f)
                    lineTo(4.0f, 19.0f)
                    verticalLineToRelative(-2.0f)
                    close()
                    moveTo(2.0f, 4.0f)
                    verticalLineToRelative(4.0f)
                    horizontalLineToRelative(20.0f)
                    lineTo(22.0f, 4.0f)
                    lineTo(2.0f, 4.0f)
                    close()
                    moveTo(6.0f, 7.0f)
                    lineTo(4.0f, 7.0f)
                    lineTo(4.0f, 5.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(2.0f)
                    close()
                    moveTo(2.0f, 14.0f)
                    horizontalLineToRelative(20.0f)
                    verticalLineToRelative(-4.0f)
                    lineTo(2.0f, 10.0f)
                    verticalLineToRelative(4.0f)
                    close()
                    moveTo(4.0f, 11.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(2.0f)
                    lineTo(4.0f, 13.0f)
                    verticalLineToRelative(-2.0f)
                    close()
                }
            }
        }
        val SwapHoriz: ImageVector by lazy {
            icon(name = "SwapHoriz") {
                iconPath {
                    moveTo(6.99f, 11.0f)
                    lineTo(3.0f, 15.0f)
                    lineToRelative(3.99f, 4.0f)
                    verticalLineToRelative(-3.0f)
                    horizontalLineTo(14.0f)
                    verticalLineToRelative(-2.0f)
                    horizontalLineTo(6.99f)
                    verticalLineToRelative(-3.0f)
                    close()
                    moveTo(21.0f, 9.0f)
                    lineToRelative(-3.99f, -4.0f)
                    verticalLineToRelative(3.0f)
                    horizontalLineTo(10.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(7.01f)
                    verticalLineToRelative(3.0f)
                    lineTo(21.0f, 9.0f)
                    close()
                }
            }
        }
        val VideoLibrary: ImageVector by lazy {
            icon(name = "VideoLibrary") {
                iconPath {
                    moveTo(4.0f, 6.0f)
                    lineTo(2.0f, 6.0f)
                    verticalLineToRelative(14.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(14.0f)
                    verticalLineToRelative(-2.0f)
                    lineTo(4.0f, 20.0f)
                    lineTo(4.0f, 6.0f)
                    close()
                    moveTo(20.0f, 2.0f)
                    lineTo(8.0f, 2.0f)
                    curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    verticalLineToRelative(12.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(12.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    lineTo(22.0f, 4.0f)
                    curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
                    close()
                    moveTo(12.0f, 14.5f)
                    verticalLineToRelative(-9.0f)
                    lineToRelative(6.0f, 4.5f)
                    lineToRelative(-6.0f, 4.5f)
                    close()
                }
            }
        }
        val Videocam: ImageVector by lazy {
            icon(name = "Videocam") {
                iconPath {
                    moveTo(17.0f, 10.5f)
                    verticalLineTo(7.0f)
                    curveToRelative(0.0f, -0.55f, -0.45f, -1.0f, -1.0f, -1.0f)
                    horizontalLineTo(4.0f)
                    curveToRelative(-0.55f, 0.0f, -1.0f, 0.45f, -1.0f, 1.0f)
                    verticalLineToRelative(10.0f)
                    curveToRelative(0.0f, 0.55f, 0.45f, 1.0f, 1.0f, 1.0f)
                    horizontalLineToRelative(12.0f)
                    curveToRelative(0.55f, 0.0f, 1.0f, -0.45f, 1.0f, -1.0f)
                    verticalLineToRelative(-3.5f)
                    lineToRelative(4.0f, 4.0f)
                    verticalLineToRelative(-11.0f)
                    lineToRelative(-4.0f, 4.0f)
                    close()
                }
            }
        }
        val VisibilityOff: ImageVector by lazy {
            icon(name = "VisibilityOff") {
                iconPath {
                    moveTo(12.0f, 7.0f)
                    curveToRelative(2.76f, 0.0f, 5.0f, 2.24f, 5.0f, 5.0f)
                    curveToRelative(0.0f, 0.65f, -0.13f, 1.26f, -0.36f, 1.83f)
                    lineToRelative(2.92f, 2.92f)
                    curveToRelative(1.51f, -1.26f, 2.7f, -2.89f, 3.43f, -4.75f)
                    curveToRelative(-1.73f, -4.39f, -6.0f, -7.5f, -11.0f, -7.5f)
                    curveToRelative(-1.4f, 0.0f, -2.74f, 0.25f, -3.98f, 0.7f)
                    lineToRelative(2.16f, 2.16f)
                    curveTo(10.74f, 7.13f, 11.35f, 7.0f, 12.0f, 7.0f)
                    close()
                    moveTo(2.0f, 4.27f)
                    lineToRelative(2.28f, 2.28f)
                    lineToRelative(0.46f, 0.46f)
                    curveTo(3.08f, 8.3f, 1.78f, 10.02f, 1.0f, 12.0f)
                    curveToRelative(1.73f, 4.39f, 6.0f, 7.5f, 11.0f, 7.5f)
                    curveToRelative(1.55f, 0.0f, 3.03f, -0.3f, 4.38f, -0.84f)
                    lineToRelative(0.42f, 0.42f)
                    lineTo(19.73f, 22.0f)
                    lineTo(21.0f, 20.73f)
                    lineTo(3.27f, 3.0f)
                    lineTo(2.0f, 4.27f)
                    close()
                    moveTo(7.53f, 9.8f)
                    lineToRelative(1.55f, 1.55f)
                    curveToRelative(-0.05f, 0.21f, -0.08f, 0.43f, -0.08f, 0.65f)
                    curveToRelative(0.0f, 1.66f, 1.34f, 3.0f, 3.0f, 3.0f)
                    curveToRelative(0.22f, 0.0f, 0.44f, -0.03f, 0.65f, -0.08f)
                    lineToRelative(1.55f, 1.55f)
                    curveToRelative(-0.67f, 0.33f, -1.41f, 0.53f, -2.2f, 0.53f)
                    curveToRelative(-2.76f, 0.0f, -5.0f, -2.24f, -5.0f, -5.0f)
                    curveToRelative(0.0f, -0.79f, 0.2f, -1.53f, 0.53f, -2.2f)
                    close()
                    moveTo(11.84f, 9.02f)
                    lineToRelative(3.15f, 3.15f)
                    lineToRelative(0.02f, -0.16f)
                    curveToRelative(0.0f, -1.66f, -1.34f, -3.0f, -3.0f, -3.0f)
                    lineToRelative(-0.17f, 0.01f)
                    close()
                }
            }
        }
        val Warning: ImageVector by lazy {
            icon(name = "Warning") {
                iconPath {
                    moveTo(1.0f, 21.0f)
                    horizontalLineToRelative(22.0f)
                    lineTo(12.0f, 2.0f)
                    lineTo(1.0f, 21.0f)
                    close()
                    moveTo(13.0f, 18.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(-2.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(2.0f)
                    close()
                    moveTo(13.0f, 14.0f)
                    horizontalLineToRelative(-2.0f)
                    verticalLineToRelative(-4.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(4.0f)
                    close()
                }
            }
        }
    }

    object Outlined {
        val Cached: ImageVector by lazy {
            icon(name = "Cached") {
                iconPath {
                    moveTo(19.0f, 8.0f)
                    lineToRelative(-4.0f, 4.0f)
                    horizontalLineToRelative(3.0f)
                    curveToRelative(0.0f, 3.31f, -2.69f, 6.0f, -6.0f, 6.0f)
                    curveToRelative(-1.01f, 0.0f, -1.97f, -0.25f, -2.8f, -0.7f)
                    lineToRelative(-1.46f, 1.46f)
                    curveTo(8.97f, 19.54f, 10.43f, 20.0f, 12.0f, 20.0f)
                    curveToRelative(4.42f, 0.0f, 8.0f, -3.58f, 8.0f, -8.0f)
                    horizontalLineToRelative(3.0f)
                    lineToRelative(-4.0f, -4.0f)
                    close()
                    moveTo(6.0f, 12.0f)
                    curveToRelative(0.0f, -3.31f, 2.69f, -6.0f, 6.0f, -6.0f)
                    curveToRelative(1.01f, 0.0f, 1.97f, 0.25f, 2.8f, 0.7f)
                    lineToRelative(1.46f, -1.46f)
                    curveTo(15.03f, 4.46f, 13.57f, 4.0f, 12.0f, 4.0f)
                    curveToRelative(-4.42f, 0.0f, -8.0f, 3.58f, -8.0f, 8.0f)
                    horizontalLineTo(1.0f)
                    lineToRelative(4.0f, 4.0f)
                    lineToRelative(4.0f, -4.0f)
                    horizontalLineTo(6.0f)
                    close()
                }
            }
        }
        val ContentCopy: ImageVector by lazy {
            icon(name = "ContentCopy") {
                iconPath {
                    moveTo(16.0f, 1.0f)
                    lineTo(4.0f, 1.0f)
                    curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    verticalLineToRelative(14.0f)
                    horizontalLineToRelative(2.0f)
                    lineTo(4.0f, 3.0f)
                    horizontalLineToRelative(12.0f)
                    lineTo(16.0f, 1.0f)
                    close()
                    moveTo(19.0f, 5.0f)
                    lineTo(8.0f, 5.0f)
                    curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    verticalLineToRelative(14.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(11.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    lineTo(21.0f, 7.0f)
                    curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
                    close()
                    moveTo(19.0f, 21.0f)
                    lineTo(8.0f, 21.0f)
                    lineTo(8.0f, 7.0f)
                    horizontalLineToRelative(11.0f)
                    verticalLineToRelative(14.0f)
                    close()
                }
            }
        }
        val DeleteSweep: ImageVector by lazy {
            icon(name = "DeleteSweep") {
                iconPath {
                    moveTo(15.0f, 16.0f)
                    horizontalLineToRelative(4.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(-4.0f)
                    close()
                    moveTo(15.0f, 8.0f)
                    horizontalLineToRelative(7.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(-7.0f)
                    close()
                    moveTo(15.0f, 12.0f)
                    horizontalLineToRelative(6.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(-6.0f)
                    close()
                    moveTo(3.0f, 18.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(6.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    lineTo(13.0f, 8.0f)
                    lineTo(3.0f, 8.0f)
                    verticalLineToRelative(10.0f)
                    close()
                    moveTo(5.0f, 10.0f)
                    horizontalLineToRelative(6.0f)
                    verticalLineToRelative(8.0f)
                    lineTo(5.0f, 18.0f)
                    verticalLineToRelative(-8.0f)
                    close()
                    moveTo(10.0f, 4.0f)
                    lineTo(6.0f, 4.0f)
                    lineTo(5.0f, 5.0f)
                    lineTo(2.0f, 5.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(12.0f)
                    lineTo(14.0f, 5.0f)
                    horizontalLineToRelative(-3.0f)
                    close()
                }
            }
        }
        val PhotoLibrary: ImageVector by lazy {
            icon(name = "PhotoLibrary") {
                iconPath {
                    moveTo(20.0f, 4.0f)
                    verticalLineToRelative(12.0f)
                    lineTo(8.0f, 16.0f)
                    lineTo(8.0f, 4.0f)
                    horizontalLineToRelative(12.0f)
                    moveToRelative(0.0f, -2.0f)
                    lineTo(8.0f, 2.0f)
                    curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                    verticalLineToRelative(12.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(12.0f)
                    curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                    lineTo(22.0f, 4.0f)
                    curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
                    close()
                    moveTo(11.5f, 11.67f)
                    lineToRelative(1.69f, 2.26f)
                    lineToRelative(2.48f, -3.1f)
                    lineTo(19.0f, 15.0f)
                    lineTo(9.0f, 15.0f)
                    close()
                    moveTo(2.0f, 6.0f)
                    verticalLineToRelative(14.0f)
                    curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                    horizontalLineToRelative(14.0f)
                    verticalLineToRelative(-2.0f)
                    lineTo(4.0f, 20.0f)
                    lineTo(4.0f, 6.0f)
                    lineTo(2.0f, 6.0f)
                    close()
                }
            }
        }
        val ViewModule: ImageVector by lazy {
            icon(name = "ViewModule") {
                iconPath {
                    moveTo(3.0f, 5.0f)
                    verticalLineToRelative(14.0f)
                    horizontalLineToRelative(18.0f)
                    verticalLineTo(5.0f)
                    horizontalLineTo(3.0f)
                    close()
                    moveTo(19.0f, 11.0f)
                    horizontalLineToRelative(-3.33f)
                    verticalLineTo(7.0f)
                    horizontalLineTo(19.0f)
                    verticalLineTo(11.0f)
                    close()
                    moveTo(13.67f, 11.0f)
                    horizontalLineToRelative(-3.33f)
                    verticalLineTo(7.0f)
                    horizontalLineToRelative(3.33f)
                    verticalLineTo(11.0f)
                    close()
                    moveTo(8.33f, 7.0f)
                    verticalLineToRelative(4.0f)
                    horizontalLineTo(5.0f)
                    verticalLineTo(7.0f)
                    horizontalLineTo(8.33f)
                    close()
                    moveTo(5.0f, 17.0f)
                    verticalLineToRelative(-4.0f)
                    horizontalLineToRelative(3.33f)
                    verticalLineToRelative(4.0f)
                    horizontalLineTo(5.0f)
                    close()
                    moveTo(10.33f, 17.0f)
                    verticalLineToRelative(-4.0f)
                    horizontalLineToRelative(3.33f)
                    verticalLineToRelative(4.0f)
                    horizontalLineTo(10.33f)
                    close()
                    moveTo(15.67f, 17.0f)
                    verticalLineToRelative(-4.0f)
                    horizontalLineTo(19.0f)
                    verticalLineToRelative(4.0f)
                    horizontalLineTo(15.67f)
                    close()
                }
            }
        }
        val ZoomIn: ImageVector by lazy {
            icon(name = "ZoomIn") {
                iconPath {
                    moveTo(15.5f, 14.0f)
                    horizontalLineToRelative(-0.79f)
                    lineToRelative(-0.28f, -0.27f)
                    curveTo(15.41f, 12.59f, 16.0f, 11.11f, 16.0f, 9.5f)
                    curveTo(16.0f, 5.91f, 13.09f, 3.0f, 9.5f, 3.0f)
                    reflectiveCurveTo(3.0f, 5.91f, 3.0f, 9.5f)
                    reflectiveCurveTo(5.91f, 16.0f, 9.5f, 16.0f)
                    curveToRelative(1.61f, 0.0f, 3.09f, -0.59f, 4.23f, -1.57f)
                    lineToRelative(0.27f, 0.28f)
                    verticalLineToRelative(0.79f)
                    lineToRelative(5.0f, 4.99f)
                    lineTo(20.49f, 19.0f)
                    lineToRelative(-4.99f, -5.0f)
                    close()
                    moveTo(9.5f, 14.0f)
                    curveTo(7.01f, 14.0f, 5.0f, 11.99f, 5.0f, 9.5f)
                    reflectiveCurveTo(7.01f, 5.0f, 9.5f, 5.0f)
                    reflectiveCurveTo(14.0f, 7.01f, 14.0f, 9.5f)
                    reflectiveCurveTo(11.99f, 14.0f, 9.5f, 14.0f)
                    close()
                    moveTo(10.0f, 7.0f)
                    lineTo(9.0f, 7.0f)
                    verticalLineToRelative(2.0f)
                    lineTo(7.0f, 9.0f)
                    verticalLineToRelative(1.0f)
                    horizontalLineToRelative(2.0f)
                    verticalLineToRelative(2.0f)
                    horizontalLineToRelative(1.0f)
                    verticalLineToRelative(-2.0f)
                    horizontalLineToRelative(2.0f)
                    lineTo(12.0f, 9.0f)
                    horizontalLineToRelative(-2.0f)
                    close()
                }
            }
        }
    }

    object AutoMirrored {
        object Filled {
            val ArrowBack: ImageVector by lazy {
                icon(name = "ArrowBack", autoMirror = true) {
                    iconPath {
                        moveTo(20.0f, 11.0f)
                        horizontalLineTo(7.83f)
                        lineToRelative(5.59f, -5.59f)
                        lineTo(12.0f, 4.0f)
                        lineToRelative(-8.0f, 8.0f)
                        lineToRelative(8.0f, 8.0f)
                        lineToRelative(1.41f, -1.41f)
                        lineTo(7.83f, 13.0f)
                        horizontalLineTo(20.0f)
                        verticalLineToRelative(-2.0f)
                        close()
                    }
                }
            }
            val ArrowForwardIos: ImageVector by lazy {
                icon(name = "ArrowForwardIos", autoMirror = true) {
                    iconPath {
                        moveTo(6.23f, 20.23f)
                        lineToRelative(1.77f, 1.77f)
                        lineToRelative(10.0f, -10.0f)
                        lineToRelative(-10.0f, -10.0f)
                        lineToRelative(-1.77f, 1.77f)
                        lineToRelative(8.23f, 8.23f)
                        close()
                    }
                }
            }
            val DriveFileMove: ImageVector by lazy {
                icon(name = "DriveFileMove", autoMirror = true) {
                    iconPath {
                        moveTo(20.0f, 6.0f)
                        horizontalLineToRelative(-8.0f)
                        lineToRelative(-2.0f, -2.0f)
                        lineTo(4.0f, 4.0f)
                        curveToRelative(-1.1f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                        verticalLineToRelative(12.0f)
                        curveToRelative(0.0f, 1.1f, 0.9f, 2.0f, 2.0f, 2.0f)
                        horizontalLineToRelative(16.0f)
                        curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                        lineTo(22.0f, 8.0f)
                        curveToRelative(0.0f, -1.1f, -0.9f, -2.0f, -2.0f, -2.0f)
                        close()
                        moveTo(14.0f, 18.0f)
                        verticalLineToRelative(-3.0f)
                        horizontalLineToRelative(-4.0f)
                        verticalLineToRelative(-4.0f)
                        horizontalLineToRelative(4.0f)
                        lineTo(14.0f, 8.0f)
                        lineToRelative(5.0f, 5.0f)
                        lineToRelative(-5.0f, 5.0f)
                        close()
                    }
                }
            }
            val List: ImageVector by lazy {
                icon(name = "List", autoMirror = true) {
                    iconPath {
                        moveTo(3.0f, 13.0f)
                        horizontalLineToRelative(2.0f)
                        verticalLineToRelative(-2.0f)
                        lineTo(3.0f, 11.0f)
                        verticalLineToRelative(2.0f)
                        close()
                        moveTo(3.0f, 17.0f)
                        horizontalLineToRelative(2.0f)
                        verticalLineToRelative(-2.0f)
                        lineTo(3.0f, 15.0f)
                        verticalLineToRelative(2.0f)
                        close()
                        moveTo(3.0f, 9.0f)
                        horizontalLineToRelative(2.0f)
                        lineTo(5.0f, 7.0f)
                        lineTo(3.0f, 7.0f)
                        verticalLineToRelative(2.0f)
                        close()
                        moveTo(7.0f, 13.0f)
                        horizontalLineToRelative(14.0f)
                        verticalLineToRelative(-2.0f)
                        lineTo(7.0f, 11.0f)
                        verticalLineToRelative(2.0f)
                        close()
                        moveTo(7.0f, 17.0f)
                        horizontalLineToRelative(14.0f)
                        verticalLineToRelative(-2.0f)
                        lineTo(7.0f, 15.0f)
                        verticalLineToRelative(2.0f)
                        close()
                        moveTo(7.0f, 7.0f)
                        verticalLineToRelative(2.0f)
                        horizontalLineToRelative(14.0f)
                        lineTo(21.0f, 7.0f)
                        lineTo(7.0f, 7.0f)
                        close()
                    }
                }
            }
            val OpenInNew: ImageVector by lazy {
                icon(name = "OpenInNew", autoMirror = true) {
                    iconPath {
                        moveTo(19.0f, 19.0f)
                        horizontalLineTo(5.0f)
                        verticalLineTo(5.0f)
                        horizontalLineToRelative(7.0f)
                        verticalLineTo(3.0f)
                        horizontalLineTo(5.0f)
                        curveToRelative(-1.11f, 0.0f, -2.0f, 0.9f, -2.0f, 2.0f)
                        verticalLineToRelative(14.0f)
                        curveToRelative(0.0f, 1.1f, 0.89f, 2.0f, 2.0f, 2.0f)
                        horizontalLineToRelative(14.0f)
                        curveToRelative(1.1f, 0.0f, 2.0f, -0.9f, 2.0f, -2.0f)
                        verticalLineToRelative(-7.0f)
                        horizontalLineToRelative(-2.0f)
                        verticalLineToRelative(7.0f)
                        close()
                        moveTo(14.0f, 3.0f)
                        verticalLineToRelative(2.0f)
                        horizontalLineToRelative(3.59f)
                        lineToRelative(-9.83f, 9.83f)
                        lineToRelative(1.41f, 1.41f)
                        lineTo(19.0f, 6.41f)
                        verticalLineTo(10.0f)
                        horizontalLineToRelative(2.0f)
                        verticalLineTo(3.0f)
                        horizontalLineToRelative(-7.0f)
                        close()
                    }
                }
            }
            val Redo: ImageVector by lazy {
                icon(name = "Redo", autoMirror = true) {
                    iconPath {
                        moveTo(18.4f, 10.6f)
                        curveTo(16.55f, 8.99f, 14.15f, 8.0f, 11.5f, 8.0f)
                        curveToRelative(-4.65f, 0.0f, -8.58f, 3.03f, -9.96f, 7.22f)
                        lineTo(3.9f, 16.0f)
                        curveToRelative(1.05f, -3.19f, 4.05f, -5.5f, 7.6f, -5.5f)
                        curveToRelative(1.95f, 0.0f, 3.73f, 0.72f, 5.12f, 1.88f)
                        lineTo(13.0f, 16.0f)
                        horizontalLineToRelative(9.0f)
                        verticalLineTo(7.0f)
                        lineToRelative(-3.6f, 3.6f)
                        close()
                    }
                }
            }
            val Sort: ImageVector by lazy {
                icon(name = "Sort", autoMirror = true) {
                    iconPath {
                        moveTo(3.0f, 18.0f)
                        horizontalLineToRelative(6.0f)
                        verticalLineToRelative(-2.0f)
                        lineTo(3.0f, 16.0f)
                        verticalLineToRelative(2.0f)
                        close()
                        moveTo(3.0f, 6.0f)
                        verticalLineToRelative(2.0f)
                        horizontalLineToRelative(18.0f)
                        lineTo(21.0f, 6.0f)
                        lineTo(3.0f, 6.0f)
                        close()
                        moveTo(3.0f, 13.0f)
                        horizontalLineToRelative(12.0f)
                        verticalLineToRelative(-2.0f)
                        lineTo(3.0f, 11.0f)
                        verticalLineToRelative(2.0f)
                        close()
                    }
                }
            }
            val Undo: ImageVector by lazy {
                icon(name = "Undo", autoMirror = true) {
                    iconPath {
                        moveTo(12.5f, 8.0f)
                        curveToRelative(-2.65f, 0.0f, -5.05f, 0.99f, -6.9f, 2.6f)
                        lineTo(2.0f, 7.0f)
                        verticalLineToRelative(9.0f)
                        horizontalLineToRelative(9.0f)
                        lineToRelative(-3.62f, -3.62f)
                        curveToRelative(1.39f, -1.16f, 3.16f, -1.88f, 5.12f, -1.88f)
                        curveToRelative(3.54f, 0.0f, 6.55f, 2.31f, 7.6f, 5.5f)
                        lineToRelative(2.37f, -0.78f)
                        curveTo(21.08f, 11.03f, 17.15f, 8.0f, 12.5f, 8.0f)
                        close()
                    }
                }
            }
            val VolumeOff: ImageVector by lazy {
                icon(name = "VolumeOff", autoMirror = true) {
                    iconPath {
                        moveTo(16.5f, 12.0f)
                        curveToRelative(0.0f, -1.77f, -1.02f, -3.29f, -2.5f, -4.03f)
                        verticalLineToRelative(2.21f)
                        lineToRelative(2.45f, 2.45f)
                        curveToRelative(0.03f, -0.2f, 0.05f, -0.41f, 0.05f, -0.63f)
                        close()
                        moveTo(19.0f, 12.0f)
                        curveToRelative(0.0f, 0.94f, -0.2f, 1.82f, -0.54f, 2.64f)
                        lineToRelative(1.51f, 1.51f)
                        curveTo(20.63f, 14.91f, 21.0f, 13.5f, 21.0f, 12.0f)
                        curveToRelative(0.0f, -4.28f, -2.99f, -7.86f, -7.0f, -8.77f)
                        verticalLineToRelative(2.06f)
                        curveToRelative(2.89f, 0.86f, 5.0f, 3.54f, 5.0f, 6.71f)
                        close()
                        moveTo(4.27f, 3.0f)
                        lineTo(3.0f, 4.27f)
                        lineTo(7.73f, 9.0f)
                        lineTo(3.0f, 9.0f)
                        verticalLineToRelative(6.0f)
                        horizontalLineToRelative(4.0f)
                        lineToRelative(5.0f, 5.0f)
                        verticalLineToRelative(-6.73f)
                        lineToRelative(4.25f, 4.25f)
                        curveToRelative(-0.67f, 0.52f, -1.42f, 0.93f, -2.25f, 1.18f)
                        verticalLineToRelative(2.06f)
                        curveToRelative(1.38f, -0.31f, 2.63f, -0.95f, 3.69f, -1.81f)
                        lineTo(19.73f, 21.0f)
                        lineTo(21.0f, 19.73f)
                        lineToRelative(-9.0f, -9.0f)
                        lineTo(4.27f, 3.0f)
                        close()
                        moveTo(12.0f, 4.0f)
                        lineTo(9.91f, 6.09f)
                        lineTo(12.0f, 8.18f)
                        lineTo(12.0f, 4.0f)
                        close()
                    }
                }
            }
            val VolumeUp: ImageVector by lazy {
                icon(name = "VolumeUp", autoMirror = true) {
                    iconPath {
                        moveTo(3.0f, 9.0f)
                        verticalLineToRelative(6.0f)
                        horizontalLineToRelative(4.0f)
                        lineToRelative(5.0f, 5.0f)
                        lineTo(12.0f, 4.0f)
                        lineTo(7.0f, 9.0f)
                        lineTo(3.0f, 9.0f)
                        close()
                        moveTo(16.5f, 12.0f)
                        curveToRelative(0.0f, -1.77f, -1.02f, -3.29f, -2.5f, -4.03f)
                        verticalLineToRelative(8.05f)
                        curveToRelative(1.48f, -0.73f, 2.5f, -2.25f, 2.5f, -4.02f)
                        close()
                        moveTo(14.0f, 3.23f)
                        verticalLineToRelative(2.06f)
                        curveToRelative(2.89f, 0.86f, 5.0f, 3.54f, 5.0f, 6.71f)
                        reflectiveCurveToRelative(-2.11f, 5.85f, -5.0f, 6.71f)
                        verticalLineToRelative(2.06f)
                        curveToRelative(4.01f, -0.91f, 7.0f, -4.49f, 7.0f, -8.77f)
                        reflectiveCurveToRelative(-2.99f, -7.86f, -7.0f, -8.77f)
                        close()
                    }
                }
            }
        }

        object Outlined {
            val ViewList: ImageVector by lazy {
                icon(name = "ViewList", autoMirror = true) {
                    iconPath {
                        moveTo(3.0f, 5.0f)
                        verticalLineToRelative(14.0f)
                        horizontalLineToRelative(18.0f)
                        verticalLineTo(5.0f)
                        horizontalLineTo(3.0f)
                        close()
                        moveTo(7.0f, 7.0f)
                        verticalLineToRelative(2.0f)
                        horizontalLineTo(5.0f)
                        verticalLineTo(7.0f)
                        horizontalLineTo(7.0f)
                        close()
                        moveTo(5.0f, 13.0f)
                        verticalLineToRelative(-2.0f)
                        horizontalLineToRelative(2.0f)
                        verticalLineToRelative(2.0f)
                        horizontalLineTo(5.0f)
                        close()
                        moveTo(5.0f, 15.0f)
                        horizontalLineToRelative(2.0f)
                        verticalLineToRelative(2.0f)
                        horizontalLineTo(5.0f)
                        verticalLineTo(15.0f)
                        close()
                        moveTo(19.0f, 17.0f)
                        horizontalLineTo(9.0f)
                        verticalLineToRelative(-2.0f)
                        horizontalLineToRelative(10.0f)
                        verticalLineTo(17.0f)
                        close()
                        moveTo(19.0f, 13.0f)
                        horizontalLineTo(9.0f)
                        verticalLineToRelative(-2.0f)
                        horizontalLineToRelative(10.0f)
                        verticalLineTo(13.0f)
                        close()
                        moveTo(19.0f, 9.0f)
                        horizontalLineTo(9.0f)
                        verticalLineTo(7.0f)
                        horizontalLineToRelative(10.0f)
                        verticalLineTo(9.0f)
                        close()
                    }
                }
            }
        }
    }
}

private fun icon(
    name: String,
    autoMirror: Boolean = false,
    block: ImageVector.Builder.() -> ImageVector.Builder
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
    autoMirror = autoMirror
).block().build()

private fun ImageVector.Builder.iconPath(
    fillAlpha: Float = 1f,
    strokeAlpha: Float = 1f,
    pathFillType: PathFillType = DefaultFillType,
    pathBuilder: PathBuilder.() -> Unit
) = path(
    fill = SolidColor(Color.Black),
    fillAlpha = fillAlpha,
    stroke = null,
    strokeAlpha = strokeAlpha,
    strokeLineWidth = 1f,
    strokeLineCap = StrokeCap.Butt,
    strokeLineJoin = StrokeJoin.Bevel,
    strokeLineMiter = 1f,
    pathFillType = pathFillType,
    pathBuilder = pathBuilder
)
