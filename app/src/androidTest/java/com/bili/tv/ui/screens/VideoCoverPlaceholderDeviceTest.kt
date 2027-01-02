package com.bili.tv.ui.screens

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import coil.Coil
import coil.EventListener
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.imageLoader
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.Options
import com.bili.tv.model.VideoItem
import com.bili.tv.ui.theme.BiliTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class VideoCoverPlaceholderDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun blankCoversKeepPlaceholdersWithoutStartingImageRequests() {
        val context = compose.activity
        val originalLoader = context.imageLoader
        val fetches = AtomicInteger()
        val errors = AtomicInteger()
        val bitmap = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888)
        val loader = ImageLoader.Builder(context)
            .components {
                add(object : Fetcher.Factory<Uri> {
                    override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
                        if (data.host != "covers.invalid") return null
                        return object : Fetcher {
                            override suspend fun fetch(): FetchResult {
                                fetches.incrementAndGet()
                                return DrawableResult(
                                    drawable = BitmapDrawable(context.resources, bitmap),
                                    isSampled = false,
                                    dataSource = DataSource.NETWORK,
                                )
                            }
                        }
                    }
                })
            }
            .eventListenerFactory {
                object : EventListener {
                    override fun onError(request: ImageRequest, result: ErrorResult) {
                        errors.incrementAndGet()
                    }
                }
            }
            .build()

        fun sample(id: String, title: String, coverUrl: String) = VideoItem(
            id = id,
            title = title,
            subtitle = "",
            description = "",
            duration = "",
            category = "",
            views = "",
            accentStart = 0xFF1B2A4AL,
            accentEnd = 0xFF2D1B4EL,
            videoUrl = "",
            coverUrl = coverUrl,
        )

        try {
            Coil.setImageLoader(loader)
            compose.setContent {
                BiliTheme {
                    Row {
                        PosterVideoCard(
                            video = sample("blank-poster", "空白竖版封面", "  \n "),
                            onClick = {},
                            modifier = Modifier.width(180.dp),
                        )
                        LandscapePosterVideoCard(
                            video = sample("blank-landscape", "空白横版封面", ""),
                            onClick = {},
                            modifier = Modifier.width(180.dp),
                        )
                        PosterVideoCard(
                            video = sample(
                                "valid-poster",
                                "有效竖版封面",
                                "https://covers.invalid/valid.jpg",
                            ),
                            onClick = {},
                            modifier = Modifier.width(180.dp),
                        )
                    }
                }
            }
            compose.waitForIdle()
            compose.onAllNodesWithContentDescription("空白竖版封面").assertCountEquals(0)
            compose.onAllNodesWithContentDescription("空白横版封面").assertCountEquals(0)
            compose.onNodeWithContentDescription("有效竖版封面").assertExists()
            compose.waitUntil(timeoutMillis = 5_000) { fetches.get() == 1 }
            compose.waitForIdle()
            assertEquals(1, fetches.get())
            assertEquals(0, errors.get())
        } finally {
            Coil.setImageLoader(originalLoader)
            loader.shutdown()
        }
    }
}
