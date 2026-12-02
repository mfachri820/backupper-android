package io.github.mfachri820.backupper.data.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.mfachri820.backupper.data.db.AnalysisDao
import io.github.mfachri820.backupper.data.db.AppDatabase
import io.github.mfachri820.backupper.data.db.FileDao
import io.github.mfachri820.backupper.data.db.TrashDao
import io.github.mfachri820.backupper.data.db.TrayDao
import io.github.mfachri820.backupper.data.db.VerdictDao
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
            .addMigrations(*AppDatabase.ALL_MIGRATIONS)
            .build()

    @Provides
    fun provideFileDao(db: AppDatabase): FileDao = db.fileDao()

    @Provides
    fun provideTrayDao(db: AppDatabase): TrayDao = db.trayDao()

    @Provides
    fun provideTrashDao(db: AppDatabase): TrashDao = db.trashDao()

    @Provides
    fun provideVerdictDao(db: AppDatabase): VerdictDao = db.verdictDao()

    @Provides
    fun provideAnalysisDao(db: AppDatabase): AnalysisDao = db.analysisDao()

    @Provides
    fun provideDecisionDao(db: AppDatabase): io.github.mfachri820.backupper.data.db.DecisionDao = db.decisionDao()

    @Provides
    fun provideBackupDao(db: AppDatabase): io.github.mfachri820.backupper.data.db.BackupDao = db.backupDao()
}
