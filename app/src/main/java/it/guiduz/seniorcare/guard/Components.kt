package it.guiduz.seniorcare.guard

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.Call
import android.telecom.CallScreeningService

class GuardianService : Service() {
    override fun onBind(intent: Intent?) = null

    companion object {
        /** Avvia il servizio se la configurazione è completa. Chiamabile più volte. */
        fun start(context: Context) = Unit
    }
}

class CallGuardService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) = Unit
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}

class CheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}
