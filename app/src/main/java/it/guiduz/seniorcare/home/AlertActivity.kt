package it.guiduz.seniorcare.home

import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import it.guiduz.seniorcare.core.AlertKind

class AlertActivity : ComponentActivity() {
    companion object {
        private const val EXTRA_KIND = "kind"

        fun intent(context: Context, kind: AlertKind): Intent =
            Intent(context, AlertActivity::class.java)
                .putExtra(EXTRA_KIND, kind.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
