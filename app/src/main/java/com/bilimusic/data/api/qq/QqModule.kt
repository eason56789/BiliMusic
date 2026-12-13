package com.bilimusic.data.api.qq

import com.bilimusic.data.api.SourceLyricProvider
import com.bilimusic.data.api.SourcePlaylistProvider
import com.bilimusic.data.api.SourceSearchProvider
import com.bilimusic.data.api.SourceSongProvider
import com.bilimusic.data.api.StreamResolver
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/**
 * QQ 音乐音源 Hilt 绑定。
 *
 * 四个能力实现通过 `@IntoSet` 注入 [com.bilimusic.data.api.SourceRegistry] 的 multibinding 集合，
 * 与 B 站 / 网易云等现有音源走同一套注册表分发。
 */
@Module
@InstallIn(SingletonComponent::class)
object QqModule {

    @Provides
    @IntoSet
    fun provideQqSearchProvider(): SourceSearchProvider = QqSearchProvider()

    @Provides
    @IntoSet
    fun provideQqPlaylistProvider(impl: QqPlaylistProvider): SourcePlaylistProvider = impl

    @Provides
    @IntoSet
    fun provideQqSongProvider(): SourceSongProvider = QqSongProvider()

    @Provides
    @IntoSet
    fun provideQqStreamResolver(): StreamResolver = QqStreamResolver()

    @Provides
    @IntoSet
    fun provideQqLyricProvider(): SourceLyricProvider = QqLyricProvider()
}
