package observable.server

import observable.Props
import kotlin.random.Random

/** Share each server stack sample with the target that was ticking during capture. */
class TaggedSampler(
    private val serverThread: Thread,
    private val serverTraceMap: TraceMap,
) : Runnable {
    override fun run() {
        while (!Props.notProcessing) {
            val target = Props.currentTarget.get()
            val trace = serverThread.stackTrace.asList()
            if (target != null && target === Props.currentTarget.get()) {
                target.traces.add(trace)
            }
            serverTraceMap.add(trace.asReversed().iterator())

            val interval = ServerSettings.traceInterval.toLong()
            if (interval <= 0) continue
            val deviation = ServerSettings.deviation.toLong().coerceIn(0L, interval)
            val jitter = if (deviation > 0) Random.nextLong(-deviation, deviation) else 0L
            try {
                Thread.sleep(interval + jitter)
            } catch (_: InterruptedException) {
                return
            }
        }
    }
}
