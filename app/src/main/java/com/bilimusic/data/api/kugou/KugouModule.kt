package com.bilimusic.data.api.kugou

import com.bilimusic.data.api.ChorusProvider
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
 * 酷狗音乐音源 Hilt 绑定。
 *
 * 各能力实现通过 `@Provides @IntoSet` 注入
 * [com.bilimusic.data.api.SourceRegistry] 的 multibinding 集合，
 * 与 B 站 / 网易云 / QQ 等现有音源走同一套注册表分发。
 */
@Module
@InstallIn(SingletonComponent::class)
object KugouModule {

    @Provides
    @IntoSet
    fun provideKugouSearchProvider(): SourceSearchProvider = KugouSearchProvider()

    @Provides
    @IntoSet
    fun provideKugouPlaylistProvider(login: KugouLogin): SourcePlaylistProvider =
        KugouPlaylistProvider(login)

    @Provides
    @IntoSet
    fun provideKugouStreamResolver(): StreamResolver = KugouStreamResolver()

    @Provides
    @IntoSet
    fun provideKugouLyricProvider(): SourceLyricProvider = KugouLyricProvider()

    @Provides
    @IntoSet
    fun provideKugouChorusProvider(): ChorusProvider = KugouChorusProvider()

    @Provides
    @IntoSet
    fun provideKugouSongProvider(): SourceSongProvider = KugouSongProvider()
}
