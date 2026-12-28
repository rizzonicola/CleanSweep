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

package com.cleansweep.di

import android.content.Context
import android.util.Log
import coil3.ImageLoader
import com.cleansweep.util.AppImageLoader
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    // Define a custom qualifier for the application-wide coroutine scope
    @Retention(AnnotationRetention.BINARY)
    @Qualifier
    annotation class ApplicationScope

    // Qualifier for the GIF ImageLoader ---
    @Retention(AnnotationRetention.BINARY)
    @Qualifier
    annotation class GifImageLoader

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope {
        // SupervisorJob: one failing child must not cancel the whole scope.
        // The handler is the last line of defence for fire-and-forget work:
        // without it an uncaught exception in a root launch reaches the
        // thread's default handler and crashes the process. Log only the
        // exception type — messages routinely embed absolute file paths.
        val handler = CoroutineExceptionHandler { _, throwable ->
            Log.e("ApplicationScope", "Uncaught: ${throwable.javaClass.simpleName}")
        }
        return CoroutineScope(SupervisorJob() + Dispatchers.Default + handler)
    }

    @Provides
    @Singleton
    fun provideImageLoader(@ApplicationContext context: Context): ImageLoader =
        AppImageLoader.get(context)

    // --- Provider for the GIF-specific ImageLoader ---
    @Provides
    @Singleton
    @GifImageLoader
    // Animated GIF/WebP decoding is part of the shared loader
    // (coil-gif ServiceLoader decoder), so the GIF qualifier resolves to the same
    // instance and cache instead of a second loader.
    fun provideGifImageLoader(@ApplicationContext context: Context): ImageLoader =
        AppImageLoader.get(context)

    // No providers for FileModificationEventBus / ProactiveIndexer: both are
    // @Singleton classes with @Inject constructors, so an explicit @Provides
    // for the same type is a duplicate Dagger binding (compile error).
    // No WorkManager provider either: nothing injects it (ProactiveIndexer
    // resolves its own instance), and providing it invites eager
    // WorkManager initialisation at startup.
}
