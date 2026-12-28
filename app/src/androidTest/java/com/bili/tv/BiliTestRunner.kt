package com.bili.tv

import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.test.runner.AndroidJUnitRunner
import com.bili.tv.telemetry.Telemetry
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.util.UUID

private val telemetryTestSession = UUID.randomUUID().toString()
internal fun instrumentationTelemetryDirectory(context: Context): File =
    File(context.cacheDir, "instrumentation-telemetry/$telemetryTestSession")

/** Fault-injection tests use a separate queue and never send synthetic events to production. */
class BiliTestRunner : AndroidJUnitRunner() {
    private var liveTelemetry = false

    override fun onCreate(arguments: Bundle) {
        liveTelemetry = arguments.getString("telemetryLivePlaybackError") == "true"
        super.onCreate(arguments)
    }

    override fun callApplicationOnCreate(app: Application) {
        super.callApplicationOnCreate(app)
        // The app has installed telemetry but no activity has started its foreground sender yet.
        val type = Telemetry.javaClass
        val directory = instrumentationTelemetryDirectory(app)
        directory.mkdirs()
        type.getDeclaredField("directory").apply { isAccessible = true }.set(Telemetry, directory)
        if (!liveTelemetry) {
            val localOnly = OkHttpClient.Builder().addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(503).message("Local instrumentation transport")
                    .body("{}".toResponseBody()).build()
            }.build()
            type.getDeclaredField("client\$delegate").apply { isAccessible = true }.set(Telemetry, lazyOf(localOnly))
        }
    }
}
