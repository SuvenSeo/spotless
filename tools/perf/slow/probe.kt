    /** Where the slowest scroll frames go: each frame's stages, and what the main thread was doing in the slow ones. */
    @Test fun probeSlow() = eachScreen(ThemeMode.DARK, "slow") { visit ->
        visit("home", { screen = CaptureScreen.HOME }) { slow("home") }
        visit("playlist", { screen = CaptureScreen.PLAYLIST }) { slow("playlist") }
        visit("search", { screen = CaptureScreen.SEARCH }) { slow("search") }
        visit("settings", { screen = CaptureScreen.SETTINGS }) { slow("settings") }
    }

    private fun slow(name: String) {
        SystemClock.sleep(4_000)
        val kinds = intArrayOf(
            android.view.FrameMetrics.UNKNOWN_DELAY_DURATION, android.view.FrameMetrics.INPUT_HANDLING_DURATION,
            android.view.FrameMetrics.ANIMATION_DURATION, android.view.FrameMetrics.LAYOUT_MEASURE_DURATION,
            android.view.FrameMetrics.DRAW_DURATION, android.view.FrameMetrics.SYNC_DURATION,
        )
        val frames = ArrayList<LongArray>()
        val samples = ArrayList<Pair<Long, Array<StackTraceElement>>>()
        val reader = android.os.HandlerThread("slow-frames").apply { start() }
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val row = LongArray(kinds.size + 1)
            row[0] = metrics.getMetric(android.view.FrameMetrics.INTENDED_VSYNC_TIMESTAMP)
            for (i in kinds.indices) row[i + 1] = metrics.getMetric(kinds[i])
            synchronized(frames) { frames.add(row) }
        }
        val main = Looper.getMainLooper().thread
        val on = java.util.concurrent.atomic.AtomicBoolean(true)
        val sampler = Thread {
            while (on.get()) {
                val at = System.nanoTime()
                val stack = main.stackTrace
                synchronized(samples) { samples.add(at to stack) }
                SystemClock.sleep(7)
            }
        }
        val window = checkNotNull(activity).window
        onMain { window.addOnFrameMetricsAvailableListener(listener, Handler(reader.looper)) }
        sampler.start()
        try {
            repeat(3) {
                repeat(3) { drag(pagePoint(0.70f), pagePoint(0.30f), 700); SystemClock.sleep(900) }
                repeat(3) { drag(pagePoint(0.30f), pagePoint(0.70f), 700); SystemClock.sleep(900) }
            }
        } finally {
            on.set(false)
            sampler.join()
            onMain { window.removeOnFrameMetricsAvailableListener(listener) }
            reader.quitSafely()
            reader.join()
        }
        throwCrash()
        fun ms(nanos: Long) = nanos / 1_000_000
        // The UI thread's own stages: input, animation (where coroutines resume), layout and draw.
        fun ui(row: LongArray) = row[2] + row[3] + row[4] + row[5]
        val spent = frames.map { ms(ui(it)) }.sorted()
        fun at(share: Double) = if (spent.isEmpty()) 0L else spent[((spent.size - 1) * share).toInt()]
        Log.i("SlowProbe", "$name frames ${spent.size} ui p50 ${at(0.5)} p90 ${at(0.9)} p99 ${at(0.99)} max ${at(1.0)}" +
            " over50 ${spent.count { it > 50 }} over100 ${spent.count { it > 100 }}" +
            " sum ${spent.sum()} delaySum ${ms(frames.sumOf { it[1] })} animSum ${ms(frames.sumOf { it[3] })}" +
            " layoutSum ${ms(frames.sumOf { it[4] })} drawSum ${ms(frames.sumOf { it[5] })} syncSum ${ms(frames.sumOf { it[6] })}")
        for (row in frames.sortedByDescending { it[1] + ui(it) }.take(6)) {
            Log.i("SlowProbe", "$name worst delay ${ms(row[1])} input ${ms(row[2])} anim ${ms(row[3])} layout ${ms(row[4])} draw ${ms(row[5])} sync ${ms(row[6])}")
        }
        val counts = HashMap<String, Int>()
        var slowSamples = 0
        val slow = frames.filter { ms(it[1] + ui(it)) > 50 }
        for ((time, stack) in samples) {
            if (slow.none { time >= it[0] && time <= it[0] + it[1] + ui(it) + it[6] }) continue
            slowSamples++
            fun say(e: StackTraceElement) = e.className.substringAfterLast('.') + "." + e.methodName + ":" + e.lineNumber
            val ours = stack.filter {
                (it.className.startsWith("com.music") || it.className.startsWith("app.myspoti")) && "CaptureTest" !in it.className
            }.take(4)
            val key = (stack.take(3).map(::say) + "|" + ours.map(::say)).joinToString(" ")
            counts[key] = (counts[key] ?: 0) + 1
        }
        Log.i("SlowProbe", "$name slowFrames ${slow.size} samplesInThem $slowSamples of ${samples.size}")
        for ((key, count) in counts.entries.sortedByDescending { it.value }.take(14)) {
            Log.i("SlowProbe", "$name stack x$count $key")
        }
    }

