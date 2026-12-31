package com.example.stickerme.utils

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.example.stickerme.BuildConfig
import com.example.stickerme.R
import com.example.stickerme.data.StickerPack
import com.example.stickerme.data.StickerRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class ExportResult {
    data object Success : ExportResult()
    data class ValidationFailed(val reasons: List<String>) : ExportResult()
    data class WhatsAppRejected(val message: String) : ExportResult()
    data object Cancelled : ExportResult()
    data object NoWhatsAppInstalled : ExportResult()
    data class Error(val message: String) : ExportResult()
}

data class InstalledWhatsAppTarget(
    val packageName: String,
    val label: String
)

object WhatsAppExporter {
    private const val TAG = "WhatsAppExporter"

    const val AUTHORITY: String = BuildConfig.STICKER_CONTENT_PROVIDER_AUTHORITY
    const val PACKAGE_WHATSAPP = "com.whatsapp"
    const val PACKAGE_WHATSAPP_BUSINESS = "com.whatsapp.w4b"

    const val ACTION_ENABLE_STICKER_PACK = "com.whatsapp.intent.action.ENABLE_STICKER_PACK"
    const val EXTRA_STICKER_PACK_ID = "sticker_pack_id"
    const val EXTRA_STICKER_PACK_AUTHORITY = "sticker_pack_authority"
    const val EXTRA_STICKER_PACK_NAME = "sticker_pack_name"
    const val EXTRA_VALIDATION_ERROR = "validation_error"

    private val KNOWN_TARGETS = listOf(
        PACKAGE_WHATSAPP to "WhatsApp",
        PACKAGE_WHATSAPP_BUSINESS to "WhatsApp Business"
    )

