package com.muedsa.tvbox.danmaku.dandanplay

import okhttp3.Interceptor
import okhttp3.Response

class DanDanPlayAuthInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val proxyHost = DanDanPlayConfig.host
        // 只给配置的代理域名加请求头；跟随 302 到 CDN 时不能把自定义头带过去
        if (proxyHost == null ||
            DanDanPlayConfig.headers.isEmpty() ||
            !request.url.host.equals(proxyHost, ignoreCase = true)
        ) {
            return chain.proceed(request)
        }
        val builder = request.newBuilder()
        DanDanPlayConfig.headers.forEach { (name, value) ->
            builder.header(name, value)
        }
        return chain.proceed(builder.build())
    }
}
