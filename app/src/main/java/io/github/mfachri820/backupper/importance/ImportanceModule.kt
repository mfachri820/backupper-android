package io.github.mfachri820.backupper.importance

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object ImportanceModule {
    /** The offline rules (brief 6.2), always on. Jev is layered on top by JevRunner. */
    @Provides
    fun provideRules(): RuleBasedClassifier = RuleBasedClassifier()
}
