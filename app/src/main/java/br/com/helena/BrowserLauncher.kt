package br.com.helena

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent

internal class BrowserLauncher(private val activity: MainActivity) {
    fun open(address: String, onlyChrome: Boolean = false) {
        val uri = httpsUri(address) ?: return
        val packages = if (onlyChrome) listOf("com.android.chrome") else browserPackages()
        for (browser in packages) {
            val customTab = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .setSendToExternalDefaultHandlerEnabled(false)
                .build()
            customTab.intent.setPackage(browser)
            try {
                customTab.launchUrl(activity, uri)
                return
            } catch (_: ActivityNotFoundException) {
                // Continue if the browser was removed after the package query.
            } catch (_: SecurityException) {
                // A work profile or administrator can restrict a particular browser.
            }
        }
        val message = if (onlyChrome) "O Chrome está indisponível neste dispositivo."
        else "Nenhum navegador compatível está disponível neste dispositivo."
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }

    private fun browserPackages(): List<String> {
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        val manager = activity.packageManager
        val candidates = manager.queryIntentActivities(probe, PackageManager.MATCH_DEFAULT_ONLY)
            .mapNotNull { it.activityInfo?.packageName }.distinct()
        val systemDefault = manager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName?.takeIf { it in candidates }
        val customTabsDefault = CustomTabsClient.getPackageName(activity, candidates)
        return (listOfNotNull(systemDefault, customTabsDefault) + candidates)
            .distinct().filter { it != activity.packageName }
    }

}
