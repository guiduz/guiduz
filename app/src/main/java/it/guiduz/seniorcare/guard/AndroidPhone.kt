package it.guiduz.seniorcare.guard

import it.guiduz.seniorcare.AppContainer
import it.guiduz.seniorcare.core.PhoneActions
import it.guiduz.seniorcare.core.PhoneMonitor
import it.guiduz.seniorcare.core.PhoneStatus
import it.guiduz.seniorcare.core.SosResult
import kotlinx.coroutines.flow.MutableStateFlow

class AndroidPhoneMonitor(private val container: AppContainer) : PhoneMonitor {
    override val status = MutableStateFlow(PhoneStatus())
    override fun refresh() = Unit
    override fun restoreRinger() = false
}

class AndroidPhoneActions(private val container: AppContainer) : PhoneActions {
    override suspend fun triggerSos() = SosResult.FAILED
    override fun call(number: String, speaker: Boolean) = false
    override suspend fun confirmWellbeing() = Unit
}