    fun getInstalledTargets(context: Context): List<InstalledWhatsAppTarget> {
        val pm = context.packageManager
        val installed = mutableListOf<InstalledWhatsAppTarget>()
        for ((pkg, fallbackLabel) in KNOWN_TARGETS) {
            try {
                val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L)).applicationInfo
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0).applicationInfo
                }
                val label = appInfo?.let { pm.getApplicationLabel(it).toString() }
                    ?.takeIf { it.isNotBlank() }
                    ?: fallbackLabel
                installed += InstalledWhatsAppTarget(packageName = pkg, label = label)
            } catch (_: PackageManager.NameNotFoundException) {
                // Target app not installed on this device.
            } catch (e: Exception) {
                Log.w(TAG, "Error querying package '$pkg': ${e.message}")
            }
        }
        return installed
    }

    fun buildExportIntent(
        pack: StickerPack,
        targetPackage: String? = null
    ): Intent {
        return Intent(ACTION_ENABLE_STICKER_PACK).apply {
            putExtra(EXTRA_STICKER_PACK_ID, pack.identifier)
            putExtra(EXTRA_STICKER_PACK_AUTHORITY, AUTHORITY)
            putExtra(EXTRA_STICKER_PACK_NAME, pack.name)
            if (!targetPackage.isNullOrBlank()) {
                setPackage(targetPackage)
            }
        }
    }

    private sealed class ExportPrepOutcome {
        data class Ready(val pack: StickerPack) : ExportPrepOutcome()
        data class ValidationFailed(val reasons: List<String>) : ExportPrepOutcome()
        data class Failed(val message: String) : ExportPrepOutcome()
    }

    @Composable
    fun rememberExportLauncher(
        repository: StickerRepository? = null,
        onResult: (ExportResult) -> Unit
    ): (pack: StickerPack, targetPackage: String?) -> Unit {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val currentOnResult by rememberUpdatedState(onResult)
        val activeRepository = remember(context, repository) {
            repository ?: StickerRepository(context)
        }

        val launcher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult()
        ) { result ->
            when (result.resultCode) {
                Activity.RESULT_OK -> {
                    Log.d(TAG, "WhatsApp accepted sticker pack export.")
                    currentOnResult(ExportResult.Success)
                }
                Activity.RESULT_CANCELED -> {
                    val validationError = result.data?.getStringExtra(EXTRA_VALIDATION_ERROR)
                    if (!validationError.isNullOrBlank()) {
                        Log.e(TAG, "WhatsApp rejected sticker pack (validation_error): $validationError")
                        currentOnResult(ExportResult.WhatsAppRejected(validationError))
                    } else {
                        Log.d(TAG, "WhatsApp sticker pack export cancelled by user.")
                        currentOnResult(ExportResult.Cancelled)
                    }
                }
                else -> {
                    val message = context.getString(
                        R.string.export_unexpected_result,
                        result.resultCode
                    )
                    Log.w(TAG, message)
                    currentOnResult(ExportResult.Error(message))
                }
            }
        }

        return remember(context, scope, launcher, activeRepository) {
            { pack: StickerPack, targetPackage: String? ->
                val installedTargets = getInstalledTargets(context)
                when {
                    installedTargets.isEmpty() -> {
                        Log.w(TAG, "No WhatsApp or WhatsApp Business installation found.")
                        currentOnResult(ExportResult.NoWhatsAppInstalled)
                    }
                    !targetPackage.isNullOrBlank() &&
                        installedTargets.none { it.packageName == targetPackage } -> {
                        val msg = context.getString(
                            R.string.export_target_not_installed,
                            targetPackage
                        )
                        Log.e(TAG, msg)
                        currentOnResult(ExportResult.Error(msg))
                    }
                    else -> {
                        scope.launch {
                            val prepOutcome = withContext(Dispatchers.IO) {
                                val preparedPack = activeRepository
                                    .preparePackForWhatsAppExport(pack.identifier)
                                    .getOrElse { err ->
                                        return@withContext ExportPrepOutcome.Failed(
                                            context.getString(
                                                R.string.export_prep_failed,
                                                err.message ?: context.getString(
                                                    R.string.export_sticker_conversion_failed
                                                )
                                            )
                                        )
                                    }
                                val validation = WhatsAppExportValidator.validatePack(
                                    pack = preparedPack,
                                    servedFileResolver = { sticker ->
                                        activeRepository.getWhatsAppServedStickerFile(preparedPack, sticker)
                                    }
                                )
                                if (!validation.isValid) {
                                    ExportPrepOutcome.ValidationFailed(validation.errors)
                                } else {
                                    ExportPrepOutcome.Ready(preparedPack)
                                }
                            }

                            when (prepOutcome) {
                                is ExportPrepOutcome.Failed -> {
                                    Log.e(
                                        TAG,
                                        "Export preparation failed for '${pack.identifier}': ${prepOutcome.message}"
                                    )
                                    currentOnResult(ExportResult.Error(prepOutcome.message))
                                }
                                is ExportPrepOutcome.ValidationFailed -> {
                                    Log.e(
                                        TAG,
                                        "Pre-export validation failed for pack '${pack.identifier}': " +
                                            prepOutcome.reasons.joinToString(" | ")
                                    )
                                    currentOnResult(ExportResult.ValidationFailed(prepOutcome.reasons))
                                }
                                is ExportPrepOutcome.Ready -> {
                                    val intent = buildExportIntent(prepOutcome.pack, targetPackage)
                                    val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        context.packageManager.resolveActivity(
                                            intent,
                                            PackageManager.ResolveInfoFlags.of(0L)
                                        )
                                    } else {
                                        @Suppress("DEPRECATION")
                                        context.packageManager.resolveActivity(intent, 0)
                                    }
                                    if (resolved == null) {
                                        Log.e(
                                            TAG,
                                            "No activity resolved for $ACTION_ENABLE_STICKER_PACK (target=$targetPackage)"
                                        )
                                        currentOnResult(ExportResult.NoWhatsAppInstalled)
                                    } else {
                                        try {
                                            launcher.launch(intent)
                                        } catch (e: ActivityNotFoundException) {
                                            Log.e(TAG, "ActivityNotFoundException launching WhatsApp export", e)
                                            currentOnResult(ExportResult.NoWhatsAppInstalled)
                                        } catch (e: Exception) {
                                            val msg = e.message ?: context.getString(
                                                R.string.export_launch_failed
                                            )
                                            Log.e(TAG, "Unexpected error launching WhatsApp export: $msg", e)
                                            currentOnResult(ExportResult.Error(msg))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
