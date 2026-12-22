package com.muedsa.tvbox.danmaku

import com.kuaishou.akdanmaku.data.DanmakuItemData
import com.muedsa.tvbox.model.DanmakuEpisode
import com.muedsa.tvbox.model.DanmakuMedia

class DanmakuService(
    private val provider: DanmakuProvider?,
) {

    suspend fun searchMedia(keyword: String): List<DanmakuMedia> {
        return provider?.searchMedia(keyword) ?: emptyList()
    }

    suspend fun getMediaEpisodes(media: DanmakuMedia): DanmakuMedia? {
        return provider?.getMediaEpisodes(media)
    }

    suspend fun getEpisodeDanmakuList(episode: DanmakuEpisode): List<DanmakuItemData> {
        return provider?.getEpisodeDanmakuList(episode) ?: emptyList()
    }
}
