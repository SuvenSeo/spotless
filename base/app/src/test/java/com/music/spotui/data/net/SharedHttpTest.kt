package com.music.spotui.data.net

import app.myspoti.host.android.SharedHttp
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.concurrent.TimeUnit

class SharedHttpTest {
    @Test fun aFeaturesClientSharesThePoolAndThreads() {
        val feature = SharedHttp.base.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
        assertSame(SharedHttp.base.connectionPool, feature.connectionPool)
        assertSame(SharedHttp.base.dispatcher, feature.dispatcher)
    }
}
