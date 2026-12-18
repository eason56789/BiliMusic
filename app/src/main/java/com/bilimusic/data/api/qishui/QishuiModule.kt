package com.bilimusic.data.api.qishui

import com.bilimusic.data.api.SourceLyricProvider
import com.bilimusic.data.api.SourcePlaylistProvider
import com.bilimusic.data.api.SourceSearchProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/**
 * 汽水音乐音源 Hilt 绑定。
 *
 * 三个能力实现通过 `@IntoSet` 注入
 * [com.bilimusic.data.api.SourceRegistry] 的 multibinding 集合，
 * 与 B 站 / 网易云 / QQ / 酷狗等现有音源走同一套注册表分发。
 * 匿名态取不到音频流，因此这里不提供 StreamResolver 绑定。
 */
@Module
@InstallIn(SingletonComponent::class)
object QishuiModule {

    @Provides
    @IntoSet
    fun provideQishuiSearchProvider(impl: QishuiSearchProvider): SourceSearchProvider = impl

    @Provides
    @IntoSet
    fun provideQishuiPlaylistProvider(impl: QishuiPlaylistProvider): SourcePlaylistProvider = impl

    @Provides
    @IntoSet
    fun provideQishuiLyricProvider(impl: QishuiLyricProvider): SourceLyricProvider = impl
}
