package com.arflix.tv.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.arflix.tv.BuildConfig
import com.arflix.tv.R
import java.io.File
import java.io.FileInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

object ApkInstaller {
    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun buildUnknownSourcesSettingsIntent(context: Context): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            null
        }
    }

    /**
     * Check if installing the given APK would cause a signature conflict.
     * Returns a user-friendly error message if there's a conflict, or null if OK.
     */
    fun checkSignatureConflict(context: Context, apkFile: File): String? {
        try {
            val pm = context.packageManager

            @Suppress("DEPRECATION")
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
                PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
            // Get the signing info of the APK to install
            val apkInfo: PackageInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            }

            val apkPackage = apkInfo?.packageName ?: return null

            if (apkPackage != context.packageName) {
                return context.getString(
                    R.string.update_error_package_mismatch,
                    context.packageName,
                    apkPackage,
                )
            }

            // Get the signing info of the currently installed app
            val installedInfo: PackageInfo? = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(apkPackage, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(apkPackage, flags)
                }
            } catch (_: PackageManager.NameNotFoundException) {
                return null // Not installed, no conflict possible
            }

            @Suppress("DEPRECATION")
            fun signers(info: PackageInfo?) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
                info?.signingInfo?.apkContentsSigners.orEmpty().toSet() else info?.signatures.orEmpty().toSet()
            val installedSigs = signers(installedInfo)
            val apkSigs = signers(apkInfo)
            // Android makes the final decision for a verified signing lineage.
            val rotated = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                installedSigs.size == 1 && apkSigs.size == 1 &&
                apkInfo.signingInfo?.signingCertificateHistory?.contains(installedSigs.single()) == true
            if (installedSigs.isNotEmpty() && apkSigs.isNotEmpty() && installedSigs != apkSigs && !rotated) {
                return context.getString(
                    R.string.update_error_signature_conflict,
                    context.applicationInfo.loadLabel(pm)
                )
            }
        } catch (_: Exception) {
            // Can't check — proceed with install attempt
        }
        return null
    }

    suspend fun launchInstall(context: Context, apkFile: File): Boolean = withContext(Dispatchers.IO) {
        // Try session-based installer first (smoother UX on Android 5+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            var sessionId: Int? = null
            var committed = false
            try {
                val pm = context.packageManager
                val installer = pm.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setSize(apkFile.length())
                params.setAppPackageName(context.packageName)

                val id = installer.createSession(params)
                sessionId = id
                installer.openSession(id).use { session ->
                    session.openWrite("app_update", 0, apkFile.length()).use { out ->
                        FileInputStream(apkFile).use { input -> input.copyTo(out) }
                        session.fsync(out)
                    }
                    currentCoroutineContext().ensureActive()
                    // Retain the explicit activity callback across process replacement.
                    val pendingIntent = UpdateRelaunch.createStatusCallback(context.applicationContext, id)
                    session.commit(pendingIntent.intentSender)
                    committed = true
                }
                return@withContext true
            } catch (e: Exception) {
                // Never leak half-written sessions or start a second installer after
                // an accepted commit merely because closing its handle failed.
                if (!committed) sessionId?.let { id -> runCatching { context.packageManager.packageInstaller.abandonSession(id) } }
                if (e is CancellationException) throw e
                if (committed) return@withContext true
                System.err.println("[ApkInstaller] Session install failed; using ACTION_VIEW (${e.javaClass.simpleName})")
            }
        }

        // Fallback: classic ACTION_VIEW install (used when the session path throws OR on API < 21).
        try {
            val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            withContext(Dispatchers.Main) { context.startActivity(intent) }
            return@withContext true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            System.err.println("[ApkInstaller] ACTION_VIEW failed (${e.javaClass.simpleName})")
            return@withContext false
        }
    }
}
