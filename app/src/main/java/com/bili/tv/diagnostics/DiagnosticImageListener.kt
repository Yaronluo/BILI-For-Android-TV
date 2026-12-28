package com.bili.tv.diagnostics

import coil.EventListener
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.Options
import coil.request.SuccessResult

internal class DiagnosticImageListener : EventListener {
    private val context = DiagnosticTrace.fields() + mapOf("imageRequest" to DiagnosticTrace.id())
    private val started = System.nanoTime()
    private var decodeAt = 0L
    private var decodeMs: Long? = null
    override fun decodeStart(request: ImageRequest, decoder: Decoder, options: Options) { decodeAt = System.nanoTime() }
    override fun decodeEnd(request: ImageRequest, decoder: Decoder, options: Options, result: DecodeResult?) {
        decodeMs = (System.nanoTime() - decodeAt) / 1_000_000
    }
    override fun onSuccess(request: ImageRequest, result: SuccessResult) {
        if (DiagnosticLogger.isRecording || (decodeMs ?: 0) > 100) DiagnosticLogger.event("image", "load_end", context + mapOf(
            "result" to "success", "source" to result.dataSource.name, "width" to result.drawable.intrinsicWidth,
            "height" to result.drawable.intrinsicHeight, "decodeMs" to decodeMs,
            "totalMs" to (System.nanoTime() - started) / 1_000_000))
    }
    override fun onError(request: ImageRequest, result: ErrorResult) {
        val fields = context + mapOf(
            "result" to "failed",
            "exception" to result.throwable.javaClass.name,
            "causeChain" to causeChain(result.throwable),
            "allowHardware" to request.allowHardware,
            "bitmapConfig" to request.bitmapConfig?.name,
            "stack" to result.throwable.stackTraceToString(),
            "totalMs" to (System.nanoTime() - started) / 1_000_000,
        )
        DiagnosticLogger.warning("image", "load_end", fields)
        DiagnosticLogger.incident("image_load_failed", fields)
    }
    override fun onCancel(request: ImageRequest) {
        if (DiagnosticLogger.isRecording) DiagnosticLogger.event("image", "load_end", context + mapOf("result" to "cancelled",
            "totalMs" to (System.nanoTime() - started) / 1_000_000))
    }

    private fun causeChain(throwable: Throwable): String {
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        val causes = generateSequence(throwable) { it.cause }
            .takeWhile { seen.add(it) }
            .take(8)
            .map { it.javaClass.name }
            .toList()
        return causes.joinToString(" <- ")
    }
}
