package io.github.mfachri820.backupper.data.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.mfachri820.backupper.data.DecisionLog
import io.github.mfachri820.backupper.importance.DecisionLogImpl

@Module
@InstallIn(SingletonComponent::class)
abstract class DecisionLogModule {
    @Binds
    abstract fun bindDecisionLog(impl: DecisionLogImpl): DecisionLog
}
