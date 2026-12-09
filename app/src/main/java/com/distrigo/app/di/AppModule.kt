package com.distrigo.app.di

import com.distrigo.app.data.pilot.PilotIdentitySource
import com.distrigo.app.data.pilot.TrustStamper
import com.distrigo.app.data.image.ImageStore
import com.distrigo.app.data.backup.BackupCreator
import com.distrigo.app.data.trash.TrashRepository
import com.distrigo.app.data.lists.ListsRepository
import com.distrigo.app.data.importer.ImportRepository
import com.distrigo.app.data.importer.ImportSafety
import com.distrigo.app.data.backup.auto.AutoBackupAlerts
import com.distrigo.app.data.backup.BackupJobNotifier
import com.distrigo.app.data.backup.auto.AutoBackupNotifications
import com.distrigo.app.data.backup.auto.AutoBackupRunner
import com.distrigo.app.data.backup.auto.AutoBackupScheduler
import com.distrigo.app.data.backup.auto.AutoBackupStore
import androidx.work.WorkManager
import com.distrigo.app.data.backup.BackupInspector
import com.distrigo.app.data.backup.RestoreCoordinator
import com.distrigo.app.data.backup.RestoreInstaller
import com.distrigo.app.data.backup.RestorePreparer
import com.distrigo.app.data.print.PrintSettingsStore
import com.distrigo.app.data.repository.BusinessSettingsRepository
import android.content.Context
import com.distrigo.app.data.local.database.AppDatabase
import com.distrigo.app.data.repository.ChargeRepository
import com.distrigo.app.data.repository.IncentiveRepository
import com.distrigo.app.data.repository.InventoryRepository
import com.distrigo.app.data.repository.PerteRepository
import com.distrigo.app.data.repository.ProductRepository
import com.distrigo.app.data.repository.PurchaseDraftRepository
import com.distrigo.app.data.repository.ChargementDraftRepository
import com.distrigo.app.data.repository.TourneeVenteDraftRepository
import com.distrigo.app.data.repository.VenteDraftRepository
import com.distrigo.app.data.repository.RetourClientRepository
import com.distrigo.app.data.repository.RetourFournisseurRepository
import com.distrigo.app.data.repository.ReportRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =
        AppDatabase.getDatabase(context)

    @Provides
    @Singleton
    fun provideBackupCreator(@ApplicationContext context: Context, db: AppDatabase): BackupCreator =
        BackupCreator.forApp(context, db)

    @Provides
    @Singleton
    fun provideBackupInspector(@ApplicationContext context: Context, db: AppDatabase): BackupInspector =
        BackupInspector(db, context.contentResolver)

    @Provides
    @Singleton
    fun provideAutoBackupStore(@ApplicationContext context: Context): AutoBackupStore =
        AutoBackupStore.forApp(context)

    /**
     * This phone's printing configuration. Device-local, like the backup store above and for the same
     * reason — see PrintSettingsStore's header.
     */
    @Provides
    @Singleton
    fun providePrintSettingsStore(@ApplicationContext context: Context): PrintSettingsStore =
        PrintSettingsStore.forApp(context)

    @Provides
    @Singleton
    fun provideAutoBackupRunner(@ApplicationContext context: Context, db: AppDatabase, creator: BackupCreator, store: AutoBackupStore): AutoBackupRunner =
        AutoBackupRunner.forApp(context, db, creator, store)

    @Provides
    @Singleton
    fun provideAutoBackupAlerts(@ApplicationContext context: Context): AutoBackupAlerts =
        AutoBackupNotifications(context)

    @Provides
    @Singleton
    fun provideBackupJobNotifier(@ApplicationContext context: Context): BackupJobNotifier =
        com.distrigo.app.ui.settings.data.BackupJobNotifications(context)

    @Provides
    @Singleton
    fun provideAutoBackupScheduler(@ApplicationContext context: Context, store: AutoBackupStore): AutoBackupScheduler =
        AutoBackupScheduler({ WorkManager.getInstance(context) }, store)

    @Provides
    @Singleton
    fun provideTrashRepository(@ApplicationContext context: Context, db: AppDatabase): TrashRepository =
        TrashRepository(db, ImageStore.imagesDir(context))

    @Provides
    @Singleton
    fun provideListsRepository(db: AppDatabase): ListsRepository = ListsRepository(db)

    @Provides
    @Singleton
    fun provideImportRepository(db: AppDatabase, products: ProductRepository, coordinator: RestoreCoordinator): ImportRepository =
        ImportRepository(db, products, ImportRepository.APP_GEO, ImportSafety { coordinator.backupBeforeImport() })

    @Provides
    @Singleton
    fun provideRestoreInstaller(@ApplicationContext context: Context): RestoreInstaller =
        RestoreInstaller.forApp(context)

    @Provides
    @Singleton
    fun provideRestoreCoordinator(@ApplicationContext context: Context, creator: BackupCreator, installer: RestoreInstaller): RestoreCoordinator =
        RestoreCoordinator(RestorePreparer.forApp(context), creator, installer)

    @Provides
    @Singleton
    fun provideBusinessSettingsRepository(db: AppDatabase, @ApplicationContext context: Context): BusinessSettingsRepository =
        BusinessSettingsRepository(db = db, context = context)

    @Provides
    @Singleton
    fun provideProductRepository(
        db: AppDatabase, pilot: dagger.Lazy<PilotIdentitySource>, stamper: dagger.Lazy<TrustStamper>,
    ): ProductRepository =
        ProductRepository(
            productDao  = db.productDao(),
            categoryDao = db.categoryDao(),
            supplierDao = db.supplierDao(),
            db          = db,
            pilot       = { pilot.get().current() },
            stamper     = { stamper.get() },
        )

    @Provides
    @Singleton
    fun providePurchaseDraftRepository(db: AppDatabase): PurchaseDraftRepository =
        PurchaseDraftRepository(db = db)

    @Provides
    @Singleton
    fun provideVenteDraftRepository(db: AppDatabase): VenteDraftRepository =
        VenteDraftRepository(db = db)

    @Provides
    @Singleton
    fun provideTourneeVenteDraftRepository(db: AppDatabase): TourneeVenteDraftRepository =
        TourneeVenteDraftRepository(db = db)

    @Provides
    @Singleton
    fun provideChargementDraftRepository(db: AppDatabase): ChargementDraftRepository =
        ChargementDraftRepository(db = db)

    @Provides
    @Singleton
    fun provideChargeRepository(db: AppDatabase): ChargeRepository =
        ChargeRepository(chargeDao = db.chargeDao(), db = db)

    @Provides
    @Singleton
    fun providePerteRepository(db: AppDatabase): PerteRepository =
        PerteRepository(db = db)

    @Provides
    @Singleton
    fun provideInventoryRepository(db: AppDatabase): InventoryRepository =
        InventoryRepository(db = db)

    @Provides
    @Singleton
    fun provideIncentiveRepository(db: AppDatabase): IncentiveRepository =
        IncentiveRepository(db = db)

    @Provides
    @Singleton
    fun provideRetourClientRepository(
        db: AppDatabase, pilot: dagger.Lazy<PilotIdentitySource>, stamper: dagger.Lazy<TrustStamper>,
    ): RetourClientRepository =
        RetourClientRepository(db = db, pilot = { pilot.get().current() }, stamper = { stamper.get() })

    @Provides
    @Singleton
    fun provideRetourFournisseurRepository(db: AppDatabase): RetourFournisseurRepository =
        RetourFournisseurRepository(db = db)

    @Provides
    @Singleton
    fun provideReportRepository(db: AppDatabase): ReportRepository =
        ReportRepository(
            dao    = db.reportDao(),
            writes = { tables -> db.invalidationTracker.createFlow(*tables, emitInitialState = false) }
        )
}
