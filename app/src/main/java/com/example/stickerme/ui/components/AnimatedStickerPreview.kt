package com.example.stickerme.ui.components

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.gif.MovieDrawable
import coil3.gif.repeatCount
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import java.io.File

private const val TAG = "AnimatedStickerPreview"
private const val DISK_CACHE_DIR_NAME = "sticker_image_cache"
private const val DISK_CACHE_MAX_BYTES = 32L * 1024L * 1024L
private const val MEMORY_CACHE_PERCENT = 0.20
private const val MAX_STICKER_DECODE_PX = 512
private const val DEFAULT_FALLBACK_DECODE_PX = 256
private const val DEFAULT_ERROR_LABEL = "Failed"

/**
 * Single app-wide Coil 3 ImageLoader configured with animated WebP/GIF support
 * (`AnimatedImageDecoder` on API 28+, `GifDecoder` fallback below API 28).
 * Never constructed per grid cell.
 */
object StickerImageLoader {
    @Volatile
    private var instance: ImageLoader? = null

    fun get(context: Context): ImageLoader {
        return instance ?: synchronized(this) {
            instance ?: buildLoader(context.applicationContext).also { instance = it }
        }
    }

    fun installSingleton(context: Context) {
        val appContext = context.applicationContext
        SingletonImageLoader.setSafe { get(appContext) }
    }

    private fun buildLoader(appContext: Context): ImageLoader {
        return ImageLoader.Builder(appContext)
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(appContext, MEMORY_CACHE_PERCENT)
                    .weakReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(appContext.cacheDir.resolve(DISK_CACHE_DIR_NAME))
                    .maxSizeBytes(DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .build()
    }
}

val LocalStickerImageLoader = staticCompositionLocalOf<ImageLoader?> { null }

@Composable
fun ProvideStickerImageLoader(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val loader = remember(context.applicationContext) {
        StickerImageLoader.installSingleton(context.applicationContext)
        StickerImageLoader.get(context.applicationContext)
    }
    CompositionLocalProvider(LocalStickerImageLoader provides loader, content = content)
}

/**
 * Displays a local sticker or tray icon using Coil 3 with infinite looping for animated WebP
 * (API 28+ native ImageDecoder), ContentScale.Fit, versioned cache invalidation, and visible
 * loading/error states.
 *
 * When [clipShape] is anything other than [RectangleShape], the content subtree (background,
 * static/animated WebP drawable, and fallback) is composited offscreen and clipped to [clipShape]
 * so rounded corners stay crisp even on API 28-30 hardware layers.
 */
@Composable
fun AnimatedStickerPreview(
    filePath: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cacheBustToken: Long = 0L,
    backgroundColor: Color = Color.Transparent,
    placeholderIcon: ImageVector = Icons.Rounded.BrokenImage,
    errorLabel: String? = DEFAULT_ERROR_LABEL,
    targetSizeDp: Dp? = null,
    cacheKeyHint: String? = null,
    clipShape: Shape = RectangleShape
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val imageLoader = LocalStickerImageLoader.current ?: remember(context.applicationContext) {
        StickerImageLoader.get(context.applicationContext)
    }

    val fileInfo = remember(filePath, cacheBustToken, cacheKeyHint) {
        if (filePath.isBlank()) {
            null
        } else if (cacheKeyHint != null) {
            val f = File(filePath)
            f to "${f.absolutePath}-$cacheKeyHint-$cacheBustToken"
        } else {
            val f = File(filePath)
            if (f.exists() && f.isFile && f.length() > 0L) {
                f to "${f.absolutePath}-${f.lastModified()}-${f.length()}-$cacheBustToken"
            } else {
                Log.w(TAG, "Sticker preview file missing or empty: $filePath")
                null
            }
        }
    }

    val clipModifier = if (clipShape != RectangleShape) {
        Modifier.graphicsLayer {
            shape = clipShape
            clip = true
            compositingStrategy = CompositingStrategy.Offscreen
        }
    } else {
        Modifier
    }

    BoxWithConstraints(
        modifier = modifier
            .then(clipModifier)
            .background(backgroundColor),
        contentAlignment = Alignment.Center
    ) {
        if (fileInfo == null) {
            PreviewFallback(
                icon = placeholderIcon,
                label = if (filePath.isBlank()) null else errorLabel,
                contentDescription = contentDescription
            )
            return@BoxWithConstraints
        }

        val targetW: Int
        val targetH: Int
        if (targetSizeDp != null) {
            val px = with(density) { targetSizeDp.roundToPx().coerceIn(1, MAX_STICKER_DECODE_PX) }
            targetW = px
            targetH = px
        } else if (constraints.hasBoundedWidth && constraints.hasBoundedHeight &&
            constraints.maxWidth > 0 && constraints.maxHeight > 0
        ) {
            targetW = constraints.maxWidth.coerceIn(1, MAX_STICKER_DECODE_PX)
            targetH = constraints.maxHeight.coerceIn(1, MAX_STICKER_DECODE_PX)
        } else {
            targetW = DEFAULT_FALLBACK_DECODE_PX
            targetH = DEFAULT_FALLBACK_DECODE_PX
        }

        val (file, baseKey) = fileInfo
        val cacheKey = "$baseKey-${targetW}x${targetH}"
        var loadState by remember(cacheKey) {
            mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty)
        }

        val request = remember(cacheKey, context) {
            ImageRequest.Builder(context)
                .data(file)
                .size(targetW, targetH)
                .memoryCacheKey(cacheKey)
                .diskCacheKey(cacheKey)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.ENABLED)
                .repeatCount(MovieDrawable.REPEAT_INFINITE)
                .build()
        }

        AsyncImage(
            model = request,
            imageLoader = imageLoader,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
            onState = { state ->
                loadState = state
                if (state is AsyncImagePainter.State.Error) {
                    Log.e(
                        TAG,
                        "Failed to decode sticker preview: ${file.absolutePath}",
                        state.result.throwable
                    )
                }
            }
        )

        when (loadState) {
            is AsyncImagePainter.State.Loading -> {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            is AsyncImagePainter.State.Error -> {
                PreviewFallback(
                    icon = Icons.Rounded.BrokenImage,
                    label = errorLabel,
                    contentDescription = contentDescription
                )
            }

            else -> Unit
        }
    }
}

@Composable
private fun PreviewFallback(
    icon: ImageVector,
    label: String?,
    contentDescription: String
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(24.dp)
        )
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
