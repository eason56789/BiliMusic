package com.bilimusic.data.api.hot

import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * 热度聚合 / 统一榜单相关的 Hilt 绑定。
 *
 * [HotAggregator] 与 `com.bilimusic.data.api.charts.ChartRepository` 均使用
 * `@Inject constructor` 直接构造，因此**不需要 @Provides**；音源能力接口
 * （SourceSearchProvider / SourcePlaylistProvider 等）由其它 Module 经 multibinding
 * 注入 `SourceRegistry`。本 Module 保留为后续接口绑定的挂载点。
 */
@Module
@InstallIn(SingletonComponent::class)
object HotModule
