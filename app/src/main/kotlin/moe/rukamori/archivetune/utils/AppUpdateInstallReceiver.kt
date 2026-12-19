/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.utils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import moe.rukamori.archivetune.R
import timber.log.Timber

/**
 * Resultado da instalação da atualização (sessão do PackageInstaller): abre a confirmação do Android
 * quando ela é pedida e avisa quando a instalação falha. Com sucesso o app é reiniciado pelo sistema.
 */
class AppUpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION_INSTALL_STATUS) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_INTENT)
                    }
                if (confirm == null) {
                    Timber.tag(TAG).w("Install confirmation intent missing")
                    return
                }
                runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { Timber.tag(TAG).w(it, "Could not open install confirmation") }
            }

            PackageInstaller.STATUS_SUCCESS -> Timber.tag(TAG).i("Update installed")

            PackageInstaller.STATUS_FAILURE_ABORTED -> Timber.tag(TAG).i("Update install cancelled by the user")

            else -> {
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                Timber.tag(TAG).w("Update install failed: status=$status message=$message")
                Toast.makeText(context, context.getString(R.string.update_install_failed, message ?: status.toString()), Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        const val ACTION_INSTALL_STATUS = "moe.rukamori.archivetune.action.UPDATE_INSTALL_STATUS"
        private const val TAG = "AppUpdate"
    }
}
