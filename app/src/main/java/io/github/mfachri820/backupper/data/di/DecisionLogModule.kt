package io.github.mfachri820.backupper.data.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.mfachri820.backupper.data.DecisionLog
import io.github.mfachri820.backupper.domain.TrayAction

@Module
@InstallIn(SingletonComponent::class)
object DecisionLogModule {
    /** Phase 3 placeholder; Phase 5 provides the persistent, learning implementation. */
    @Provides
    fun provideDecisionLog(): DecisionLog = object : DecisionLog {
        override suspend fun record(kept: List<Long>, staged: List<Long>, action: TrayAction?) = Unit
        override suspend fun undo(fileIds: List<Long>) = Unit
    }
}
