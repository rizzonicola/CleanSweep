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

package com.cleansweep

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.cleansweep.util.AppImageLoader
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class CleanSweepApp : Application(), SingletonImageLoader.Factory {

    // Deliberately no onCreate() work: nothing heavy (database, indexing,
    // image caches) is initialised eagerly at process start. Hilt graph
    // nodes are created on first injection, Room opens on first query and
    // the ImageLoader below is built lazily by Coil on first image request.
    //
    // Coil's singleton must be the same instance Hilt injects, otherwise the
    // app runs several loaders with separate caches on one disk directory.
    override fun newImageLoader(context: PlatformContext): ImageLoader = AppImageLoader.get(this)
}
