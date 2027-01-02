    /** What the open player costs each frame: still artwork, moving artwork, and moving with the pages beneath not drawn. */
    @Test fun probePlayer() = eachScreen(ThemeMode.DARK, "player-cost") { visit ->
        visit("full-bleed", { screen = CaptureScreen.HOME; openPlayer(PlayerStyle.FULL_BLEED) }) {
            primeCanvas("capture0")
            val sheet = com.music.spotui.ui.navigation.PlayerSheet.open
            // Moving artwork is only shown on a player that is open, so a closed one keeps the cover.
            onMain { sheet.value = false }
            SystemClock.sleep(4_000)
            cost("still art", 12_000)
            onMain { sheet.value = true }
            SystemClock.sleep(6_000)
            cost("moving art", 20_000)
            shoot("player-moving")
            onMain { stage.hideBehind = true }
            SystemClock.sleep(2_000)
            cost("moving art, pages not drawn", 20_000)
            shoot("player-moving-hidden")
            onMain { stage.hideBehind = false; sheet.value = false }
        }
    }

    /** A clip of the test's own as this song's moving artwork, read from the media cache so nothing is fetched. */
    private fun primeCanvas(trackId: String) {
        val file = java.io.File(app.cacheDir, "probe-canvas.mp4")
        instrumentation.context.assets.open("probe-canvas.mp4").use { input -> file.outputStream().use { input.copyTo(it) } }
        val url = "https://capture.invalid/probe-canvas.mp4"
        val source = androidx.media3.datasource.cache.CacheDataSource.Factory()
            .setCache(com.music.spotui.di.SongPlayer.mediaCache(app))
            .setUpstreamDataSourceFactory(androidx.media3.datasource.FileDataSource.Factory())
            .createDataSource()
        val spec = androidx.media3.datasource.DataSpec.Builder().setUri(android.net.Uri.fromFile(file)).setKey(url).build()
        androidx.media3.datasource.cache.CacheWriter(source, spec, null, null).cache()
        val known = runCatching { Class.forName("com.music.spotui.data.api.Api\$CanvasCache") }
            .getOrElse { Class.forName("com.music.spotui.data.api.Api\$HomeCache\$CanvasCache") }
        val instance = known.getDeclaredField("INSTANCE").apply { isAccessible = true }.get(null)
        known.getDeclaredMethod("put", String::class.java, String::class.java).apply { isAccessible = true }.invoke(instance, trackId, url)
    }

    private fun cost(label: String, ms: Long) {
        val rows = ArrayList<LongArray>()
        val reader = android.os.HandlerThread("player-frames").apply { start() }
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            fun of(id: Int) = metrics.getMetric(id)
            val ui = of(android.view.FrameMetrics.INPUT_HANDLING_DURATION) + of(android.view.FrameMetrics.ANIMATION_DURATION) +
                of(android.view.FrameMetrics.LAYOUT_MEASURE_DURATION) + of(android.view.FrameMetrics.DRAW_DURATION)
            val gpu = if (android.os.Build.VERSION.SDK_INT >= 31) of(android.view.FrameMetrics.GPU_DURATION) else 0L
            val row = longArrayOf(ui, gpu, of(android.view.FrameMetrics.TOTAL_DURATION))
            synchronized(rows) { rows.add(row) }
        }
        val window = checkNotNull(activity).window
        onMain { window.addOnFrameMetricsAvailableListener(listener, Handler(reader.looper)) }
        val began = SystemClock.uptimeMillis()
        SystemClock.sleep(ms)
        onMain { window.removeOnFrameMetricsAvailableListener(listener) }
        reader.quitSafely()
        reader.join()
        throwCrash()
        val seconds = (SystemClock.uptimeMillis() - began) / 1000.0
        fun at(column: Int, share: Double): Long {
            val sorted = rows.map { it[column] / 1_000_000 }.sorted()
            return if (sorted.isEmpty()) 0L else sorted[((sorted.size - 1) * share).toInt()]
        }
        Log.i("PlayerProbe", "$label | frames ${rows.size} | per second ${(rows.size / seconds * 10).toInt() / 10.0}" +
            " | ui p50 ${at(0, 0.5)} p90 ${at(0, 0.9)} | gpu p50 ${at(1, 0.5)} p90 ${at(1, 0.9)} | total p50 ${at(2, 0.5)}" +
            " | gpu sum ${rows.sumOf { it[1] } / 1_000_000}")
    }

