package com.distrigo.app.di

import android.content.Context
import com.distrigo.app.BuildConfig
import com.distrigo.app.data.auth.AuthRepository
import com.distrigo.app.data.license.AndroidClocks
import com.distrigo.app.data.license.LicenseManager
import com.distrigo.app.data.pilot.PilotDebugStore
import com.distrigo.app.data.pilot.PilotIdentitySource
import com.distrigo.app.data.pilot.TrustStamper
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** The Business pilot (docs/sync_plan.md §12): who records on this phone, and as what role. */
@Module
@InstallIn(SingletonComponent::class)
object PilotModule {

    @Provides
    @Singleton
    fun providePilotDebugStore(@ApplicationContext context: Context): PilotDebugStore = PilotDebugStore.forApp(context)

    @Provides
    @Singleton
    fun providePilotIdentitySource(
        license: LicenseManager,
        auth: AuthRepository,
        debug: PilotDebugStore,
    ): PilotIdentitySource = PilotIdentitySource(license.state, auth.state, debug.role, debugBuild = BuildConfig.DEBUG)

    /** Where a rep's bon is made (docs/p1_plan.md P1.5): asked only by a « Vendeur » phone's tournée sale. */
    @Provides
    @Singleton
    fun provideLocationSource(@ApplicationContext context: Context): com.distrigo.app.data.pilot.LocationSource =
        com.distrigo.app.data.pilot.AndroidLocationSource(context)

    @Provides
    @Singleton
    fun provideTrustStamper(license: LicenseManager, @ApplicationContext context: Context): TrustStamper =
        TrustStamper(license::trustedTime, AndroidClocks(context))
}
