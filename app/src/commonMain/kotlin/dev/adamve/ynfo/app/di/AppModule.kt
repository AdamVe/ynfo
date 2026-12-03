// Koin wiring: one common module plus per-platform device modules.
package dev.adamve.ynfo.app.di

import dev.adamve.ynfo.app.OverviewViewModel
import dev.adamve.ynfo.app.data.RuleStore
import dev.adamve.ynfo.domain.WeaknessEvaluator
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

expect fun platformDeviceModule(): Module

val commonAppModule =
    module {
        single { RuleStore() }
        single { WeaknessEvaluator() }
        viewModelOf(::OverviewViewModel)
    }

fun initKoin(additionalModules: List<Module> = emptyList()) {
    startKoin {
        modules(commonAppModule, platformDeviceModule(), *additionalModules.toTypedArray())
    }
}
