package com.example.stickerme.ui.components

import android.content.Context
import android.graphics.drawable.Animatable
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.DrawableImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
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
private const val MEMORY_CACHE_PERCENT = 0.20
private const val MAX_STICKER_DECODE_PX = 512
private const val DEFAULT_FALLBACK_DECODE_PX = 256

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

    /**
     * Clears the in-memory Coil cache without constructing a new loader (for `onTrimMemory`).
     */
    fun clearMemory(@Suppress("UNUSED_PARAMETER") context: Context) {
        instance?.memoryCache?.clear()
    }

    /**
     * Clears Coil's memory cache, any attached disk cache (null-safe), and any legacy
     * `cacheDir/sticker_image_cache` directory left by older app versions.
     * Prefer calling off the main thread when disk cleanup is needed.
     */
    fun clearAll(context: Context) {
        val loader = instance
        loader?.memoryCache?.clear()
        loader?.diskCache?.clear()
        runCatching {
            val legacyDir = context.applicationContext.cacheDir.resolve(DISK_CACHE_DIR_NAME)
            if (legacyDir.exists()) {
                legacyDir.deleteRecursively()
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed to remove legacy Coil disk cache: ${err.message}")
        }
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
            // Stickers are already stored as local files on disk; skip redundant Coil disk caching.
            .diskCachePolicy(CachePolicy.DISABLED)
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
 * static/animated WebP drawable, and fallback) is clipped to [clipShape]. Offscreen compositing
 * stays enabled by default ([useOffscreenClip] = `true`) and on API 28-30 so rounded corners stay
 * crisp for animated WebP drawables (ADR-008); callers displaying static stickers on API 31+ may
 * pass [useOffscreenClip] = `false` to skip the offscreen layer.
 */
@Composable
fun AnimatedStickerPreview(
    filePath: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cacheBustToken: Long = 0L,
    backgroundColor: Color = Color.Transparent,
    placeholderIcon: ImageVector = Icons.Rounded.BrokenImage,
    errorLabel: String? = "",
    targetSizeDp: Dp? = null,
    cacheKeyHint: String? = null,
    clipShape: Shape = RectangleShape,
    itemVersionToken: String? = null,
    useOffscreenClip: Boolean = true,
    animate: Boolean = true
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val imageLoader = LocalStickerImageLoader.current ?: remember(context.applicationContext) {
        StickerImageLoader.get(context.applicationContext)
    }

    var isLifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> isLifecycleStarted = true
                Lifecycle.Event.ON_STOP -> isLifecycleStarted = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Prefer per-item tokens or file metadata (mtime + size) over pack-wide cacheBustToken so
    // editing/renaming one pack item does not thrash Coil's memory cache for unchanged stickers.
    // cacheBustToken remains a remember key so a newly written file at the same path is re-statted.
    val fileInfo = remember(filePath, cacheBustToken, cacheKeyHint, itemVersionToken) {
        if (filePath.isBlank()) {
            null
        } else if (itemVersionToken != null) {
            val f = File(filePath)
            f to "${f.absolutePath}-$itemVersionToken"
        } else if (cacheKeyHint != null) {
            val f = File(filePath)
            f to "${f.absolutePath}-$cacheKeyHint"
        } else {
            val f = File(filePath)
            val length = if (f.isFile) f.length() else 0L
            if (length > 0L) {
                f to "${f.absolutePath}-${f.lastModified()}-$length"
            } else {
                Log.w(TAG, "Sticker preview file missing or empty: $filePath")
                null
            }
        }
    }

    val needsOffscreenClip = clipShape != RectangleShape &&
        (useOffscreenClip || Build.VERSION.SDK_INT in Build.VERSION_CODES.P..Build.VERSION_CODES.R)
    val clipModifier = if (clipShape != RectangleShape) {
        Modifier.graphicsLayer {
            shape = clipShape
            clip = true
            compositingStrategy = if (needsOffscreenClip) {
                CompositingStrategy.Offscreen
            } else {
                CompositingStrategy.Auto
            }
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
        var activeAnimatable by remember(cacheKey) {
            mutableStateOf<Animatable?>(null)
        }

        LaunchedEffect(activeAnimatable, animate, isLifecycleStarted) {
            val animatable = activeAnimatable ?: return@LaunchedEffect
            if (animate && isLifecycleStarted) {
                animatable.start()
            } else {
                animatable.stop()
            }
        }

        val request = remember(cacheKey, animate, context) {
            ImageRequest.Builder(context)
                .data(file)
                .size(targetW, targetH)
                .memoryCacheKey(cacheKey)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.DISABLED)
                .repeatCount(if (animate) MovieDrawable.REPEAT_INFINITE else 0)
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
                activeAnimatable = when (state) {
                    is AsyncImagePainter.State.Success -> {
                        (state.result.image as? DrawableImage)?.drawable as? Animatable
                    }
                    is AsyncImagePainter.State.Error -> {
                        Log.e(
                            TAG,
                            "Failed to decode sticker preview: ${file.absolutePath}",
                            state.result.throwable
                        )
                        null
                    }
                    else -> null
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
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp)
        )
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
